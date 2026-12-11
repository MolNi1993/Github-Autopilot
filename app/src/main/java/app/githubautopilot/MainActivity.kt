package app.githubautopilot

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import app.githubautopilot.data.DebugLog
import app.githubautopilot.service.UploadService
import app.githubautopilot.ui.AppRoot
import kotlin.system.exitProcess

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        UploadService.createChannels(this)
        setContent { AppRoot(this) }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        Session.uiVisible = true
    }

    override fun onStop() {
        Session.uiVisible = false
        super.onStop()
    }

    /** A ZIP opened with or shared to this app from another app. */
    private fun handleIntent(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (uri != null) {
            DebugLog.d("App", "ZIP received from another app (${intent?.action})")
            Session.launchLoad(this, uri)
        }
    }

    fun toast(resId: Int) = Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()

    fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (e: ActivityNotFoundException) {
            copy(url)
        }
    }

    fun copy(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Github Autopilot", text))
        // From Android 13 on the system shows its own confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(R.string.copied)
    }

    fun shareLog() {
        val file = DebugLog.file()?.takeIf { it.exists() } ?: return
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(DebugLog.FILE_NAME, uri)
        startActivity(Intent.createChooser(send, getString(R.string.action_share)))
    }

    fun saveLogTo(target: Uri) {
        val file = DebugLog.file()?.takeIf { it.exists() } ?: return
        try {
            contentResolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            toast(R.string.log_saved)
        } catch (e: Exception) {
            DebugLog.d("App", "saving the log failed: ${e.javaClass.simpleName}")
        }
    }

    /** Cancels a running job, closes the app and ends the process, so that the next start is a fresh one. */
    fun exitApp() {
        DebugLog.d("App", "exit")
        UploadService.cancel(this)
        stopService(Intent(this, UploadService::class.java))
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed({ exitProcess(0) }, 500)
    }
}
