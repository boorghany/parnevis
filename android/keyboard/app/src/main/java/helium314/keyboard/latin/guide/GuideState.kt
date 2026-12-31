// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: when the "what's new" guide and its in-keyboard hints are shown (each only a few times).
package helium314.keyboard.latin.guide

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File

/**
 * Show-once bookkeeping for the guide, kept in the keyboard's device-protected preferences.
 *
 * - After an update from the voice-only app (or from a keyboard version before [FIRST_GUIDED_VERSION]) and after a
 *   fresh install, the guide is pending: the settings app opens it once (after the setup wizard, if that is needed).
 * - For the same users the keyboard shows a coach mark pointing at the mic key on its first [COACH_OPENS] opens,
 *   until the mic is used or the mark is tapped; then, if the guide was not seen yet, one chip that opens it.
 */
object GuideState {
    const val PREF_PENDING = "pd_guide_pending"
    const val PREF_REASON = "pd_guide_reason"
    const val PREF_COACH_LEFT = "pd_guide_coach_left"
    const val PREF_CHIP_PENDING = "pd_guide_chip_pending"

    const val REASON_UPDATE = "update"
    const val REASON_FRESH = "fresh"

    /** The first version code with this guide (2.0.0). Updates from earlier versions see it once. */
    const val FIRST_GUIDED_VERSION = 33
    const val COACH_OPENS = 3

    enum class Hint { NONE, COACH_MARK, GUIDE_CHIP }

    /**
     * Called once per version change, before the stored version code is updated.
     * [oldVersion] is the stored keyboard version code (0 if none: fresh install or update from the voice-only app,
     * which kept no keyboard preferences), [hadVoiceOnlyApp] whether the voice-only app's files are present.
     */
    fun onVersionChange(prefs: SharedPreferences, oldVersion: Int, newVersion: Int, hadVoiceOnlyApp: Boolean) {
        if (oldVersion == newVersion) return
        val reason = when {
            oldVersion == 0 && hadVoiceOnlyApp -> REASON_UPDATE
            oldVersion == 0 -> REASON_FRESH
            oldVersion < FIRST_GUIDED_VERSION -> REASON_UPDATE
            else -> return // already had the guide
        }
        prefs.edit {
            putBoolean(PREF_PENDING, true)
            putString(PREF_REASON, reason)
            putInt(PREF_COACH_LEFT, COACH_OPENS)
            putBoolean(PREF_CHIP_PENDING, true)
        }
    }

    fun reason(prefs: SharedPreferences): String? = prefs.getString(PREF_REASON, null)

    /** Whether the settings app should open the guide now (it then calls [onGuideShown]). */
    fun shouldShowGuide(prefs: SharedPreferences) = prefs.getBoolean(PREF_PENDING, false)

    /** The guide was opened (automatically, from the chip or from About): no automatic showing and no chip any more. */
    fun onGuideShown(prefs: SharedPreferences) = prefs.edit {
        putBoolean(PREF_PENDING, false)
        putBoolean(PREF_CHIP_PENDING, false)
    }

    /** The hint for this keyboard opening; counts it as shown. */
    fun nextHint(prefs: SharedPreferences, micKeyVisible: Boolean): Hint {
        val coachLeft = prefs.getInt(PREF_COACH_LEFT, 0)
        if (coachLeft > 0 && micKeyVisible) {
            prefs.edit { putInt(PREF_COACH_LEFT, coachLeft - 1) }
            return Hint.COACH_MARK
        }
        if (coachLeft > 0) return Hint.NONE // the mic key is hidden in this field; keep the coach mark for later
        if (prefs.getBoolean(PREF_CHIP_PENDING, false)) {
            prefs.edit { putBoolean(PREF_CHIP_PENDING, false) }
            return Hint.GUIDE_CHIP
        }
        return Hint.NONE
    }

    /** The mic was used, or the coach mark was tapped: no more coach marks. */
    fun onMicUsed(prefs: SharedPreferences) {
        if (prefs.getInt(PREF_COACH_LEFT, 0) != 0) prefs.edit { putInt(PREF_COACH_LEFT, 0) }
    }

    fun onCoachMarkDismissed(prefs: SharedPreferences) = onMicUsed(prefs)

    /**
     * Whether the voice-only app (the same package before 2.0) left its files: it wrote its log on every keyboard
     * start and kept its settings in "settings" and "emoji" preference files, none of which the keyboard uses.
     */
    fun hadVoiceOnlyApp(context: Context): Boolean = try {
        val dataDir = context.filesDir.parentFile
        val candidates = listOfNotNull(
            context.getExternalFilesDir(null)?.let { File(it, "PersianDictation.log") },
            File(context.filesDir, "PersianDictation.log"),
            dataDir?.let { File(it, "shared_prefs/settings.xml") },
            dataDir?.let { File(it, "shared_prefs/emoji.xml") },
        )
        candidates.any { it.exists() }
    } catch (_: Exception) {
        false // e.g. credential storage still locked: counts as a fresh install, which also shows the guide once
    }
}
