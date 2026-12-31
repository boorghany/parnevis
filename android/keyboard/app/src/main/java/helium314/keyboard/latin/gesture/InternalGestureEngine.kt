// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the internal swipe engine inside HeliBoard's normal gesture path. When it is selected (or
// Google's gesture library isn't installed), DictionaryFacilitatorImpl.getSuggestionResults sends batch (gesture)
// input here instead of to the native dictionaries; the results go through Suggest, the suggestion strip, the
// gesture preview text and commit exactly as the library's do.
//
// Vocabulary: each locale's main dictionary file is read once in the background (DictFileReader, about 1 s for the
// 360k-word Persian dictionary on a phone, ~7 MB of heap) plus the user's learned and personal words (refreshed at
// most once a minute). Per keyboard geometry the vocabulary is indexed by start/end key (a few MB, built on the first
// gesture of that layout). The previous word's n-gram probability from the main and user-history dictionaries
// rescores the best candidates.
package helium314.keyboard.latin.gesture

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.dictionary.DictionaryFactory
import helium314.keyboard.latin.dictionary.ExpandableBinaryDictionary
import helium314.keyboard.latin.utils.DictionaryInfoUtils
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.max

object InternalGestureEngine {
    private const val TAG = "InternalGesture"

    /** Settings value of [PREF_GESTURE_ENGINE]. */
    const val PREF_GESTURE_ENGINE = "pd_gesture_engine"
    const val ENGINE_INTERNAL = "internal"
    const val ENGINE_GOOGLE = "google"

    /** The person's choice; unset = Google if its library is installed (keeps it for those who have it), else internal. */
    fun selectedEngine(prefs: SharedPreferences): String =
        prefs.getString(PREF_GESTURE_ENGINE, null) ?: if (JniUtils.sHaveGestureLib) ENGINE_GOOGLE else ENGINE_INTERNAL

    /** The engine actually used: internal whenever Google's library isn't loaded. */
    fun useInternal(prefs: SharedPreferences) = !JniUtils.sHaveGestureLib || selectedEngine(prefs) == ENGINE_INTERNAL

