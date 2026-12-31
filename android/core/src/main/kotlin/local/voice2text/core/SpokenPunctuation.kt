package local.voice2text.core

import java.util.regex.Matcher
import java.util.regex.Pattern

/** Turns spoken punctuation commands ("نقطه", "ویرگول", …) into the actual symbols. */
object SpokenPunctuation {
    /** Longer phrases first so they win over any shorter phrase they contain. */
    private val persian = listOf(
        "پاراگراف بعد" to "\n\n",
        "پاراگراف بد" to "\n\n", // Google often hears «بعد» as «بد»
        "علامت سوال" to "؟",
        "علامت سؤال" to "؟",
        "علامت تعجب" to "!",
        "خط بعد" to "\n",
        "خط بد" to "\n", // Google often hears «بعد» as «بد»
        "پرانتز باز" to "(",
        "پرانتز بسته" to ")",
        "دو نقطه" to ":",
        "دونقطه" to ":",
        "نقطه" to ".",
        "ویرگول" to "،",
        "اینتر" to ENTER.toString(),
    )

    /**
     * "اینتر" becomes this marker: the app presses Enter / the field's action (send, search…) there
     * instead of typing the word. No spaces around it.
     */
    const val ENTER = '\r'

    /** Attach to the previous word: no space before, one after when a word follows. */
    const val SYMBOLS = ".،؟:)!"

    // A "word" here can contain letters, combining marks and ZWNJ, so "نقطه‌ی" is left alone.
    private const val NOT_WORD_BEFORE = "(?<![\\p{L}\\p{M}\\u200C])"
    private const val NOT_WORD_AFTER = "(?![\\p{L}\\p{M}\\u200C])"

    private class Command(val pattern: Pattern, val replacement: String, val isMark: Boolean)

    private val commands = persian.map { (phrase, symbol) ->
        val words = phrase.split(' ').joinToString("\\s+") { Pattern.quote(it) }
        Command(Pattern.compile(NOT_WORD_BEFORE + words + NOT_WORD_AFTER), Matcher.quoteReplacement(symbol),
            isMark = !symbol.startsWith("\n") && symbol != ENTER.toString())
    }

    /** Characters that attach to the previous word, so no space goes before them. */
    fun attachesToPrevious(text: String): Boolean {
        val first = text.firstOrNull() ?: return false
        return first in SYMBOLS || first == '\n' || first == ENTER
    }

    /** Text ending like this attaches to whatever comes next, so no space goes after it. */
    fun attachesToNext(text: String) = text.endsWith('\n') || text.endsWith('(') || text.endsWith(ENTER)

    /**
     * [marks] false (tinyasr, which punctuates by itself): only line breaks and Enter are commands; «نقطه»,
     * «علامت سوال»… stay words, so talking about punctuation doesn't turn into marks.
     */
    fun apply(text: String, language: String, marks: Boolean = true): String {
        if (!language.startsWith("fa")) return text
        var s = text
        for (c in commands) if (marks || !c.isMark) s = c.pattern.matcher(s).replaceAll(c.replacement)
        // No space before punctuation.
        s = s.replace(Regex("[ \\t]+([$SYMBOLS])"), "$1")
        // One space after punctuation when a word follows (but leave decimals like 3.5 alone).
        s = s.replace(Regex("([$SYMBOLS])(?=\\p{L})"), "$1 ")
        // "(" attaches to the next word: a space before it (unless at the start), none after.
        s = s.replace(Regex("\\([ \\t]+"), "(")
        s = s.replace(Regex("(?<=[^\\s(])\\("), " (")
        // No spaces around line breaks.
        s = s.replace(Regex("[ \\t]*\\n[ \\t]*"), "\n")
        s = s.replace(Regex("[ \\t]*\r[ \\t]*"), ENTER.toString())
        return s.trim(' ', '\t')
    }
}
