package app.githubautopilot.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.githubautopilot.BuildConfig

/** Plain app settings. Nothing in here is secret; the token lives in [TokenStore]. */
class Settings(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var language: String
        get() = prefs.getString(KEY_LANGUAGE, null) ?: BuildConfig.DEFAULT_LANGUAGE
        set(value) = prefs.edit { putString(KEY_LANGUAGE, value).putBoolean(KEY_LANGUAGE_CHOSEN, true) }

    /** False until the user has picked a language on the first-start screen. */
    var languageChosen: Boolean
        get() = prefs.getBoolean(KEY_LANGUAGE_CHOSEN, false)
        set(value) = prefs.edit { putBoolean(KEY_LANGUAGE_CHOSEN, value) }

    /** Moment of the very first start; the debug log is active for 24 hours from then on. */
    val installTime: Long
        get() {
            var value = prefs.getLong(KEY_INSTALL_TIME, 0)
            if (value == 0L) {
                value = System.currentTimeMillis()
                prefs.edit { putLong(KEY_INSTALL_TIME, value) }
            }
            return value
        }

    var debugMinutes: Int
        get() = prefs.getInt(KEY_DEBUG_MINUTES, 1).coerceIn(1, MAX_DEBUG_MINUTES)
        set(value) = prefs.edit { putInt(KEY_DEBUG_MINUTES, value.coerceIn(1, MAX_DEBUG_MINUTES)) }

    var debugPermanent: Boolean
        get() = prefs.getBoolean(KEY_DEBUG_PERMANENT, false)
        set(value) = prefs.edit { putBoolean(KEY_DEBUG_PERMANENT, value) }

    /** Pause between two writing requests in milliseconds. */
    var writePauseMs: Int
        get() = prefs.getInt(KEY_WRITE_PAUSE, 1000).coerceIn(0, 5000)
        set(value) = prefs.edit { putInt(KEY_WRITE_PAUSE, value.coerceIn(0, 5000)) }

    companion object {
        private const val FILE = "settings"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_LANGUAGE_CHOSEN = "language_chosen"
        private const val KEY_INSTALL_TIME = "install_time"
        private const val KEY_DEBUG_MINUTES = "debug_minutes"
        private const val KEY_DEBUG_PERMANENT = "debug_permanent"
        private const val KEY_WRITE_PAUSE = "write_pause_ms"
        const val MAX_DEBUG_MINUTES = 100_000

        /** Language tag and the name of the language in that language. */
        val LANGUAGES: List<Pair<String, String>> = listOf(
            "de" to "Deutsch",
            "en" to "English",
            "zh" to "中文（普通话）",
            "hi" to "हिन्दी",
            "es" to "Español",
            "fr" to "Français",
            "ar" to "العربية",
            "bn" to "বাংলা",
            "pt" to "Português",
            "ru" to "Русский",
            "ur" to "اردو",
        )

        /** Used before an instance exists, while the activity context is being created. */
        fun languageOf(context: Context): String =
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, null) ?: BuildConfig.DEFAULT_LANGUAGE
    }
}
