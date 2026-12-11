package app.githubautopilot

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.githubautopilot.core.ErrCode
import app.githubautopilot.core.FormState
import app.githubautopilot.core.Msg
import app.githubautopilot.core.PipelineState
import app.githubautopilot.core.RunResult
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.core.Warn
import app.githubautopilot.core.ZipAnalyzer
import app.githubautopilot.core.ZipBundle
import app.githubautopilot.data.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Phase { IDLE, RUNNING, SUCCESS, FAILED, CANCELLED }

data class RunState(
    val phase: Phase = Phase.IDLE,
    val percent: Int = 0,
    val elapsedMs: Long = 0,
    val remainingMs: Long? = null,
    val steps: Map<StepId, StepStatus> = emptyMap(),
    val message: Msg? = null,
    /** Waiting for a limit or repeating a request; shown instead of [message] while set. */
    val transient: Msg? = null,
    val errorCode: ErrCode? = null,
    val errorDetail: String = "",
    val result: RunResult? = null,
)

/** What the user interface shows about the chosen ZIP. */
data class ZipInfo(
    val displayName: String,
    val error: String? = null,
    val structured: Boolean = false,
    val hasManifest: Boolean = false,
    val repoFiles: Int = 0,
    val repoBytes: Long = 0,
    val assets: List<Pair<String, Long>> = emptyList(),
    val assetBytes: Long = 0,
    val warnings: List<Warn> = emptyList(),
)

/**
 * State shared by the screen and the background service. It lives as long as the process,
 * so it survives a change of language or a rotated screen.
 */
object Session {
    val form = MutableStateFlow(FormState())
    val zip = MutableStateFlow<ZipInfo?>(null)
    val run = MutableStateFlow(RunState())
    val loading = MutableStateFlow(false)

    /** Bumped whenever a token is saved or removed, so that the screens look again. */
    val tokenVersion = MutableStateFlow(0)

    @Volatile var bundle: ZipBundle? = null
    @Volatile var pipelineState: PipelineState? = null

    /** True while the main screen is visible; then no result notification is needed. */
    @Volatile var uiVisible = false

    val isRunning: Boolean get() = run.value.phase == Phase.RUNNING

    private fun inputFile(context: Context) = File(File(context.cacheDir, "input").apply { mkdirs() }, "upload.zip")

    /** Not tied to a screen, so that reading a ZIP survives a rotation or a change of language. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun launchLoad(context: Context, uri: Uri) {
        val app = context.applicationContext
        scope.launch { loadZip(app, uri) }
    }

    suspend fun loadZip(context: Context, uri: Uri) {
        if (isRunning) return
        loading.value = true
        try {
            val name = withContext(Dispatchers.IO) { displayName(context, uri) }
            DebugLog.d("Zip", "loading a ZIP (${uri.scheme})")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    closeBundle()
                    val target = inputFile(context)
                    target.delete()
                    val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("cannot open")
                    input.use { source -> target.outputStream().use { source.copyTo(it, 256 * 1024) } }
                    ZipAnalyzer.open(target)
                }
            }
            val opened = result.getOrNull()
            if (opened == null) {
                val error = result.exceptionOrNull()
                DebugLog.d("Zip", "not readable: ${error?.javaClass?.simpleName}: ${error?.message}")
                zip.value = ZipInfo(name, error = error?.message ?: error?.javaClass?.simpleName ?: "?")
                return
            }
            bundle = opened
            pipelineState = null
            run.value = RunState()
            form.value = FormState.from(opened)
            zip.value = ZipInfo(
                displayName = name,
                structured = opened.structured,
                hasManifest = opened.manifest != null,
                repoFiles = opened.repoFiles.size,
                repoBytes = opened.repoBytes,
                assets = opened.assets.map { it.name to it.size },
                assetBytes = opened.assetBytes,
                warnings = opened.warnings,
            )
            DebugLog.d(
                "Zip",
                "opened: structured=${opened.structured} manifest=${opened.manifest != null} repoFiles=${opened.repoFiles.size}" +
                    " (${opened.repoBytes} B) assets=${opened.assets.size} (${opened.assetBytes} B) warnings=${opened.warnings.map { it.code }}",
            )
        } finally {
            loading.value = false
        }
    }

    private fun displayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "ZIP"
    }

    private fun closeBundle() {
        bundle?.close()
        bundle = null
    }

    /** Clears everything the user entered: the ZIP, the form and the last result. Token and settings stay. */
    fun reset(context: Context) {
        if (isRunning) return
        closeBundle()
        runCatching { inputFile(context).delete() }
        pipelineState = null
        zip.value = null
        form.value = FormState()
        run.value = RunState()
        DebugLog.d("App", "entries reset")
    }
}
