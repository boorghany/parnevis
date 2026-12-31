// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: reads every word of a static (version 2 / 201 / 202) binary dictionary in Kotlin, for the
// internal swipe engine. The native dictionary can only be walked word by word over JNI, with each word's n-grams
// copied out; reading the file directly is much faster, needs no native library and also works in JVM unit tests.
// The format is the one the native reader expects (see FormatSpec and jni/src/dictionary/structure/v2).
package helium314.keyboard.latin.gesture

import java.io.File

object DictFileReader {
    private const val MAGIC = 0x9BC13AFE.toInt()
    private const val FLAG_CHILDREN_MASK = 0xC0
    private const val FLAG_HAS_MULTIPLE_CHARS = 0x20
    private const val FLAG_IS_TERMINAL = 0x10
    private const val FLAG_HAS_SHORTCUT_TARGETS = 0x08
    private const val FLAG_HAS_BIGRAMS = 0x04
    const val FLAG_IS_NOT_A_WORD = 0x02
    const val FLAG_IS_POSSIBLY_OFFENSIVE = 0x01
    private const val ATTR_HAS_NEXT = 0x80
    private const val ATTR_ADDRESS_MASK = 0x30
    private const val TERMINATOR = 0x1F
    private const val MAX_WORD_LENGTH = 48

    /** One dictionary entry; [shortcuts] are (target, 0..15 probability; 15 = whitelist). */
    class Entry(val word: String, val frequency: Int, val flags: Int, val shortcuts: List<Pair<String, Int>>) {
        val isNotAWord get() = flags and FLAG_IS_NOT_A_WORD != 0
        val isPossiblyOffensive get() = flags and FLAG_IS_POSSIBLY_OFFENSIVE != 0
    }

    /** Returns false if the file is not a static dictionary this reader understands (e.g. a version 4 one). */
    fun isSupported(bytes: ByteArray): Boolean {
        if (bytes.size < 12 || readInt(bytes, 0) != MAGIC) return false
        val version = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
        return version == 2 || version == 201 || version == 202
    }

    fun read(file: File, onEntry: (Entry) -> Unit): Boolean = read(file.readBytes(), onEntry)

