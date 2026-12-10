package io.github.genetzhs.icingamonitor

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * In-app language (Settings → Language): "" follows the system, otherwise "en" or "el".
 * Read synchronously from plain prefs so it is available in attachBaseContext.
 */
object LocaleHelper {
    const val PREFS = "nagstamon_prefs"
    const val KEY_LANGUAGE = "app_language"
    val SUPPORTED = listOf("en", "el")

    fun language(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, "").orEmpty()
            .takeIf { it in SUPPORTED }.orEmpty()

    /** A context whose resources use the chosen language; the base context itself when following the system. */
    fun wrap(base: Context): Context {
        val lang = language(base)
        if (lang.isEmpty()) return base
        val locale = Locale.forLanguageTag(lang)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    /**
     * For code outside activities (services, receivers, notifications, widget): the application
     * context keeps the language it started with, so build strings from a freshly wrapped one.
     */
    fun localized(context: Context): Context = wrap(context.applicationContext)
}
