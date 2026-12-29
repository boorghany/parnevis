// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: what the spell checker relies on for Persian. The native lookups themselves can't run on the
// JVM, so this checks the dictionary data they read: every not_a_word "swipe spelling" («اقا», «میدونم») is not a
// valid word and has the real word as a whitelist shortcut (the native suggester puts whitelist targets first), and
// the real words with a half-space are valid words.
package helium314.keyboard.latin.spellcheck

import helium314.keyboard.latin.gesture.DictFileReader
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PersianSpellCheckTest {
    @Test fun punctuationIsStrippedButHalfSpaceKept() {
        val r = AndroidWordLevelSpellCheckerSession.PERSIAN_PUNCTUATION_REGEX
        assertEquals("سلام", "سلام،".replace(r, ""))
        assertEquals("چی", "«چی؟»".replace(r, ""))
        assertEquals("می\u200Cدونم", "می\u200Cدونم؛".replace(r, ""))
    }

    @Test fun swipeSpellingsPointToRealWords() {
        val valid = HashSet<String>()
        val notAWord = HashMap<String, List<Pair<String, Int>>>()
        DictFileReader.read(File("src/main/assets/dicts/main_fa.dict")) { e ->
            if (e.isNotAWord) notAWord[e.word] = e.shortcuts else valid.add(e.word)
        }
        assertTrue(notAWord.size > 1000, "expected many swipe spellings, got ${notAWord.size}")
        for ((spelling, real) in listOf("اقا" to "آقا", "میدونم" to "می\u200Cدونم", "مسیله" to "مسئله")) {
            assertTrue(spelling !in valid, "$spelling must not be a valid word")
            val targets = notAWord[spelling] ?: error("$spelling is missing")
            assertEquals(real, targets.first { it.second == 15 }.first, "whitelist target of $spelling")
            assertTrue(real in valid, "$real must be a valid word")
        }
        val withoutWhitelist = notAWord.filterValues { list -> list.none { it.second == 15 && it.first in valid } }
        assertTrue(withoutWhitelist.isEmpty(), "not_a_word entries without a valid whitelist target: ${withoutWhitelist.keys.take(10)}")
    }
}
