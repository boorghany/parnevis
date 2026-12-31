// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the words the internal swipe engine can output, with their dictionary frequencies, in a compact
// form (one char array; about 15 bytes per word instead of a String object each).
package helium314.keyboard.latin.gesture

import java.io.File

class SwipeVocabulary private constructor(
    private val chars: CharArray,
    private val offsets: IntArray,
    /** 0..255, the dictionary's log-scaled unigram frequency. */
    private val frequencies: ByteArray,
    private val flags: ByteArray,
) {
    val size get() = frequencies.size

    fun word(i: Int) = String(chars, offsets[i], offsets[i + 1] - offsets[i])
    fun wordStart(i: Int) = offsets[i]
    fun wordEnd(i: Int) = offsets[i + 1]
    fun charAt(pos: Int) = chars[pos]
    fun frequency(i: Int) = frequencies[i].toInt() and 0xFF
    fun isPossiblyOffensive(i: Int) = flags[i].toInt() and DictFileReader.FLAG_IS_POSSIBLY_OFFENSIVE != 0

    /** Approximate heap use, for logging. */
    val memoryBytes get() = chars.size * 2L + offsets.size * 4L + frequencies.size * 2L

    class Builder {
        private val words = HashMap<String, Long>() // word -> frequency << 8 | flags
        private val shortcutTargets = HashMap<String, Int>()

        fun add(word: String, frequency: Int, possiblyOffensive: Boolean = false) {
            if (word.isEmpty()) return
            val f = frequency.coerceIn(0, 255)
            val value = (f.toLong() shl 8) or (if (possiblyOffensive) DictFileReader.FLAG_IS_POSSIBLY_OFFENSIVE else 0).toLong()
            val old = words[word]
            if (old == null || (old shr 8) < f) words[word] = value
        }

        /**
         * Adds a dictionary entry. A not_a_word entry (e.g. Persian «اقا», the base-key spelling of «آقا») is never
         * output itself: the engine computes every word's key path from its base keys anyway, so «آقا» already has
         * the path of «اقا». Its shortcut target is only added (with the entry's frequency) if the dictionary lacks it.
         */
        fun add(entry: DictFileReader.Entry) {
            if (!entry.isNotAWord) add(entry.word, entry.frequency, entry.isPossiblyOffensive)
            for ((target, p) in entry.shortcuts) {
                // whitelist targets replace the word; other shortcuts are alternatives with a lower weight
                val f = if (entry.isNotAWord || p >= 15) entry.frequency else entry.frequency - 8
                val old = shortcutTargets[target]
                if (old == null || old < f) shortcutTargets[target] = f
            }
        }

        fun build(maxWords: Int = Int.MAX_VALUE): SwipeVocabulary {
            for ((target, f) in shortcutTargets)
                if (!words.containsKey(target)) add(target, f)
            shortcutTargets.clear()
            // most frequent first: the decoder's buckets keep this order
            val sorted = words.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value shr 8 }.thenBy { it.key })
                .let { if (it.size > maxWords) it.subList(0, maxWords) else it }
            val n = sorted.size
            val offsets = IntArray(n + 1)
            var total = 0
            sorted.forEachIndexed { i, e -> offsets[i] = total; total += e.key.length }
            offsets[n] = total
            val chars = CharArray(total)
            val freqs = ByteArray(n)
            val flags = ByteArray(n)
            sorted.forEachIndexed { i, e ->
                e.key.toCharArray(chars, offsets[i])
                freqs[i] = (e.value shr 8).toInt().toByte()
                flags[i] = (e.value and 0xFF).toInt().toByte()
            }
            words.clear()
            return SwipeVocabulary(chars, offsets, freqs, flags)
        }
    }

    companion object {
        /** Reads a static binary dictionary file; null if its format isn't supported. */
        fun fromDictFile(file: File, maxWords: Int = Int.MAX_VALUE): SwipeVocabulary? = fromDictBytes(file.readBytes(), maxWords)

        fun fromDictBytes(bytes: ByteArray, maxWords: Int = Int.MAX_VALUE): SwipeVocabulary? {
            val builder = Builder()
            if (!DictFileReader.read(bytes) { builder.add(it) }) return null
            return builder.build(maxWords)
        }
    }
}
