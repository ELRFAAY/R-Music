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

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())

        // 1) uncaught exceptions: note them, then let the normal crash handling go on
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                ServiceLog.add(app, "CRASH on thread '${t.name}': ${e.javaClass.simpleName}: ${e.message} | ${frames(e.stackTrace)}")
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
                    main.post(beat)
                    Thread.sleep(INTERVAL_MS)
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

    fun onMemory(context: Context, what: String) = ServiceLog.add(context, what)

    /** The first frames of a stack, app code first, as one short line. */
    private fun frames(st: Array<StackTraceElement>): String {
        val mine = st.filter { it.className.startsWith("code.name.monkey") }.take(6)
        val top = st.take(4)
        return (top + mine).distinct().joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
    }
}
