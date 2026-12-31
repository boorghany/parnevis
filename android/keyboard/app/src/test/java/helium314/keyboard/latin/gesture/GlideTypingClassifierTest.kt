// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: accuracy and speed of the internal swipe engine on synthetic gestures drawn over the real
// Persian (farsi) and English (qwerty) layouts, built by HeliBoard's KeyboardBuilder at a phone-like size, with the
// bundled main dictionaries as vocabulary.
package helium314.keyboard.latin.gesture

import android.view.inputmethod.EditorInfo
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowProximityInfo
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.UniqueKeysCache
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.utils.SubtypeUtilsAdditional
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class GlideTypingClassifierTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    private fun buildKeyboard(locale: Locale, layout: String): Keyboard {
        val subtype = SubtypeUtilsAdditional.createEmojiCapableAdditionalSubtype(locale, layout, true)
        val layoutParams = KeyboardLayoutSet.Params()
        fun set(name: String, value: Any) = KeyboardLayoutSet.Params::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(layoutParams, value)
        set("editorInfo", EditorInfo())
        set("subtype", RichInputMethodSubtype.get(subtype))
        // Poco X6 Pro: 1220 px wide; keyboard of about 4 rows of 150 px
        set("keyboardWidth", 1220)
        set("keyboardHeight", 640)
        val builder = KeyboardBuilder(latinIME, KeyboardParams(UniqueKeysCache.NO_CACHE))
        builder.load(KeyboardId(KeyboardElement.ALPHABET, layoutParams))
        return builder.build()
    }

    private fun vocabulary(name: String): SwipeVocabulary {
        val t = System.nanoTime()
        val v = SwipeVocabulary.fromDictFile(File("src/main/assets/dicts/$name"))!!
        println("vocabulary $name: ${v.size} words, ~${v.memoryBytes / 1024} KB, read in ${(System.nanoTime() - t) / 1_000_000} ms")
        return v
    }

    /** A finger-like path: each key's point moved by [keyNoise] key sizes, joined by points every 1/8 key with
     *  small jitter, starting and ending off-centre as the vertices are. */
    private fun syntheticGesture(c: GlideTypingClassifier, path: IntArray, rnd: Random, keyNoise: Float, jitter: Float): GlideTypingClassifier.Gesture {
        val w = c.keyWidth
        val h = c.radius
        val vx = FloatArray(path.size) { c.keyCenterX(path[it]) + gauss(rnd) * keyNoise * w }
        val vy = FloatArray(path.size) { c.keyCenterY(path[it]) + gauss(rnd) * keyNoise * h }
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        xs.add(vx[0]); ys.add(vy[0])
        for (i in 1 until path.size) {
            val d = GlideTypingClassifier.dist(vx[i - 1], vy[i - 1], vx[i], vy[i])
            val steps = maxOf(2, (d / (w / 8)).toInt())
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                xs.add(vx[i - 1] + (vx[i] - vx[i - 1]) * t + gauss(rnd) * jitter * w)
                ys.add(vy[i - 1] + (vy[i] - vy[i - 1]) * t + gauss(rnd) * jitter * w)
            }
        }
        return GlideTypingClassifier.Gesture(xs.toFloatArray(), ys.toFloatArray(), xs.size)
    }

    private fun gauss(rnd: Random): Float {
        var u: Double
        var v: Double
        var s: Double
        do { u = rnd.nextDouble() * 2 - 1; v = rnd.nextDouble() * 2 - 1; s = u * u + v * v } while (s >= 1 || s == 0.0)
        return (u * kotlin.math.sqrt(-2 * kotlin.math.ln(s) / s)).toFloat()
    }

    private class Result(val name: String, val n: Int, val top1: Int, val top3: Int, val misses: List<String>) {
        override fun toString() = "%-34s n=%3d  top-1 %5.1f%%  top-3 %5.1f%%".format(name, n, 100.0 * top1 / n, 100.0 * top3 / n)
    }

    private fun evaluate(name: String, c: GlideTypingClassifier, index: GlideTypingClassifier.Index, words: List<String>,
                         keyNoise: Float, jitter: Float, seed: Int = 1): Result {
        val rnd = Random(seed)
        var top1 = 0
        var top3 = 0
        val misses = ArrayList<String>()
        val sources = listOf(GlideTypingClassifier.Source(index))
        for (word in words) {
            val path = c.keyPath(word) ?: continue
            val result = c.decode(syntheticGesture(c, path, rnd, keyNoise, jitter), sources, 5).map { it.word }
            if (result.firstOrNull() == word) top1++ else misses.add("$word→${result.take(3).joinToString("/")}")
            if (word in result.take(3)) top3++
        }
        return Result(name, words.size, top1, top3, misses)
    }

    /** Words the layout can swipe (2+ distinct keys), most frequent first, from vocabulary ranks [from, to). */
    private fun pick(c: GlideTypingClassifier, v: SwipeVocabulary, from: Int, to: Int, count: Int, filter: (String) -> Boolean = { true }): List<String> {
        val out = ArrayList<String>()
        for (i in from until minOf(to, v.size)) {
            val w = v.word(i)
            if (!filter(w) || (c.keyPath(w)?.size ?: 0) < 2) continue
            out.add(w)
        }
        if (out.size <= count) return out
        val step = out.size.toDouble() / count
        return (0 until count).map { out[(it * step).toInt()] }
    }

    @Test fun persianAndEnglishAccuracyAndSpeed() {
        val fa = buildKeyboard(Locale.forLanguageTag("fa"), "farsi")
        val en = buildKeyboard(Locale.ENGLISH, "qwerty")
        val faC = GlideTypingClassifier(SwipeKeys.of(fa))
        val enC = GlideTypingClassifier(SwipeKeys.of(en))
        println("farsi letter keys: ${faC.keys}, key ${faC.keyWidth} x radius ${faC.radius}; qwerty: ${enC.keys}, key ${enC.keyWidth}")
        assertTrue(faC.keys >= 32)
        assertEquals(26, enC.keys)

        val faV = vocabulary("main_fa.dict")
        val enV = vocabulary("main_en-US.dict")
        var t = System.nanoTime()
        val faI = faC.Index(faV)
        println("farsi index: ${faI.wordCount} swipeable words in ${(System.nanoTime() - t) / 1_000_000} ms")
        t = System.nanoTime()
        val enI = enC.Index(enV)
        println("qwerty index: ${enI.wordCount} swipeable words in ${(System.nanoTime() - t) / 1_000_000} ms")

        // base-key paths and real-word output
        assertEquals(faC.keyPath("اقا")!!.toList(), faC.keyPath("آقا")!!.toList())
        assertEquals(faC.keyPath("میدونم")!!.toList(), faC.keyPath("می\u200Cدونم")!!.toList())
        assertEquals(faC.keyPath("مسیله")!!.toList(), faC.keyPath("مسئله")!!.toList())
        val words = (0 until faV.size).asSequence().map { faV.word(it) }.toHashSet()
        assertTrue("اقا" !in words, "not_a_word swipe spellings must not be output")
        assertTrue("آقا" in words && "مسئله" in words && "می\u200Cدونم" in words)

        val faCommon = pick(faC, faV, 0, 2000, 300)
        val faMid = pick(faC, faV, 2000, 30000, 200)
        val faMadda = pick(faC, faV, 0, 40000, 60) { it.contains('آ') }
        val faHamza = pick(faC, faV, 0, 60000, 60) { it.any { ch -> ch in "ئؤأإء" } }
        val faZwnj = pick(faC, faV, 0, 30000, 80) { it.contains('\u200C') }
        val enCommon = pick(enC, enV, 0, 2000, 300) { w -> w.all { it.isLetter() || it == '\'' } }
        val enMid = pick(enC, enV, 2000, 30000, 200) { w -> w.all { it.isLetter() || it == '\'' } }

        val levels = listOf("normal" to (0.22f to 0.04f), "sloppy" to (0.35f to 0.06f))
        for ((level, noise) in levels) {
            println("--- noise: $level (key point sd ${noise.first} key, jitter sd ${noise.second} key)")
            val results = listOf(
                evaluate("fa common (top 2000)", faC, faI, faCommon, noise.first, noise.second),
                evaluate("fa mid (ranks 2000-30000)", faC, faI, faMid, noise.first, noise.second),
                evaluate("fa with آ", faC, faI, faMadda, noise.first, noise.second),
                evaluate("fa with hamza (ئ ؤ أ إ ء)", faC, faI, faHamza, noise.first, noise.second),
                evaluate("fa with half-space", faC, faI, faZwnj, noise.first, noise.second),
                evaluate("en common (top 2000)", enC, enI, enCommon, noise.first, noise.second),
                evaluate("en mid (ranks 2000-30000)", enC, enI, enMid, noise.first, noise.second),
            )
            results.forEach { println(it); println("   misses: " + it.misses.take(12).joinToString(", ")) }
            if (level == "normal") {
                assertTrue(results[0].top1 >= results[0].n * 0.7, "Persian common words top-1 too low")
                assertTrue(results[5].top1 >= results[5].n * 0.7, "English common words top-1 too low")
            }
        }

        // latency: full vocabulary, long and short words
        val rnd = Random(7)
        for ((name, pair) in listOf("farsi" to Triple(faC, faI, faCommon + faMid), "qwerty" to Triple(enC, enI, enCommon + enMid))) {
            val (c, index, list) = pair
            val sources = listOf(GlideTypingClassifier.Source(index))
            val gestures = list.mapNotNull { w -> c.keyPath(w)?.let { syntheticGesture(c, it, rnd, 0.22f, 0.04f) } }
            repeat(2) { gestures.forEach { g -> c.decode(g, sources, 5) } } // warm-up (JIT)
            val times = ArrayList<Long>()
            var compared = 0L
            for (g in gestures) {
                val s = System.nanoTime()
                c.decode(g, sources, 5)
                times.add(System.nanoTime() - s)
                compared += c.lastComparedCount
            }
            times.sort()
            println("latency $name: median %.2f ms, p95 %.2f ms, max %.2f ms; %d words compared on average".format(
                times[times.size / 2] / 1e6, times[times.size * 95 / 100] / 1e6, times.last() / 1e6, compared / gestures.size))
        }
    }

    @Test fun sweep() {
        if (System.getenv("SWIPE_SWEEP") == null) return
        val fa = buildKeyboard(Locale.forLanguageTag("fa"), "farsi")
        val en = buildKeyboard(Locale.ENGLISH, "qwerty")
        val faV = vocabulary("main_fa.dict")
        val enV = vocabulary("main_en-US.dict")
        val base = GlideTypingClassifier(SwipeKeys.of(fa))
        val baseEn = GlideTypingClassifier(SwipeKeys.of(en))
        val faSets = listOf(pick(base, faV, 0, 2000, 150), pick(base, faV, 2000, 30000, 150), pick(base, faV, 0, 30000, 80) { it.contains('\u200C') })
        val enSets = listOf(pick(baseEn, enV, 0, 2000, 150) { w -> w.all { it.isLetter() } }, pick(baseEn, enV, 2000, 30000, 150) { w -> w.all { it.isLetter() } })
        for (lm in listOf(0.02f, 0.03f, 0.04f)) for (loc in listOf(0.25f, 0.35f)) for (shape in listOf(0.05f, 0.07f)) {
            val p = GlideTypingClassifier.Params(shape, loc, lm)
            val fc = GlideTypingClassifier(SwipeKeys.of(fa), p); val fi = fc.Index(faV)
            val ec = GlideTypingClassifier(SwipeKeys.of(en), p); val ei = ec.Index(enV)
            val r = faSets.map { evaluate("", fc, fi, it, 0.35f, 0.06f) } + enSets.map { evaluate("", ec, ei, it, 0.35f, 0.06f) }
            println("SWEEP lm=$lm loc=$loc shape=$shape  " + r.joinToString("  ") { "%.0f/%.0f".format(100.0 * it.top1 / it.n, 100.0 * it.top3 / it.n) } +
                "  avg1=%.1f".format(r.map { 100.0 * it.top1 / it.n }.average()))
        }
    }
}
