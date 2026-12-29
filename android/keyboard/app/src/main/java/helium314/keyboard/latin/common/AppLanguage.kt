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
 * Android 13 and later: the per-app language, which the system keeps across configuration
 * changes for every component (activities, the IME service, the spell checker).
 * Older Android: activities get a wrapped base context and services update their resources.
 */
object AppLanguage {
    val LOCALE: Locale = Locale.forLanguageTag("fa")

    /** Called once from [helium314.keyboard.latin.App.onCreate]. */
    fun apply(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            if (manager.applicationLocales.toLanguageTags() != LOCALE.toLanguageTag())
                manager.applicationLocales = LocaleList(LOCALE)
        } else {
            force(context.resources)
        }
    }

    /** For an activity's attachBaseContext. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(LOCALE)
        config.setLayoutDirection(LOCALE)
        return base.createConfigurationContext(config)
    }

    /** For services before Android 13, at creation and after each configuration change. */
    @Suppress("DEPRECATION")
    fun force(resources: Resources) {
        if (Build.VERSION.SDK_INT >= 33) return
        val current = resources.configuration
        if (current.locale == LOCALE) return
        val config = Configuration(current)
        config.setLocale(LOCALE)
        config.setLayoutDirection(LOCALE)
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}