    private const val MAX_RESULTS = 18
    private const val RESCORE_CANDIDATES = 30
    private const val USER_WORDS_REFRESH_MS = 60_000L
    private const val MAX_LOCALES = 3
    /** Frequency (0..255) given to learned words that aren't in the main dictionary. */
    private const val USER_WORD_FREQUENCY = 150

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pd-swipe-vocabulary").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
    }
    private val mainVocabularies = ConcurrentHashMap<Locale, SwipeVocabulary>()
    private val userVocabularies = ConcurrentHashMap<Locale, SwipeVocabulary>()
    private val loading: MutableSet<Locale> = java.util.Collections.newSetFromMap(ConcurrentHashMap<Locale, Boolean>()) // newKeySet needs API 24
    private val userWordsLoadedAt = ConcurrentHashMap<Locale, Long>()
    private val localeOrder = ArrayList<Locale>() // most recently used last

    @Volatile private var classifier: GlideTypingClassifier? = null
    @Volatile private var classifierSignature = 0L
    private val indexes = HashMap<SwipeVocabulary, GlideTypingClassifier.Index>()

    /** Starts loading the vocabularies of [locales] in the background (no-op when already loaded). */
    fun prepare(context: Context, locales: Collection<Locale>) {
        val app = context.applicationContext ?: context
        for (locale in locales) {
            touch(locale)
            if (mainVocabularies.containsKey(locale) || !loading.add(locale)) continue
            executor.execute {
                try {
                    val t = System.currentTimeMillis()
                    val file = mainDictFile(app, locale)
                    val vocabulary = file?.let { SwipeVocabulary.fromDictFile(it) }
                    if (vocabulary != null) {
                        mainVocabularies[locale] = vocabulary
                        Log.i(TAG, "vocabulary $locale: ${vocabulary.size} words, ~${vocabulary.memoryBytes / 1024} KB, ${System.currentTimeMillis() - t} ms")
                    } else Log.w(TAG, "no readable main dictionary for $locale (${file?.name})")
                } catch (e: Throwable) {
                    Log.e(TAG, "could not read the main dictionary for $locale", e)
                } finally {
                    loading.remove(locale)
                }
            }
        }
    }

    private fun touch(locale: Locale) = synchronized(localeOrder) {
        localeOrder.remove(locale)
        localeOrder.add(locale)
        while (localeOrder.size > MAX_LOCALES) {
            val old = localeOrder.removeAt(0)
            mainVocabularies.remove(old)?.let { v -> synchronized(indexes) { indexes.remove(v) } }
            userVocabularies.remove(old)?.let { v -> synchronized(indexes) { indexes.remove(v) } }
            userWordsLoadedAt.remove(old)
        }
    }

    /** The main dictionary file HeliBoard uses for the locale: one the person added, else the bundled one. */
    private fun mainDictFile(context: Context, locale: Locale): File? {
        val (extracted, nonExtracted) = DictionaryFactory.getAvailableDictsForLocale(locale, context, false)
        extracted.filter { it.name.substringBefore(".").substringBefore("_") == Dictionary.TYPE_MAIN }
            .sortedBy { !it.name.endsWith(DictionaryInfoUtils.USER_DICTIONARY_SUFFIX) }
            .firstOrNull()?.let { return it }
        val asset = nonExtracted.firstOrNull { it.substringBefore("_") == Dictionary.TYPE_MAIN } ?: return null
        return DictionaryInfoUtils.extractAssetsDictionary(asset, locale, context)
    }

    /** What the engine needs from one of the facilitator's dictionary groups. */
    class LocaleDicts(
        val locale: Locale,
        /** log weight added to this locale's scores (multilingual typing), 0 for the main one */
        val logWeight: Float,
        val mainDict: Dictionary?,
        val userDicts: List<ExpandableBinaryDictionary>,
        val isBlacklisted: (String) -> Boolean,
    )

    fun getSuggestions(
        context: Context, composedData: ComposedData, ngramContext: NgramContext, keyboard: Keyboard,
        groups: List<LocaleDicts>, blockOffensive: Boolean,
    ): List<SuggestedWordInfo> {
        val pointers = composedData.mInputPointers
        val n = pointers.pointerSize
        if (n < 2) return emptyList()
        prepare(context, groups.map { it.locale })
        val keys = SwipeKeys.of(keyboard)
        if (keys.size < 2) return emptyList()
        val c = classifierFor(keys)

        val sources = ArrayList<GlideTypingClassifier.Source>()
        for (group in groups) {
            refreshUserWords(group)
            mainVocabularies[group.locale]?.let { sources.add(GlideTypingClassifier.Source(indexFor(c, it), group.logWeight, group)) }
            userVocabularies[group.locale]?.let { sources.add(GlideTypingClassifier.Source(indexFor(c, it), group.logWeight, group)) }
        }
        if (sources.isEmpty()) return emptyList() // still loading

        val xs = pointers.xCoordinates
        val ys = pointers.yCoordinates
        val gesture = GlideTypingClassifier.Gesture(FloatArray(n) { xs[it].toFloat() }, FloatArray(n) { ys[it].toFloat() }, n)
        val candidates = c.decode(gesture, sources, RESCORE_CANDIDATES) { vocab, i ->
            !(blockOffensive && vocab.isPossiblyOffensive(i))
        }

        // rescore with the previous word: an n-gram's probability replaces the word's own frequency when higher
        val hasContext = ngramContext.isValid && ngramContext.prevWordCount > 0
        val lmWeight = c.params.lmWeight
        val scored = ArrayList<Pair<GlideTypingClassifier.Candidate, Float>>(candidates.size)
        for (cand in candidates) {
            val group = cand.source as LocaleDicts
            if (group.isBlacklisted(cand.word)) continue
            var f = cand.frequency
            if (hasContext) {
                group.mainDict?.let { f = max(f, it.getNgramProbability(ngramContext, cand.word)) }
                for (d in group.userDicts) f = max(f, userNgramProbability(d, ngramContext, cand.word))
            }
            scored.add(cand to cand.spatialScore + f * lmWeight + group.logWeight)
        }
        scored.sortByDescending { it.second }
        return scored.take(MAX_RESULTS).map { (cand, score) ->
            val group = cand.source as LocaleDicts
            SuggestedWordInfo(cand.word, "", toIntScore(score), SuggestedWordInfo.KIND_CORRECTION,
                group.mainDict ?: Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
        }
    }

    private fun userNgramProbability(d: ExpandableBinaryDictionary, ngramContext: NgramContext, word: String): Int =
        if (d.mDictType == Dictionary.TYPE_USER_HISTORY) d.getNgramProbability(ngramContext, word).coerceAtMost(255) else Dictionary.NOT_A_PROBABILITY

    /** Log-likelihoods (about -60..8) to positive ints that keep their order. */
    private fun toIntScore(score: Float) = ((score + 100f).coerceAtLeast(0f) * 10_000f).toInt()

    private fun classifierFor(keys: List<SwipeKey>): GlideTypingClassifier {
        val signature = SwipeKeys.signature(keys)
        classifier?.let { if (classifierSignature == signature) return it }
        val c = GlideTypingClassifier(keys)
        synchronized(indexes) { indexes.clear() }
        classifier = c
        classifierSignature = signature
        return c
    }

    private fun indexFor(c: GlideTypingClassifier, vocab: SwipeVocabulary): GlideTypingClassifier.Index = synchronized(indexes) {
        indexes.getOrPut(vocab) {
            val t = System.currentTimeMillis()
            c.Index(vocab).also { Log.i(TAG, "layout index: ${it.wordCount} words, ${System.currentTimeMillis() - t} ms") }
        }
    }

    /** The person's learned (user history) and personal-dictionary words, read in the background. */
    private fun refreshUserWords(group: LocaleDicts) {
        if (group.userDicts.isEmpty()) return
        val now = System.currentTimeMillis()
        val last = userWordsLoadedAt[group.locale]
        if (last != null && now - last < USER_WORDS_REFRESH_MS) return
        userWordsLoadedAt[group.locale] = now
        executor.execute {
            try {
                val builder = SwipeVocabulary.Builder()
                var count = 0
                for (dict in group.userDicts) {
                    for (property in dict.wordPropertiesForSyncing ?: continue) {
                        if (property.mIsNotAWord || property.mIsBeginningOfSentence) continue
                        val word = property.mWord ?: continue
                        if (word.length < 2 || group.mainDict?.isInDictionary(word) == true) continue // only words the main one lacks
                        val f = if (dict.mDictType == Dictionary.TYPE_USER) USER_WORD_FREQUENCY + 20 else USER_WORD_FREQUENCY
                        builder.add(word, f, property.mIsPossiblyOffensive)
                        count++
                    }
                }
                val old = userVocabularies[group.locale]
                if (count > 0) userVocabularies[group.locale] = builder.build() else userVocabularies.remove(group.locale)
                if (old != null) synchronized(indexes) { indexes.remove(old) }
            } catch (e: Throwable) {
                Log.w(TAG, "could not read the user's words for ${group.locale}", e)
            }
        }
    }
}
