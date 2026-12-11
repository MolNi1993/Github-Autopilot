package app.githubautopilot

import android.app.Application
import app.githubautopilot.data.DebugLog
import app.githubautopilot.data.Settings
import app.githubautopilot.service.UploadService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val settings = Settings(this)
        DebugLog.init(this, settings)
        DebugLog.d("App", "language=${settings.language} languageChosen=${settings.languageChosen}")
        UploadService.createChannels(LocaleHelper.wrap(this))
        // Leftover copy of a ZIP from an earlier start: the form is empty again, so it is not needed.
        runCatching { java.io.File(cacheDir, "input").deleteRecursively() }
    }
}
