package app.githubautopilot.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.githubautopilot.BuildConfig
import app.githubautopilot.MainActivity
import app.githubautopilot.R
import app.githubautopilot.Session
import app.githubautopilot.core.FormCheck
import app.githubautopilot.data.DebugLog
import app.githubautopilot.data.Settings
import app.githubautopilot.data.TokenStore
import app.githubautopilot.service.UploadService

@Composable
fun AppRoot(activity: MainActivity) {
    val settings = remember { Settings(activity) }
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    // Deliberately not saved: after the language was picked the activity is created again and must not ask twice.
    var askLanguage by remember { mutableStateOf(BuildConfig.LANGUAGE_PICKER_ON_FIRST_START && !settings.languageChosen) }

    val form by Session.form.collectAsStateWithLifecycle()
    val zip by Session.zip.collectAsStateWithLifecycle()
    val run by Session.run.collectAsStateWithLifecycle()
    val loading by Session.loading.collectAsStateWithLifecycle()
    val tokenVersion by Session.tokenVersion.collectAsStateWithLifecycle()
    val hasToken = remember(tokenVersion) { TokenStore.hasToken(activity) }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Session.launchLoad(activity, uri)
    }
    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) activity.saveLogTo(uri)
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // The job runs with or without the notification.
        UploadService.start(activity)
    }

    fun start() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else UploadService.start(activity)
    }

    fun changeLanguage(tag: String) {
        val changed = tag != settings.language
        settings.language = tag
        DebugLog.d("Settings", "language: $tag")
        if (changed) activity.recreate()
    }

    AppTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            if (askLanguage) {
                LanguageScreen(current = settings.language) { tag ->
                    askLanguage = false
                    changeLanguage(tag)
                }
                return@Surface
            }
            BackHandler(enabled = screen != Screen.MAIN) { screen = Screen.MAIN }
            when (screen) {
                Screen.MAIN -> MainScreen(
                    appName = remember { activity.applicationInfo.loadLabel(activity.packageManager).toString() },
                    form = form,
                    zip = zip,
                    run = run,
                    loading = loading,
                    hasToken = hasToken,
                    actions = MainActions(
                        onForm = { Session.form.value = it },
                        onPickZip = {
                            pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream"))
                        },
                        problems = { FormCheck.problems(Session.form.value, Session.bundle, TokenStore.hasToken(activity)) },
                        onStart = { start() },
                        onCancel = { UploadService.cancel(activity) },
                        onReset = {
                            Session.reset(activity)
                            activity.toast(R.string.reset_done)
                        },
                        onExit = { activity.exitApp() },
                        onNavigate = { screen = it },
                        onOpenUrl = { activity.openUrl(it) },
                        onCopy = { activity.copy(it) },
                    ),
                )
                Screen.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onBack = { screen = Screen.MAIN },
                    onLanguage = { changeLanguage(it) },
                    onOpenUrl = { activity.openUrl(it) },
                    onOpenLog = { screen = Screen.LOG },
                )
                Screen.LOG -> LogScreen(
                    onBack = { screen = Screen.MAIN },
                    onShare = { activity.shareLog() },
                    onSave = { saveLog.launch("github-autopilot-debug-log.txt") },
                    onDeleted = { activity.toast(R.string.log_deleted) },
                )
                Screen.HELP -> HelpScreen(onBack = { screen = Screen.MAIN }, onCopy = { activity.copy(it) })
            }
        }
    }
}
