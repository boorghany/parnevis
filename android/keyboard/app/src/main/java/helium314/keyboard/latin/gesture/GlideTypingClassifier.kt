/*
 * Copyright (C) 2025 The FlorisBoard Contributors
 * Copyright (C) 2026 Persian Dictation contributors (changes listed below)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

// Persian Dictation: the internal swipe (gesture typing) decoder, used instead of Google's closed
// libjni_latinimegoogle.so. Ported from FlorisBoard's StatisticalGlideTypingClassifier
// (https://github.com/florisboard/florisboard, app/src/main/kotlin/dev/patrickgold/florisboard/ime/text/gestures/,
// Apache-2.0), which follows Étienne Desticourt's SHARK2-style classifier for AnySoftKeyboard
// (https://github.com/AnySoftKeyboard/AnySoftKeyboard/pull/1870): the gesture and each candidate word's ideal path
// through the key centres are resampled to the same number of points, compared by shape (both scaled to a unit box)
// and by location (on the keyboard), the two distances become Gaussian log-likelihoods, and the word's frequency is
// added. Candidates are first pruned by the keys near the gesture's start and end, and by path length.
// Changes from the original:
//  - no Android or FlorisBoard dependencies; keys and vocabulary are plain arrays (works in JVM unit tests);
//  - the vocabulary is the keyboard's main dictionary with its log-scaled frequencies (SwipeVocabulary), indexed per
//    layout in compact arrays (start/end key buckets, ideal path length), most frequent words first;
//  - a word's key path follows its base keys: letters that are only long-press popups map to their base key (Persian
//    آ أ إ → ا, ئ → ی, ؤ → و, ۀ ة → ه; Latin accents by Unicode decomposition), and characters without a key that
//    are typed without moving (Persian ء, the half-space ZWNJ, diacritics, apostrophes) are skipped, while the real
//    word is output («آقا», «مسئله», «می‌دونم»);
//  - repeated keys collapse into one point (a finger doesn't loop for «لل» or "ll"), instead of loop variants;
//  - scores are log-likelihoods (no float underflow), start/end keys are chosen by distance instead of the nearest 2,
//    and a fixed number of resampled points keeps each comparison cheap;
//  - candidates keep the spatial and frequency parts apart so the caller can rescore with the previous word.
package helium314.keyboard.latin.gesture

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A key that a gesture can pass over: its lower-case code point and its centre and size in keyboard pixels. */
class SwipeKey(val code: Int, val centerX: Float, val centerY: Float, val width: Float, val height: Float)

class GlideTypingClassifier(keys: List<SwipeKey>, val params: Params = Params()) {
    /** Tunable weights (defaults from the synthetic-gesture tests, see GlideTypingClassifierTest). */
    data class Params(
        val shapeStd: Float = SHAPE_STD,
        val locationStd: Float = LOCATION_STD,
        val lmWeight: Float = LM_WEIGHT,
    )

    private val keyCount = keys.size
    private val keyX = FloatArray(keyCount) { keys[it].centerX }
    private val keyY = FloatArray(keyCount) { keys[it].centerY }
    private val keyCodes = IntArray(keyCount) { keys[it].code }

    /** Typical key width / height (median), the unit for distances. */
    val keyWidth: Float = keys.map { it.width }.sorted().let { if (it.isEmpty()) 1f else it[it.size / 2] }
    private val keyHeight: Float = keys.map { it.height }.sorted().let { if (it.isEmpty()) 1f else it[it.size / 2] }
    /** "Radius" as in FlorisBoard: the smaller side of a key. */
    val radius: Float = max(1f, min(keyWidth, keyHeight))

    /** char -> key index, [KEY_SKIP] or [KEY_NONE]; filled lazily. */
    private val charToKey = IntArray(0x10000) { KEY_UNSET }
    private val codeToKey = HashMap<Int, Int>().apply { keyCodes.forEachIndexed { i, c -> if (c !in this) put(c, i) } /* putIfAbsent needs API 24 */ }

