package code.name.monkey.retromusic.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Writes anything that goes wrong into [ServiceLog] (Settings > R settings > service log), so a freeze
 * can be diagnosed without a computer:
 *  - the UI thread not answering for more than [STALL_MS] (with the code it was stuck in),
 *  - uncaught exceptions on any thread,
 *  - low-memory warnings,
 *  - screen on / off (to line the events up with "I put it in my pocket").
 */
object AppWatchdog {
    private const val STALL_MS = 4000L
    private const val INTERVAL_MS = 2000L

    @Volatile private var lastBeat = SystemClock.uptimeMillis()
    @Volatile private var stalled = false
    private var started = false

    /** Set by the music service: playing / song / queue, so each status line says what the player is doing. */
    @Volatile var playerStatus: (() -> String)? = null
    private const val STATUS_EVERY_MS = 10 * 60_000L
    private var lastStatus = 0L

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        AudioMonitor.start(app)
        val main = Handler(Looper.getMainLooper())

        // 1) uncaught exceptions: note them, then let the normal crash handling go on
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                ServiceLog.addNow(app, "CRASH on thread '${t.name}': ${e.javaClass.simpleName}: ${e.message} | ${frames(e.stackTrace)}")
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }

        // 2) screen state
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    ServiceLog.add(app, if (i.action == Intent.ACTION_SCREEN_OFF) "screen OFF" else "screen ON")
                }
            }, filter)
        } catch (_: Throwable) {
        }

        // 2b) CPU watch: every minute compare the process CPU time; if the app burns more than 12% of one core
        // for a minute, log WHICH threads did it (so a hot phone can be explained from the in-app log).
        Thread({
            var lastCpu = android.os.Process.getElapsedCpuTime()
            var lastWall = SystemClock.elapsedRealtime()
            var lastLogged = 0L
            var prevThreads = threadCpu()
            while (true) {
                try {
                    Thread.sleep(60_000L)
                    val cpu = android.os.Process.getElapsedCpuTime()
                    val wall = SystemClock.elapsedRealtime()
                    val pct = (cpu - lastCpu) * 100 / (wall - lastWall).coerceAtLeast(1)
                    val cur = threadCpu()
                    if (pct >= 12 && wall - lastLogged >= 5 * 60_000L) {
                        lastLogged = wall
                        val top = cur.map { (k, v) -> k to (v - (prevThreads[k] ?: 0L)) }
                            .sortedByDescending { it.second }.take(3)
                            .joinToString(", ") { "${it.first.substringAfter('|')} ${it.second * 10 / 600}%" }
                        ServiceLog.add(app, "HIGH CPU: app used $pct% of a core in the last minute | busiest threads: $top | ${(app.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)?.isInteractive.let { if (it == true) "screen on" else "screen off" }}")
                    }
                    lastCpu = cpu; lastWall = wall; prevThreads = cur
                } catch (_: InterruptedException) {
                    return@Thread
                } catch (_: Throwable) {
                }
            }
        }, "r-cpuwatch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()

        // 3) UI thread watchdog
        val mainThread = Looper.getMainLooper().thread
        val beat = Runnable {
            val now = SystemClock.uptimeMillis()
            if (stalled) {
                ServiceLog.add(app, "UI recovered after ${(now - lastBeat) / 1000} s")
                stalled = false
            }
            lastBeat = now
        }
        Thread({
            while (true) {
                try {
                    // Screen off (phone in the pocket): nothing to watch, so no 2 s wake-ups all night.
                    val screenOn = (app.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)
                        ?.isInteractive != false
                    if (screenOn) main.post(beat) else lastBeat = SystemClock.uptimeMillis()
                    Thread.sleep(if (screenOn) INTERVAL_MS else 15_000L)
                    val nowUp = SystemClock.uptimeMillis()
                    if (nowUp - lastStatus >= STATUS_EVERY_MS) {
                        lastStatus = nowUp
                        logStatus(app, if (stalled) "UI FROZEN" else "ok")
                    }
                    val gap = SystemClock.uptimeMillis() - lastBeat
                    if (gap > STALL_MS && !stalled) {
                        stalled = true
                        ServiceLog.add(app, "UI FROZE (no answer for ${gap / 1000} s) stuck in: ${frames(mainThread.stackTrace)}")
                    }
                } catch (_: InterruptedException) {
                    return@Thread
                } catch (_: Throwable) {
                }
            }
        }, "r-watchdog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** CPU ticks (utime+stime, 1 tick = 10 ms) per thread of this process, keyed "tid|name". */
    private fun threadCpu(): Map<String, Long> {
        val out = HashMap<String, Long>()
        try {
            java.io.File("/proc/self/task").listFiles()?.forEach { d ->
                try {
                    val st = java.io.File(d, "stat").readText()
                    val name = st.substringAfter('(').substringBeforeLast(')')
                    val f = st.substringAfterLast(')').trim().split(' ')
                    out["${d.name}|$name"] = (f[11].toLongOrNull() ?: 0L) + (f[12].toLongOrNull() ?: 0L)
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    /** One line with the state of everything (also written when all is fine, so a gap in the log means the app was dead). */
    fun logStatus(context: Context, ui: String) {
        try {
            val rt = Runtime.getRuntime()
            val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1048576
            val maxMb = rt.maxMemory() / 1048576
            val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / 1048576
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val bi = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val bat = bi?.let { it.getIntExtra("level", -1) * 100 / it.getIntExtra("scale", 100).coerceAtLeast(1) } ?: -1
            val player = try { playerStatus?.invoke() } catch (_: Throwable) { null } ?: "service not running"
            ServiceLog.add(
                context,
                "STATUS $ui | $player | heap ${usedMb}/${maxMb} MB, native ${nativeMb} MB, free RAM ${mi.availMem / 1048576} MB" +
                    "${if (mi.lowMemory) " (LOW)" else ""} | screen ${if (pm?.isInteractive == true) "on" else "off"} | battery $bat% | threads ${Thread.activeCount()}"
            )
        } catch (_: Throwable) {
        }
    }

    fun onMemory(context: Context, what: String) = ServiceLog.add(context, what)

    /** The first frames of a stack, app code first, as one short line. */
    private fun frames(st: Array<StackTraceElement>): String {
        val mine = st.filter { it.className.startsWith("code.name.monkey") }.take(6)
        val top = st.take(4)
        return (top + mine).distinct().joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
    }
}
