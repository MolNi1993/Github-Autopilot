package app.githubautopilot.data

import android.content.Context
import android.os.Build
import app.githubautopilot.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** When the debug log writes: pure logic, covered by a unit test. */
object DebugPolicy {
    const val FIRST_INSTALL_WINDOW_MS = 24L * 60 * 60 * 1000

    fun isActive(now: Long, installTime: Long, processStart: Long, minutes: Int, permanent: Boolean, manual: Boolean): Boolean =
        manual || permanent ||
            now - installTime < FIRST_INSTALL_WINDOW_MS ||
            now - processStart < minutes * 60_000L
}

/**
 * The detailed debug log as a .txt file inside the app's private storage.
 * Active for 24 hours after the first installation, afterwards only for the configured
 * number of minutes after each start of the app, permanently if switched on, or until the
 * app is closed after "activate now". The token is never written.
 */
object DebugLog {
    private const val MAX_BYTES = 1024 * 1024L
    private val lock = Any()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)

    private var file: File? = null
    private var installTime = 0L
    private var processStart = 0L
    private var headerWritten = false

    @Volatile var minutes = 1
    @Volatile var permanent = false
    @Volatile var manual = false
        private set

    fun init(context: Context, settings: Settings) {
        synchronized(lock) {
            val dir = File(context.filesDir, "logs").apply { mkdirs() }
            file = File(dir, FILE_NAME)
            installTime = settings.installTime
            processStart = System.currentTimeMillis()
            minutes = settings.debugMinutes
            permanent = settings.debugPermanent
            headerWritten = false
        }
        d("App", "start")
    }

    fun isActive(): Boolean =
        DebugPolicy.isActive(System.currentTimeMillis(), installTime, processStart, minutes, permanent, manual)

    /** End of the current logging window in epoch milliseconds, or null for "no end". */
    fun activeUntil(): Long? {
        if (manual || permanent) return null
        return maxOf(installTime + DebugPolicy.FIRST_INSTALL_WINDOW_MS, processStart + minutes * 60_000L)
    }

    fun activateNow() {
        manual = true
        d("DebugLog", "activated by hand until the app is closed")
    }

    fun d(tag: String, message: String) {
        val target = file ?: return
        if (!isActive()) return
        synchronized(lock) {
            try {
                if (target.length() > MAX_BYTES) {
                    val old = File(target.parentFile, OLD_FILE_NAME)
                    old.delete()
                    target.renameTo(old)
                    headerWritten = false
                }
                val sb = StringBuilder()
                if (!headerWritten) {
                    sb.append("===== ").append(stamp.format(Date())).append(" session: ")
                        .append("version ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(") ")
                        .append(BuildConfig.FLAVOR).append('/').append(BuildConfig.BUILD_TYPE)
                        .append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")")
                        .append(" =====\n")
                    headerWritten = true
                }
                sb.append(stamp.format(Date())).append(' ').append(tag).append(": ").append(message).append('\n')
                target.appendText(sb.toString())
            } catch (e: Exception) {
                // Logging must never break the app.
            }
        }
    }

    fun file(): File? = file

    fun sizeBytes(): Long = file?.takeIf { it.exists() }?.length() ?: 0

    /** The end of the log for display; the file itself always contains everything. */
    fun tail(maxBytes: Int = 200_000): Pair<String, Boolean> {
        val target = file?.takeIf { it.exists() } ?: return "" to false
        synchronized(lock) {
            val length = target.length()
            if (length <= maxBytes) return target.readText() to false
            target.inputStream().use { input ->
                input.skip(length - maxBytes)
                val text = input.readBytes().toString(Charsets.UTF_8)
                return text.substringAfter('\n') to true
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            file?.delete()
            file?.parentFile?.let { File(it, OLD_FILE_NAME).delete() }
            headerWritten = false
        }
    }

    const val FILE_NAME = "debug-log.txt"
    private const val OLD_FILE_NAME = "debug-log-old.txt"
}
