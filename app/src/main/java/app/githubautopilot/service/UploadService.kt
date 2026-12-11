package app.githubautopilot.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.githubautopilot.BuildConfig
import app.githubautopilot.LocaleHelper
import app.githubautopilot.MainActivity
import app.githubautopilot.Phase
import app.githubautopilot.R
import app.githubautopilot.RunState
import app.githubautopilot.Session
import app.githubautopilot.core.CancelledException
import app.githubautopilot.core.Env
import app.githubautopilot.core.ErrCode
import app.githubautopilot.core.GitHubApi
import app.githubautopilot.core.Msg
import app.githubautopilot.core.Pipeline
import app.githubautopilot.core.PipelineException
import app.githubautopilot.core.PipelineState
import app.githubautopilot.core.ProgressTracker
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.data.DebugLog
import app.githubautopilot.data.Settings
import app.githubautopilot.data.TokenStore
import app.githubautopilot.ui.Texts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Runs the job as a foreground service, so that it continues while another app is in front
 * or the screen is off. Android limits this kind of work to six hours per day.
 */
class UploadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var api: GitHubApi? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile private var cancelled = false
    @Volatile private var timedOut = false

    private val texts: Context by lazy { LocaleHelper.wrap(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                DebugLog.d("Service", "cancel requested")
                cancelRun()
                if (job == null) stopSelf()
            }
            ACTION_START -> if (job?.isActive != true) startRun()
            else -> if (job == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun cancelRun() {
        cancelled = true
        api?.cancelCurrent()
    }

    /** Android 15 and later: the time limit for this kind of background work is used up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        DebugLog.d("Service", "time limit of the foreground service reached")
        timedOut = true
        cancelRun()
        scope.launch {
            delay(1500)
            ServiceCompat.stopForeground(this@UploadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startRun() {
        cancelled = false
        timedOut = false
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_PROGRESS, progressNotification(RunState(phase = Phase.RUNNING)), type)
        } catch (e: Exception) {
            // For example when Android refuses a start from the background.
            DebugLog.d("Service", "startForeground refused: ${e.javaClass.simpleName}: ${e.message}")
            Session.run.value = RunState(phase = Phase.FAILED, errorCode = ErrCode.UNKNOWN, errorDetail = e.message.orEmpty())
            stopSelf()
            return
        }

        val bundle = Session.bundle
        val token = tokenSource(this)
        if (bundle == null || token.isNullOrEmpty()) {
            Session.run.value = RunState(phase = Phase.FAILED, errorCode = ErrCode.TOKEN_INVALID)
            finish()
            return
        }
        val plan = Session.form.value.toPlan()
        val key = "${plan.repo.owner.lowercase()}/${plan.repo.name.lowercase()}"
        val state = Session.pipelineState?.takeIf { it.key == key } ?: PipelineState()
        Session.pipelineState = state

        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GithubAutopilot:upload").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }

        val tracker = ProgressTracker()
        val env = object : Env {
            override fun log(line: String) = DebugLog.d("Run", line)
            override fun now(): Long = System.currentTimeMillis()
            override fun sleep(ms: Long) {
                var left = ms
                while (left > 0) {
                    checkCancelled()
                    val slice = minOf(left, 100)
                    Thread.sleep(slice)
                    left -= slice
                }
            }
            override fun checkCancelled() {
                if (cancelled) throw CancelledException()
            }
            override fun status(msg: Msg) = Session.run.update { it.copy(transient = msg) }
        }
        val settings = Settings(this)
        val client = GitHubApi.defaultClient()
        val gitHub = GitHubApi(
            client = client,
            token = token,
            env = env,
            apiBase = apiBase,
            writePauseMs = settings.writePauseMs.toLong(),
            userAgent = "Github-Autopilot-Android/${BuildConfig.VERSION_NAME}",
        )
        api = gitHub
        val listener = object : Pipeline.Listener {
            override fun onStep(id: StepId, status: StepStatus) = Session.run.update { it.copy(steps = it.steps + (id to status)) }
            override fun onMessage(msg: Msg) = Session.run.update { it.copy(message = msg, transient = null) }
        }

        Session.run.value = RunState(phase = Phase.RUNNING, steps = StepId.entries.associateWith { StepStatus.PENDING })
        DebugLog.d("Service", "run started (continue=${state.key.isNotEmpty()}, pause=${settings.writePauseMs} ms)")

        job = scope.launch(Dispatchers.IO) {
            val ticker = launch {
                while (isActive) {
                    val snapshot = tracker.snapshot()
                    Session.run.update {
                        if (it.phase == Phase.RUNNING) it.copy(percent = snapshot.percent, elapsedMs = snapshot.elapsedMs, remainingMs = snapshot.remainingMs) else it
                    }
                    notifyProgress(Session.run.value)
                    delay(1000)
                }
            }
            var final: RunState
            try {
                val result = Pipeline(gitHub, bundle, plan, state, env, tracker, listener).run()
                val snapshot = tracker.snapshot()
                final = Session.run.value.copy(
                    phase = Phase.SUCCESS, percent = 100, elapsedMs = snapshot.elapsedMs, remainingMs = 0,
                    transient = null, result = result,
                )
                DebugLog.d("Service", "run finished in ${snapshot.elapsedMs} ms: ${result.filesUploaded} files, ${result.assetsUploaded} assets")
            } catch (e: CancelledException) {
                final = failure(tracker, if (timedOut) Phase.FAILED else Phase.CANCELLED, if (timedOut) ErrCode.TIME_LIMIT else null, "")
                DebugLog.d("Service", if (timedOut) "run stopped by the time limit" else "run cancelled")
            } catch (e: PipelineException) {
                final = failure(tracker, Phase.FAILED, e.code, e.detail)
                DebugLog.d("Service", "run failed: ${e.code} ${e.detail}")
            } catch (e: Throwable) {
                final = failure(tracker, Phase.FAILED, ErrCode.UNKNOWN, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
                DebugLog.d("Service", "run crashed: ${e.stackTraceToString().take(3000)}")
            }
            ticker.cancelAndJoin()
            Session.run.value = final
            runCatching { client.connectionPool.evictAll() }
            resultNotification(final)
            finish()
        }
    }

    private fun failure(tracker: ProgressTracker, phase: Phase, code: ErrCode?, detail: String): RunState {
        tracker.stop()
        val snapshot = tracker.snapshot()
        return Session.run.value.copy(
            phase = phase, percent = snapshot.percent, elapsedMs = snapshot.elapsedMs, remainingMs = null,
            transient = null, errorCode = code, errorDetail = detail,
        )
    }

    private fun finish() {
        job = null
        api = null
        runCatching { wakeLock?.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        cancelRun()
        scope.cancel()
        runCatching { wakeLock?.release() }
        super.onDestroy()
    }

    // ------------------------------------------------------------ notifications

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(state: RunState): Notification {
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, UploadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val remaining = state.remainingMs?.let { ProgressTracker.formatDuration(it) } ?: "…"
        val line = (state.transient ?: state.message)?.let { Texts.message(texts, it) }.orEmpty()
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_autopilot)
            .setContentTitle(texts.getString(R.string.notif_running, "${state.percent} %", remaining))
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line))
            .setProgress(100, state.percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .addAction(0, texts.getString(R.string.action_cancel), cancel)
            .build()
    }

    private fun notifyProgress(state: RunState) {
        if (state.phase != Phase.RUNNING) return
        runCatching { manager().notify(NOTIFICATION_PROGRESS, progressNotification(state)) }
    }

    private fun resultNotification(state: RunState) {
        if (Session.uiVisible || state.phase == Phase.CANCELLED) return
        val title = texts.getString(if (state.phase == Phase.SUCCESS) R.string.notif_success else R.string.notif_failed)
        val text = if (state.phase == Phase.SUCCESS) {
            state.result?.let { texts.getString(R.string.result_summary, it.filesUploaded.toString(), it.assetsUploaded.toString()) }.orEmpty()
        } else {
            state.errorCode?.let { Texts.error(texts, it, state.errorDetail) }.orEmpty()
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_autopilot)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        runCatching { manager().notify(NOTIFICATION_RESULT, notification) }
    }

    private fun manager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val ACTION_START = "app.githubautopilot.action.START"
        const val ACTION_CANCEL = "app.githubautopilot.action.CANCEL"
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_RESULT = "result"
        private const val NOTIFICATION_PROGRESS = 1
        private const val NOTIFICATION_RESULT = 2

        /** Replaced only by the automated tests, which talk to a simulated server. */
        @VisibleForTesting internal var apiBase: String = "https://api.github.com"
        @VisibleForTesting internal var tokenSource: (Context) -> String? = { TokenStore.load(it) }

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, UploadService::class.java).setAction(ACTION_START))
        }

        fun cancel(context: Context) {
            if (!Session.isRunning) return
            runCatching { context.startService(Intent(context, UploadService::class.java).setAction(ACTION_CANCEL)) }
        }

        /** Called again after a change of language so that the channel names follow. */
        fun createChannels(localized: Context) {
            val manager = localized.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_PROGRESS, localized.getString(R.string.notif_channel_progress), NotificationManager.IMPORTANCE_LOW),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_RESULT, localized.getString(R.string.notif_channel_result), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }
}
