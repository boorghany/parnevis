package local.voice2text.persiandictation

import android.content.Context
import org.json.JSONArray

/**
 * Offline dictation with tinyasr: the same interface the keyboard used for Google's [local.voice2text.core.ContinuousRecognizer]
 * (start / send / finish / cancel; interim, final and end callbacks), but nothing leaves the phone.
 *
 * One live session for the whole dictation. tinyasr's end-of-turn head ends a sentence at a pause and commits its
 * words ("commit" event, → [onFinal]); the words still open come as "partial" (→ [onInterim]).
 * Callbacks arrive on [TinyAsr.thread].
 */
class TinyAsrRecognizer(private val context: Context) {
    var onInterim: ((String) -> Unit)? = null
    var onFinal: ((String) -> Unit)? = null
    var onEnd: ((Throwable?) -> Unit)? = null
    var log: (String) -> Unit = {}
    var verbose = false

    private var session = 0L
    private var done = false
    private var audioBytes = 0L
    private var busyNanos = 0L
    /** The model's mark that ended the last sentence, held back (see [MarkHold]). */
    private val hold = MarkHold()

    fun start() = TinyAsr.thread.execute {
        if (done || session != 0L) return@execute
        try {
            session = TinyAsr.sessionNew(TinyAsr.models(context, log), TinyAsr.LANGUAGE, 0)
        } catch (e: Throwable) {
            log("tinyasr start failed: $e")
            end(e)
        }
    }

    /** 16 kHz / 16-bit little-endian / mono PCM. */
    fun send(pcm: ByteArray) = TinyAsr.thread.execute {
        if (done || session == 0L) return@execute
        val t = System.nanoTime()
        val events = TinyAsr.sessionPush(session, pcm, pcm.size)
        busyNanos += System.nanoTime() - t
        audioBytes += pcm.size
        handle(events)
    }

    /** No more audio: commit what is still open, then [onEnd]. */
    fun finish() = TinyAsr.thread.execute {
        if (done) return@execute
        if (session != 0L) handle(TinyAsr.sessionFinish(session))
        hold.flush()?.let { onFinal?.invoke(it) }
        val seconds = audioBytes / 32_000.0
        log("tinyasr done: %.1f s of audio, %.2f s of CPU (%.0fx realtime)".format(seconds, busyNanos / 1e9, if (busyNanos > 0) seconds * 1e9 / busyNanos else 0.0))
        end(null)
    }

    fun cancel() = TinyAsr.thread.execute {
        if (done) return@execute
        done = true
        freeSession()
    }

    private fun end(error: Throwable?) {
        done = true
        freeSession()
        onEnd?.invoke(error)
    }

    private fun freeSession() {
        if (session != 0L) TinyAsr.sessionFree(session)
        session = 0L
    }

    private fun handle(json: String?) {
        if (json.isNullOrEmpty() || json == "[]") return
        val events = JSONArray(json)
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            when (e.optString("type")) {
                "commit" -> {
                    val text = hold.next(besideCommands(words(e.optJSONArray("words"))))
                    if (verbose) log("final: $text")
                    if (text.isNotBlank()) onFinal?.invoke(text)
                }
                "partial" -> {
                    val open = words(e.optJSONArray("open"))
                    val tail = words(e.optJSONArray("tail"))
                    val text = besideCommands(listOf(open, tail).filter { it.isNotBlank() }.joinToString(" ").removeSuffix("...").trim())
                    if (verbose) log("interim: $text")
                    onInterim?.invoke(text)
                }
            }
        }
    }

    /** Joins tinyasr's words: a space between them, except before a word marked "join". */
    private fun words(array: JSONArray?): String {
        if (array == null) return ""
        val out = StringBuilder()
        for (i in 0 until array.length()) {
            val w = array.getJSONObject(i)
            if (out.isNotEmpty() && !w.optBoolean("join")) out.append(' ')
            out.append(w.optString("text"))
        }
        return out.toString().trim()
    }

    /**
     * tinyasr ends a sentence at a pause with its own mark ("نشون نده؟"); if the user then says the command
     * («علامت سوال») as the next sentence, both would be typed ("؟؟"). So a sentence's final mark is held back and
     * typed at the start of the next sentence, unless that one starts with a spoken command; [flush] at the end.
     */
    private class MarkHold {
        private var held = ""
        fun next(text: String): String {
            var t = text
            if (held.isNotEmpty() && !STARTS_WITH_COMMAND.containsMatchIn(t)) t = held + " " + t
            val m = TRAILING_MARK.find(t)
            held = m?.value?.trim() ?: ""
            return if (m != null) t.substring(0, m.range.first) else t
        }
        fun flush(): String? = held.takeIf { it.isNotEmpty() }.also { held = "" }
    }

    companion object {
        private val TRAILING_MARK = Regex("\\s*[.؟?!،,]+$")
        private val STARTS_WITH_COMMAND by lazy {
            Regex("^\\s*(" + COMMANDS.joinToString("|") { it.replace(" ", "\\s+") } + ")(?![\\p{L}\\p{M}\\u200C])")
        }

        /** Spoken punctuation commands (see [local.voice2text.core.SpokenPunctuation]), longer first. */
        private val COMMANDS = listOf("پاراگراف بعد", "پاراگراف بد", "علامت سوال", "علامت سؤال", "علامت تعجب", "خط بعد",
            "خط بد", "پرانتز باز", "پرانتز بسته", "دو نقطه", "دونقطه", "نقطه", "ویرگول", "اینتر")
        private val BESIDE_COMMAND = Regex(
            "[،,.؟?!:؛]*\\s*(?<![\\p{L}\\p{M}\\u200C])(" +
                COMMANDS.joinToString("|") { it.replace(" ", "\\s+") } +
                ")(?![\\p{L}\\p{M}\\u200C])\\s*[،,.؟?!:؛]*")

        /**
         * tinyasr punctuates on its own, so "… دیکتیشن، علامت سوال، الان …" would become "…دیکتیشن،؟، الان".
         * Where the user said a punctuation command, the model's own marks next to it are dropped.
         */
        fun besideCommands(text: String) = BESIDE_COMMAND.replace(text) { " ${it.groupValues[1]} " }.replace(Regex(" {2,}"), " ").trim()
    }
}
