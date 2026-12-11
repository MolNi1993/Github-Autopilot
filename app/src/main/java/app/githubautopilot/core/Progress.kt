package app.githubautopilot.core

/**
 * Progress in "work units". One unit is roughly one transferred byte; every request has an
 * additional fixed price because of latency and the pause GitHub asks for between writes.
 */
class ProgressTracker(private val clock: () -> Long = System::currentTimeMillis) {

    data class Snapshot(val percent: Int, val elapsedMs: Long, val remainingMs: Long?)

    private var total = 1L
    private var done = 0L
    private var startMs = 0L
    private var endMs = 0L
    private var bestFraction = 0.0
    private var smoothedRemaining = -1.0
    private var lastEtaAt = 0L

    @Synchronized
    fun start(totalUnits: Long) {
        total = totalUnits.coerceAtLeast(1)
        done = 0
        startMs = clock()
        endMs = 0
        bestFraction = 0.0
        smoothedRemaining = -1.0
        lastEtaAt = 0
    }

    /** Called when the remaining work is known better than at the start. */
    @Synchronized
    fun replan(remainingUnits: Long) {
        total = (done + remainingUnits.coerceAtLeast(0)).coerceAtLeast(1)
    }

    @Synchronized
    fun add(units: Long) {
        done = (done + units).coerceIn(0, total)
    }

    @Synchronized
    fun mark(): Long = done

    /** Takes back progress that was counted for an attempt that has to be repeated. */
    @Synchronized
    fun resetTo(mark: Long) {
        done = mark.coerceIn(0, total)
    }

    @Synchronized
    fun finish() {
        done = total
        bestFraction = 1.0
        if (endMs == 0L) endMs = clock()
    }

    /** Freezes the clock without claiming that everything is done (failure, cancel). */
    @Synchronized
    fun stop() {
        if (endMs == 0L) endMs = clock()
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val now = if (endMs != 0L) endMs else clock()
        val elapsed = (now - startMs).coerceAtLeast(0)
        // The bar never moves backwards, even if the plan grows.
        bestFraction = maxOf(bestFraction, done.toDouble() / total)
        val fraction = bestFraction
        val percent = if (endMs != 0L && done >= total) 100 else (fraction * 100).toInt().coerceIn(0, 99)

        var remaining: Long? = null
        if (endMs == 0L && fraction >= 0.02 && elapsed >= 3000) {
            val raw = elapsed * (1 - fraction) / fraction
            smoothedRemaining = if (smoothedRemaining < 0) {
                raw
            } else {
                val expected = (smoothedRemaining - (now - lastEtaAt)).coerceAtLeast(0.0)
                expected * 0.7 + raw * 0.3
            }
            lastEtaAt = now
            remaining = smoothedRemaining.toLong().coerceAtLeast(1000)
        } else if (endMs != 0L) {
            remaining = 0
        }
        return Snapshot(percent, elapsed, remaining)
    }

    companion object {
        /** Price of one writing request including the recommended pause. */
        const val REQ_WRITE = 1_500_000L

        /** Price of one reading request. */
        const val REQ_READ = 400_000L

        fun formatDuration(ms: Long): String {
            val totalSeconds = (ms + 500) / 1000
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s)
            else "%02d:%02d".format(java.util.Locale.ROOT, m, s)
        }
    }
}
