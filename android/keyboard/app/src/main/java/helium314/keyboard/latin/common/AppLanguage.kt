// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.common

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Parnevis speaks Persian only: its own screens, guide and keyboard texts are always shown
 * in Persian, whatever the phone's language. Keyboard layouts are not affected; they follow
 * the enabled subtypes as before.
 *
 * Android 13 and later also set the per-app language, so the system shows Persian in its own
 * lists and keeps it across configuration changes. That takes effect only from the next start
 * of the process, so activities always wrap their base context and services always update
 * their resources too (on a fresh install the first screens were otherwise in English).
 */
object AppLanguage {
    val LOCALE: Locale = Locale.forLanguageTag("fa")

    /** Called once from [helium314.keyboard.latin.App.onCreate]. */
    fun apply(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java)
            if (manager != null && manager.applicationLocales.toLanguageTags() != LOCALE.toLanguageTag())
                manager.applicationLocales = LocaleList(LOCALE)
        }
        force(context.resources)
    }

    /** For an activity's attachBaseContext. */
    fun wrap(base: Context): Context {
        @Suppress("DEPRECATION")
        if (base.resources.configuration.locale.language == LOCALE.language) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(LOCALE)
        config.setLayoutDirection(LOCALE)
        return base.createConfigurationContext(config)
    }

    /** For services, at creation and after each configuration change. */
    @Suppress("DEPRECATION")
    fun force(resources: Resources) {
        val current = resources.configuration
        if (current.locale.language == LOCALE.language) return
        val config = Configuration(current)
        config.setLocale(LOCALE)
        config.setLayoutDirection(LOCALE)
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}
