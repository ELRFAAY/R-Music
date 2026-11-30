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
    private const val MAX_LINES = 120

    @Synchronized
    fun add(context: Context, message: String) {
        try {
            val file = File(context.applicationContext.filesDir, FILE)
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val lines = (if (file.exists()) file.readLines() else emptyList()) + "$stamp  $message"
            file.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
        } catch (_: Exception) {
            // a log must never be the reason for a crash
        }
    }

    @Synchronized
    fun read(context: Context): String = try {
        val file = File(context.applicationContext.filesDir, FILE)
        if (file.exists()) file.readText() else ""
    } catch (_: Exception) {
        ""
    }
}
