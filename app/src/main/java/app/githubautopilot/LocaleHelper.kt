package app.githubautopilot

import android.content.Context
import android.content.res.Configuration
import app.githubautopilot.data.Settings
import java.util.Locale

/** The language is chosen inside the app, independent of the system language. */
object LocaleHelper {
    fun locale(context: Context): Locale = Locale.forLanguageTag(Settings.languageOf(context))

    /** A context whose resources and layout direction follow the chosen language. */
    fun wrap(base: Context): Context {
        val locale = locale(base)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