    fun read(bytes: ByteArray, onEntry: (Entry) -> Unit): Boolean {
        if (!isSupported(bytes)) return false
        val headerSize = readInt(bytes, 8)
        val table = readCodePointTable(bytes, headerSize)
        val codePoints = IntArray(MAX_WORD_LENGTH)
        // iterative DFS over PtNode arrays; each stack frame = (array position of next node, nodes left, word length)
        val posStack = IntArray(MAX_WORD_LENGTH + 1)
        val leftStack = IntArray(MAX_WORD_LENGTH + 1)
        val lenStack = IntArray(MAX_WORD_LENGTH + 1)
        var depth = 0
        var p = headerSize
        val count0 = readArraySize(bytes, p)
        posStack[0] = p + (if ((bytes[p].toInt() and 0x80) != 0) 2 else 1)
        leftStack[0] = count0
        lenStack[0] = 0
        while (depth >= 0) {
            if (leftStack[depth] == 0) { depth--; continue }
            leftStack[depth]--
            p = posStack[depth]
            var len = lenStack[depth]
            val flags = bytes[p++].toInt() and 0xFF
            // characters
            if (flags and FLAG_HAS_MULTIPLE_CHARS != 0) {
                while (true) {
                    val first = bytes[p].toInt() and 0xFF
                    if (first == TERMINATOR) { p++; break }
                    val cp = readChar(bytes, p, table); p += if (first < 0x20) 3 else 1
                    if (len < MAX_WORD_LENGTH) codePoints[len] = cp
                    len++
                }
            } else {
                val first = bytes[p].toInt() and 0xFF
                val cp = readChar(bytes, p, table); p += if (first < 0x20) 3 else 1
                if (len < MAX_WORD_LENGTH) codePoints[len] = cp
                len++
            }
            var frequency = -1
            if (flags and FLAG_IS_TERMINAL != 0) frequency = bytes[p++].toInt() and 0xFF
            var childrenPos = -1
            val base = p
            when (flags and FLAG_CHILDREN_MASK) {
                0x40 -> { childrenPos = base + (bytes[p].toInt() and 0xFF); p += 1 }
                0x80 -> { childrenPos = base + readUint16(bytes, p); p += 2 }
                0xC0 -> { childrenPos = base + readUint24(bytes, p); p += 3 }
            }
            var shortcuts: List<Pair<String, Int>> = emptyList()
            if (flags and FLAG_HAS_SHORTCUT_TARGETS != 0) {
                val listSize = readUint16(bytes, p) // includes its own 2 bytes
                val end = p + listSize
                var q = p + 2
                val list = ArrayList<Pair<String, Int>>(1)
                while (q < end) {
                    val attr = bytes[q++].toInt() and 0xFF
                    val sb = StringBuilder()
                    while (true) {
                        val first = bytes[q].toInt() and 0xFF
                        if (first == TERMINATOR) { q++; break }
                        sb.appendCodePoint(readChar(bytes, q, table)); q += if (first < 0x20) 3 else 1
                    }
                    list.add(sb.toString() to (attr and 0x0F))
                    if (attr and ATTR_HAS_NEXT == 0) break
                }
                shortcuts = list
                p = end
            }
            if (flags and FLAG_HAS_BIGRAMS != 0) {
                while (true) {
                    val attr = bytes[p++].toInt() and 0xFF
                    p += when (attr and ATTR_ADDRESS_MASK) { 0x10 -> 1; 0x20 -> 2; 0x30 -> 3; else -> 0 }
                    if (attr and ATTR_HAS_NEXT == 0) break
                }
            }
            posStack[depth] = p // the next sibling
            if (frequency >= 0 && len in 1..MAX_WORD_LENGTH)
                onEntry(Entry(String(codePoints, 0, len), frequency, flags, shortcuts))
            if (childrenPos >= 0 && depth < MAX_WORD_LENGTH) {
                val first = bytes[childrenPos].toInt() and 0xFF
                depth++
                leftStack[depth] = readArraySize(bytes, childrenPos)
                posStack[depth] = childrenPos + (if (first and 0x80 != 0) 2 else 1)
                lenStack[depth] = len
            }
        }
        return true
    }

    private fun readArraySize(b: ByteArray, p: Int): Int {
        val first = b[p].toInt() and 0xFF
        return if (first < 0x80) first else ((first and 0x7F) shl 8) or (b[p + 1].toInt() and 0xFF)
    }

    private fun readChar(b: ByteArray, p: Int, table: IntArray?): Int {
        val first = b[p].toInt() and 0xFF
        if (first < 0x20) return readUint24(b, p)
        return if (table != null && first - 0x20 < table.size) table[first - 0x20] else first
    }

    /** The optional "codePointTable" header attribute maps one-byte codes 0x20.. to the most frequent characters. */
    private fun readCodePointTable(b: ByteArray, headerSize: Int): IntArray? {
        var p = 12
        fun readString(): String {
            val sb = StringBuilder()
            while (p < headerSize) {
                val first = b[p].toInt() and 0xFF
                if (first == TERMINATOR) { p++; break }
                sb.appendCodePoint(readChar(b, p, null)); p += if (first < 0x20) 3 else 1
            }
            return sb.toString()
        }
        while (p < headerSize) {
            val key = readString()
            val value = readString()
            if (key == "codePointTable") return IntArray(value.codePointCount(0, value.length)).also { out -> // codePoints() needs API 24
                var i = 0; var n = 0
                while (i < value.length) { val c = value.codePointAt(i); out[n++] = c; i += Character.charCount(c) }
            }
        }
        return null
    }

    private fun readInt(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
            ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)
    private fun readUint16(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)
    private fun readUint24(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or
            (b[p + 2].toInt() and 0xFF)
}
