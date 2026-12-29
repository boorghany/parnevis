// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the paste suggestion on number and phone fields.
package helium314.keyboard.latin.common

import android.text.InputType

private const val MAX_NUMBER_CLIP_LENGTH = 64

/** Spaces, group separators and direction marks found in copied numbers ("۱٬۲۵۰٬۰۰۰", "6037 9918 ...", "0912-345-6789"). */
private fun isNumberSeparator(c: Char) = c.isWhitespace() || c == ',' || c == '،' || c == '٬' || c == '\'' ||
    c == '-' || c == '–' || c == '_' || c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'

/** '0'..'9' for a Latin, Persian or Arabic-Indic digit, else null. */
private fun asciiDigit(c: Char): Char? = when (c) {
    in '0'..'9' -> c
    in '۰'..'۹' -> '0' + (c - '۰')
    in '٠'..'٩' -> '0' + (c - '٠')
    else -> null
}

/**
 * What the clipboard suggestion pastes into a field of [inputType], or null if [text] doesn't fit it.
 * Number and phone fields get the number in Latin digits without separators: their key listeners drop Persian
 * digits, and a copied card number, amount or code usually has spaces, commas or dashes. Any letter means the
 * text isn't a number, and nothing is suggested. Other fields get [text] unchanged.
 */
fun clipTextForField(text: CharSequence, inputType: Int): String? {
    val inputClass = inputType and InputType.TYPE_MASK_CLASS
    if (inputClass != InputType.TYPE_CLASS_NUMBER && inputClass != InputType.TYPE_CLASS_PHONE) return text.toString()
    val s = text.trim()
    if (s.isEmpty() || s.length > MAX_NUMBER_CLIP_LENGTH) return null
    return if (inputClass == InputType.TYPE_CLASS_PHONE) phoneText(s) else numberText(s, inputType)
}

private fun phoneText(s: CharSequence): String? {
    val sb = StringBuilder()
    for (c in s) {
        val d = asciiDigit(c)
        when {
            d != null -> sb.append(d)
            c == '+' && sb.isEmpty() -> sb.append(c)
            c == '*' || c == '#' -> sb.append(c)
            isNumberSeparator(c) || c == '(' || c == ')' || c == '.' -> {}
            else -> return null
        }
    }
    return if (sb.any { it in '0'..'9' }) sb.toString() else null
}

private fun numberText(s: CharSequence, inputType: Int): String? {
    val signed = inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0
    val decimal = inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0
    // One '.' or Persian '٫' is a decimal point; several dots group thousands ("1.250.000").
    val dots = s.count { it == '.' || it == '٫' }
    val sb = StringBuilder()
    for ((i, c) in s.withIndex()) {
        val d = asciiDigit(c)
        when {
            d != null -> sb.append(d)
            (c == '-' || c == '−') && sb.isEmpty() && i + 1 < s.length && asciiDigit(s[i + 1]) != null -> {
                if (!signed) return null
                sb.append('-')
            }
            (c == '.' || c == '٫') && dots == 1 -> {
                if (!decimal) return null
                sb.append('.')
            }
            c == '.' -> {}
            isNumberSeparator(c) -> {}
            else -> return null
        }
    }
    return if (sb.any { it in '0'..'9' }) sb.toString() else null
}
