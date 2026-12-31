// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the guide and its in-keyboard hints show only as often as intended.
package helium314.keyboard.latin.guide

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.guide.GuideState.Hint
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class GuideStateTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences("guide_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @Test fun updateFromVoiceOnlyAppShowsGuideOnce() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = true)
        assertEquals(GuideState.REASON_UPDATE, GuideState.reason(prefs))
        assertTrue(GuideState.shouldShowGuide(prefs))
        GuideState.onGuideShown(prefs)
        assertFalse(GuideState.shouldShowGuide(prefs))
        // a later update does not bring it back
        GuideState.onVersionChange(prefs, 33, 34, hadVoiceOnlyApp = true)
        assertFalse(GuideState.shouldShowGuide(prefs))
    }

    @Test fun freshInstallShowsGuideOnce() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = false)
        assertEquals(GuideState.REASON_FRESH, GuideState.reason(prefs))
        assertTrue(GuideState.shouldShowGuide(prefs))
        GuideState.onGuideShown(prefs)
        assertFalse(GuideState.shouldShowGuide(prefs))
    }

    @Test fun updateFromOlderKeyboardShowsGuide() {
        GuideState.onVersionChange(prefs, 32, 33, hadVoiceOnlyApp = false)
        assertTrue(GuideState.shouldShowGuide(prefs))
        assertEquals(GuideState.REASON_UPDATE, GuideState.reason(prefs))
    }

    @Test fun sameOrNewerVersionShowsNothing() {
        GuideState.onVersionChange(prefs, 33, 33, hadVoiceOnlyApp = true)
        GuideState.onVersionChange(prefs, 33, 40, hadVoiceOnlyApp = false)
        assertFalse(GuideState.shouldShowGuide(prefs))
        assertEquals(Hint.NONE, GuideState.nextHint(prefs, micKeyVisible = true))
    }

    @Test fun coachMarkAtMostThreeTimesThenChipOnce() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = true)
        repeat(GuideState.COACH_OPENS) { assertEquals(Hint.COACH_MARK, GuideState.nextHint(prefs, true)) }
        assertEquals(Hint.GUIDE_CHIP, GuideState.nextHint(prefs, true))
        repeat(5) { assertEquals(Hint.NONE, GuideState.nextHint(prefs, true)) }
    }

    @Test fun usingTheMicEndsCoachMarks() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = true)
        assertEquals(Hint.COACH_MARK, GuideState.nextHint(prefs, true))
        GuideState.onMicUsed(prefs)
        assertEquals(Hint.GUIDE_CHIP, GuideState.nextHint(prefs, true))
        assertEquals(Hint.NONE, GuideState.nextHint(prefs, true))
    }

    @Test fun dismissingCoachMarkEndsIt() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = false)
        assertEquals(Hint.COACH_MARK, GuideState.nextHint(prefs, true))
        GuideState.onCoachMarkDismissed(prefs)
        assertEquals(Hint.GUIDE_CHIP, GuideState.nextHint(prefs, true))
    }

    @Test fun noChipOnceTheGuideWasSeen() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = true)
        GuideState.onGuideShown(prefs)
        GuideState.onMicUsed(prefs)
        assertEquals(Hint.NONE, GuideState.nextHint(prefs, true))
    }

    @Test fun hiddenMicKeepsCoachMarkForLater() {
        GuideState.onVersionChange(prefs, 0, 33, hadVoiceOnlyApp = true)
        repeat(4) { assertEquals(Hint.NONE, GuideState.nextHint(prefs, micKeyVisible = false)) }
        assertEquals(Hint.COACH_MARK, GuideState.nextHint(prefs, true))
    }

    @Test fun detectsVoiceOnlyAppFiles() {
        val sharedPrefs = File(context.filesDir.parentFile, "shared_prefs").apply { mkdirs() }
        File(sharedPrefs, "settings.xml").delete()
        context.getExternalFilesDir(null)?.let { File(it, "PersianDictation.log").delete() }
        assertFalse(GuideState.hadVoiceOnlyApp(context))
        File(sharedPrefs, "settings.xml").writeText("<map />")
        assertTrue(GuideState.hadVoiceOnlyApp(context))
        File(sharedPrefs, "settings.xml").delete()
        val log = File(context.getExternalFilesDir(null) ?: context.filesDir, "PersianDictation.log")
        log.writeText("ime created")
        assertTrue(GuideState.hadVoiceOnlyApp(context))
        log.delete()
    }
}
