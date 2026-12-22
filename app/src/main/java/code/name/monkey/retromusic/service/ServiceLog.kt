package code.name.monkey.retromusic.service

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tiny on-device log of what the music service did to its notification (why it vanished, who
 * stopped playback). Kept to the last [MAX_LINES] lines; shown in Settings > R settings.
 */
object ServiceLog {
    private const val FILE = "service_log.txt"
    private const val MAX_LINES = 300
    private const val TRIM_AT_BYTES = 48_000L

    // Battery/CPU: every line used to READ the whole file and REWRITE it, on the caller's thread
    // (often the UI thread, e.g. in onAudioFocusChange). Now lines are appended by one low-priority
    // background thread and the file is trimmed only when it grows past TRIM_AT_BYTES.
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "r-servicelog").apply { isDaemon = true }
    }
    private var sinceTrim = 0

    fun add(context: Context, message: String) {
        val app = context.applicationContext
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = "$stamp  $message\n"
        try {
            io.execute { write(app, line) }
        } catch (_: Exception) {
            // a log must never be the reason for a crash
        }
    }

    /** Synchronous write, only for a crash (the process may die before the background thread runs). */
    fun addNow(context: Context, message: String) {
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        write(context.applicationContext, "$stamp  $message\n")
    }

    @Synchronized
    private fun write(app: Context, line: String) {
        try {
            val file = File(app.filesDir, FILE)
            file.appendText(line)
            if (++sinceTrim >= 40) {
                sinceTrim = 0
                if (file.length() > TRIM_AT_BYTES) {
                    file.writeText(file.readLines().takeLast(MAX_LINES).joinToString("\n") + "\n")
                }
            }
        } catch (_: Exception) {
        }
    }

    fun read(context: Context): String = try {
        // let queued lines reach the file first
        runCatching { io.submit {}.get(2, java.util.concurrent.TimeUnit.SECONDS) }
        val file = File(context.applicationContext.filesDir, FILE)
        if (file.exists()) file.readLines().takeLast(MAX_LINES).joinToString("\n") + "\n" else ""
    } catch (_: Exception) {
        ""
    }
}