    /** Key index a character is typed with, [KEY_SKIP] if it is typed without a key (ZWNJ, ء, diacritics), or
     *  [KEY_NONE] if the layout can't type it (the word can't be swiped). */
    fun keyOf(c: Char): Int {
        val cached = charToKey[c.code]
        if (cached != KEY_UNSET) return cached
        val result = computeKeyOf(c)
        charToKey[c.code] = result
        return result
    }

    private fun computeKeyOf(c: Char): Int {
        val lower = c.lowercaseChar()
        codeToKey[lower.code]?.let { return it }
        codeToKey[c.code]?.let { return it }
        FOLD[c]?.let { folded -> codeToKey[folded.code]?.let { return it } }
        if (c in SKIP) return KEY_SKIP
        when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK, Character.FORMAT -> return KEY_SKIP
        }
        val decomposed = Normalizer.normalize(lower.toString(), Normalizer.Form.NFD)
        if (decomposed.isNotEmpty() && decomposed[0] != lower) {
            codeToKey[decomposed[0].code]?.let { return it }
            FOLD[decomposed[0]]?.let { folded -> codeToKey[folded.code]?.let { return it } }
        }
        if (c == '\'' || c == '’' || c == '-' || c == '.') return KEY_SKIP
        return KEY_NONE
    }

    /** Writes the word's key path (repeated keys collapsed) into [out]; returns its length, or -1 if not typeable. */
    fun keyPath(vocab: SwipeVocabulary, i: Int, out: IntArray): Int {
        var n = 0
        var last = -1
        for (pos in vocab.wordStart(i) until vocab.wordEnd(i)) {
            val k = keyOf(vocab.charAt(pos))
            if (k == KEY_SKIP) continue
            if (k < 0) return -1
            if (k != last) {
                if (n == out.size) return -1
                out[n++] = k
                last = k
            }
        }
        return n
    }

    fun keyPath(word: String): IntArray? {
        val out = IntArray(MAX_PATH)
        var n = 0
        var last = -1
        for (c in word) {
            val k = keyOf(c)
            if (k == KEY_SKIP) continue
            if (k < 0 || n == MAX_PATH) return null
            if (k != last) { out[n++] = k; last = k }
        }
        return out.copyOf(n)
    }

    fun keyCenterX(k: Int) = keyX[k]
    fun keyCenterY(k: Int) = keyY[k]
    fun keyCode(k: Int) = keyCodes[k]
    val keys get() = keyCount

    /** The vocabulary arranged for this layout: words by (start key, end key), with their ideal path lengths. */
    inner class Index(val vocab: SwipeVocabulary) {
        internal val bucketStart = IntArray(keyCount * keyCount + 1)
        internal val bucketWords: IntArray
        internal val idealLength: FloatArray = FloatArray(vocab.size)
        val wordCount: Int

        init {
            val path = IntArray(MAX_PATH)
            val bucketOf = IntArray(vocab.size) { -1 }
            val counts = IntArray(keyCount * keyCount)
            for (i in 0 until vocab.size) {
                val n = keyPath(vocab, i, path)
                if (n < 2) continue // a single key is a tap, not a gesture
                var len = 0f
                for (j in 1 until n) len += dist(keyX[path[j - 1]], keyY[path[j - 1]], keyX[path[j]], keyY[path[j]])
                idealLength[i] = len
                val b = path[0] * keyCount + path[n - 1]
                bucketOf[i] = b
                counts[b]++
            }
            for (b in counts.indices) bucketStart[b + 1] = bucketStart[b] + counts[b]
            wordCount = bucketStart[counts.size]
            bucketWords = IntArray(wordCount)
            val fill = bucketStart.copyOf(counts.size)
            for (i in 0 until vocab.size) { // ascending index = descending frequency within each bucket
                val b = bucketOf[i]
                if (b >= 0) bucketWords[fill[b]++] = i
            }
        }
    }

    class Candidate(
        val word: String,
        /** shape + location log-likelihood */
        val spatialScore: Float,
        /** 0..255 */
        val frequency: Int,
        val score: Float,
        val source: Any?,
    )

    class Gesture(val xs: FloatArray, val ys: FloatArray, val size: Int)

    // scratch buffers; decode() is not reentrant (callers synchronize)
    private val ux = FloatArray(SAMPLING_POINTS)
    private val uy = FloatArray(SAMPLING_POINTS)
    private val unx = FloatArray(SAMPLING_POINTS)
    private val uny = FloatArray(SAMPLING_POINTS)
    private val wx = FloatArray(SAMPLING_POINTS)
    private val wy = FloatArray(SAMPLING_POINTS)
    private val pathBuf = IntArray(MAX_PATH)
    private val px = FloatArray(MAX_PATH)
    private val py = FloatArray(MAX_PATH)

    /** Number of candidates compared in the last decode (for tests and logs). */
    var lastComparedCount = 0
        private set

    /**
     * Decodes a gesture. [sources] are the vocabularies to search, each with an additive log weight (e.g. for a
     * secondary language) and a tag returned in [Candidate.source]. [accept] can reject a word (blocked offensive
     * words, the user's blacklist). Returns up to [maxResults] candidates, best first, distinct words.
     */
    @Synchronized
    fun decode(
        gesture: Gesture,
        sources: List<Source>,
        maxResults: Int,
        accept: ((SwipeVocabulary, Int) -> Boolean)? = null,
    ): List<Candidate> {
        lastComparedCount = 0
        val result = decode(gesture, sources, maxResults, accept, 1f)
        // nothing near the start/end keys or of a fitting length (a very sloppy gesture): look wider once
        return if (result.isEmpty()) decode(gesture, sources, maxResults, accept, 2f) else result
    }

    private fun decode(
        gesture: Gesture,
        sources: List<Source>,
        maxResults: Int,
        accept: ((SwipeVocabulary, Int) -> Boolean)?,
        widen: Float,
    ): List<Candidate> {
        val n = gesture.size
        if (n < 2 || keyCount < 2) return emptyList()
        val userLength = polylineLength(gesture.xs, gesture.ys, n)
        if (userLength < radius * MIN_GESTURE_LENGTH) return emptyList()
        resample(gesture.xs, gesture.ys, n, ux, uy)
        normalize(ux, uy, unx, uny)
        val startKeys = nearKeys(gesture.xs[0], gesture.ys[0], widen)
        val endKeys = nearKeys(gesture.xs[n - 1], gesture.ys[n - 1], widen)
        val minLength = userLength * LENGTH_MIN_RATIO / widen - LENGTH_SLACK_KEYS * widen * keyWidth
        val maxLength = userLength * LENGTH_MAX_RATIO * widen + LENGTH_SLACK_KEYS * widen * keyWidth
        val maxLocation = MAX_LOCATION_DISTANCE * widen * radius

        val top = TopList(max(maxResults, 1) * 3)
        for (source in sources) {
            val index = source.index
            val vocab = index.vocab
            for (s in startKeys) for (e in endKeys) {
                val b = s * keyCount + e
                for (j in index.bucketStart[b] until index.bucketStart[b + 1]) {
                    val i = index.bucketWords[j]
                    val ideal = index.idealLength[i]
                    if (ideal < minLength || ideal > maxLength) continue
                    val frequency = vocab.frequency(i)
                    val lm = frequency * params.lmWeight + source.logWeight
                    // spatial scores are <= 0: skip words that can't reach the current worst of a full list
                    if (top.isFull && lm <= top.worstScore) continue
                    val pn = keyPath(vocab, i, pathBuf)
                    for (k in 0 until pn) { px[k] = keyX[pathBuf[k]]; py[k] = keyY[pathBuf[k]] }
                    resample(px, py, pn, wx, wy)
                    lastComparedCount++
                    var location = 0f
                    for (k in 0 until SAMPLING_POINTS) location += dist(wx[k], wy[k], ux[k], uy[k])
                    location /= SAMPLING_POINTS
                    if (location > maxLocation) continue
                    val locationZ = location / (params.locationStd * radius)
                    val partial = -0.5f * locationZ * locationZ + lm
                    if (top.isFull && partial <= top.worstScore) continue
                    normalize(wx, wy, wx, wy)
                    var shape = 0f
                    for (k in 0 until SAMPLING_POINTS) shape += dist(wx[k], wy[k], unx[k], uny[k])
                    shape /= SAMPLING_POINTS
                    val shapeZ = shape / params.shapeStd
                    val spatial = -0.5f * shapeZ * shapeZ - 0.5f * locationZ * locationZ
                    val score = spatial + lm
                    if (top.isFull && score <= top.worstScore) continue
                    if (accept != null && !accept(vocab, i)) continue
                    top.add(vocab.word(i), spatial, frequency, score, source.tag)
                }
            }
        }
        return top.result(maxResults)
    }

    class Source(val index: Index, val logWeight: Float = 0f, val tag: Any? = null)

    /** Keys whose centre is near the point: the nearest one always, others within [NEAR_KEY_DISTANCE] key widths. */
    private fun nearKeys(x: Float, y: Float, widen: Float): IntArray {
        val d = FloatArray(keyCount) { dist(x, y, keyX[it], keyY[it]) }
        val order = (0 until keyCount).sortedBy { d[it] }
        val limit = NEAR_KEY_DISTANCE * widen * keyWidth
        val result = ArrayList<Int>(MAX_NEAR_KEYS)
        for (k in order) {
            if (result.isNotEmpty() && (d[k] > limit || result.size >= MAX_NEAR_KEYS * widen)) break
            result.add(k)
        }
        return result.toIntArray()
    }

    /** Best candidates so far, distinct words, sorted by score descending. */
    private class TopList(val capacity: Int) {
        val words = ArrayList<String>(capacity + 1)
        val scores = ArrayList<Float>(capacity + 1)
        val spatial = ArrayList<Float>(capacity + 1)
        val freqs = ArrayList<Int>(capacity + 1)
        val tags = ArrayList<Any?>(capacity + 1)
        val isFull get() = words.size >= capacity
        val worstScore get() = scores.last()

        fun add(word: String, spatialScore: Float, frequency: Int, score: Float, tag: Any?) {
            val existing = words.indexOf(word)
            if (existing >= 0) {
                if (scores[existing] >= score) return
                removeAt(existing)
            }
            var pos = scores.size
            while (pos > 0 && scores[pos - 1] < score) pos--
            words.add(pos, word); scores.add(pos, score); spatial.add(pos, spatialScore); freqs.add(pos, frequency); tags.add(pos, tag)
            if (words.size > capacity) removeAt(words.size - 1)
        }

        private fun removeAt(i: Int) { words.removeAt(i); scores.removeAt(i); spatial.removeAt(i); freqs.removeAt(i); tags.removeAt(i) }

        fun result(max: Int) = (0 until min(max, words.size)).map { Candidate(words[it], spatial[it], freqs[it], scores[it], tags[it]) }
    }

    companion object {
        const val KEY_UNSET = -3
        const val KEY_SKIP = -2
        const val KEY_NONE = -1
        const val MAX_PATH = 48

        /** Points each path is resampled to (FlorisBoard: 200; fewer is as accurate for word paths and much faster). */
        const val SAMPLING_POINTS = 50

        /** Standard deviation of the mean point distance between two unit-box-scaled shapes of the same word.
         *  (FlorisBoard's 22.08 is for the sum over 200 points, about 0.11 per point; 0.07 tested better.) */
        const val SHAPE_STD = 0.07f

        /** Standard deviation of the mean point distance on the keyboard, in key radii (FlorisBoard: 0.5109;
         *  0.35 tested better with the dictionary frequencies below). */
        const val LOCATION_STD = 0.35f

        /** Weight of the 0..255 log-frequency. The dictionaries' f is log(probability) over 15..254, about 0.07 nats
         *  per step; the tests with sloppy synthetic gestures were best at about half of that. */
        const val LM_WEIGHT = 0.03f

        /** Words whose mean distance from the gesture is above this many key radii are not scored further. */
        const val MAX_LOCATION_DISTANCE = 2.2f

        const val NEAR_KEY_DISTANCE = 1.05f
        const val MAX_NEAR_KEYS = 4

        const val LENGTH_MIN_RATIO = 0.6f
        const val LENGTH_MAX_RATIO = 1.3f
        const val LENGTH_SLACK_KEYS = 1.2f

        /** Shorter gestures (in key radii) are taps, not swipes. */
        const val MIN_GESTURE_LENGTH = 0.6f

        /** Letters that are long-press popups of another key (when the layout has no key of their own). */
        private val FOLD = hashMapOf(
            'آ' to 'ا', 'أ' to 'ا', 'إ' to 'ا', 'ٱ' to 'ا', 'ٲ' to 'ا', 'ٳ' to 'ا',
            'ئ' to 'ی', 'ي' to 'ی', 'ى' to 'ی', 'ې' to 'ی', 'ۍ' to 'ی',
            'ؤ' to 'و', 'ۆ' to 'و',
            'ۀ' to 'ه', 'ة' to 'ه', 'ە' to 'ه', 'ۂ' to 'ه', 'ہ' to 'ه', 'ھ' to 'ه',
            'ك' to 'ک', 'ڪ' to 'ک',
            '٠' to '۰', '١' to '۱', '٢' to '۲', '٣' to '۳', '٤' to '۴', '٥' to '۵', '٦' to '۶', '٧' to '۷', '٨' to '۸', '٩' to '۹',
            'ß' to 's', 'ı' to 'i', 'ł' to 'l', 'ø' to 'o', 'æ' to 'a', 'œ' to 'o', 'đ' to 'd', 'ð' to 'd', 'þ' to 't',
        )

        /** Typed without moving to a key: hamza, half-space and joiners, tatweel. */
        private val SKIP = hashSetOf('ء', '\u200C', '\u200D', '\u200E', '\u200F', 'ـ', '\u00AD')

        fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x1 - x2
            val dy = y1 - y2
            return sqrt(dx * dx + dy * dy)
        }

        fun polylineLength(xs: FloatArray, ys: FloatArray, n: Int): Float {
            var len = 0f
            for (i in 1 until n) len += dist(xs[i - 1], ys[i - 1], xs[i], ys[i])
            return len
        }

        /** Resamples the polyline to [SAMPLING_POINTS] points evenly spaced along its length. */
        fun resample(xs: FloatArray, ys: FloatArray, n: Int, outX: FloatArray, outY: FloatArray) {
            val m = outX.size
            val total = polylineLength(xs, ys, n)
            if (n < 2 || total <= 0f) {
                outX.fill(xs[0]); outY.fill(ys[0]); return
            }
            val step = total / (m - 1)
            outX[0] = xs[0]; outY[0] = ys[0]
            var seg = 1
            var segStartDist = 0f
            var segLen = dist(xs[0], ys[0], xs[1], ys[1])
            for (k in 1 until m - 1) {
                val target = k * step
                while (segStartDist + segLen < target && seg < n - 1) {
                    segStartDist += segLen
                    seg++
                    segLen = dist(xs[seg - 1], ys[seg - 1], xs[seg], ys[seg])
                }
                val t = if (segLen > 0f) ((target - segStartDist) / segLen).coerceIn(0f, 1f) else 0f
                outX[k] = xs[seg - 1] + (xs[seg] - xs[seg - 1]) * t
                outY[k] = ys[seg - 1] + (ys[seg] - ys[seg - 1]) * t
            }
            outX[m - 1] = xs[n - 1]; outY[m - 1] = ys[n - 1]
        }

        /** Scales the points so the longer side of their bounding box is 1 and centres the box on 0 (in place OK). */
        fun normalize(xs: FloatArray, ys: FloatArray, outX: FloatArray, outY: FloatArray) {
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (i in xs.indices) {
                minX = min(minX, xs[i]); maxX = max(maxX, xs[i])
                minY = min(minY, ys[i]); maxY = max(maxY, ys[i])
            }
            val side = max(max(maxX - minX, maxY - minY), 0.00001f)
            val cx = (minX + maxX) / 2
            val cy = (minY + maxY) / 2
            for (i in xs.indices) {
                outX[i] = (xs[i] - cx) / side
                outY[i] = (ys[i] - cy) / side
            }
        }

        @Suppress("unused")
        private fun absDiff(a: Float, b: Float) = abs(a - b)
    }
}
