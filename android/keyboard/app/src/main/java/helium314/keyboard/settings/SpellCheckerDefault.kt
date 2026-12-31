// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: guide the person to make this keyboard's spell checker the system default. Gboard's spell
// checker underlines every Persian word, and an app can't change the default itself (selected_spell_checker needs
// WRITE_SECURE_SETTINGS), so the setup wizard and a reminder card on the settings screen open the system screen.
package helium314.keyboard.settings

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.textservice.TextServicesManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs

object SpellCheckerDefault {
    const val PREF_STEP_DONE = "pd_spell_checker_step_done"
    const val PREF_REMINDER_DISMISSED = "pd_spell_checker_reminder_dismissed"

    /** true / false on Android 12+ (API 31); null below, where the default can't be read. */
    fun isOursDefault(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return try {
            val tsm = context.getSystemService(TextServicesManager::class.java) ?: return null
            tsm.isSpellCheckerEnabled && tsm.currentSpellCheckerInfo?.packageName == context.packageName
        } catch (e: Exception) {
            Log.w("SpellCheckerDefault", "could not read the default spell checker: $e")
            null
        }
    }

    /** The wizard step is done when ours is the default, or (where that can't be read) the person said so. */
    fun stepDone(context: Context): Boolean =
        isOursDefault(context) ?: context.prefs().getBoolean(PREF_STEP_DONE, false)

    /** Opens the system spell checker screen, else Languages & input. From an activity it opens in the same task,
     *  so that coming back (or the onboarding bringing itself back) leaves no stray settings screen behind. */
    fun openSystemSettings(context: Context) {
        val activity = context.findActivity()
        val intents = listOf(
            Intent("android.settings.SPELL_CHECKER_SETTINGS"),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$SpellCheckersSettingsActivity")),
            Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
        )
        for (intent in intents) {
            try {
                if (activity != null) activity.startActivity(intent)
                else context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }
}

internal tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Calls [onResume] whenever the screen comes back (e.g. from the system settings). */
@Composable
fun OnResume(onResume: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by androidx.compose.runtime.rememberUpdatedState(onResume) // the latest lambda, not the first one
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) current() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** Reminder at the top of the settings screen while (Android 12+) ours isn't the default; can be dismissed. */
@Composable
fun SpellCheckerReminderCard() {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    fun update() {
        show = SpellCheckerDefault.isOursDefault(ctx) == false &&
                !ctx.prefs().getBoolean(SpellCheckerDefault.PREF_REMINDER_DISMISSED, false)
    }
    OnResume { update() }
    if (!show) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(16.dp)
    ) {
        Text(stringResource(R.string.pd_spell_title), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.pd_spell_reminder), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = {
                ctx.prefs().edit { putBoolean(SpellCheckerDefault.PREF_REMINDER_DISMISSED, true) }
                show = false
            }) { Text(stringResource(R.string.pd_spell_dismiss)) }
            Button(onClick = { SpellCheckerDefault.openSystemSettings(ctx) }) { Text(stringResource(R.string.pd_spell_open)) }
        }
    }
}
