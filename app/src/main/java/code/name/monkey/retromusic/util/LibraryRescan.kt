package code.name.monkey.retromusic.util

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Some phones lose most of their audio index (MediaStore) even though the files are fine: other
 * players read the folders directly, R Music reads the index. This walks the storage for audio
 * files the index does not know and asks the system to scan them. Runs in the background.
 */
object LibraryRescan {
    private val exts = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma", "mka", "amr")
    private const val PREFS = "library_rescan"
    private const val TRIED_FILE = "rescan_tried.txt"
    private const val MAX_PER_RUN = 2000        // files handed to the system scanner in one run
    private const val BATCH = 40                // files per request, so the system is never flooded
    private const val BATCH_PAUSE_MS = 3000L
    private const val BATCH_WAIT_MS = 30_000L
    private const val WEEK_MS = 7L * 24 * 3600 * 1000
    private const val RETRY_MS = 6L * 3600 * 1000   // when the last run still found files to index
    private const val MAX_TRIED = 100_000

    /** True while a rescan is running; the media store observer does not reload the library meanwhile. */
    @Volatile
    var scanning = false
        private set

    /**
     * Returns nothing; [done] gets the number of unindexed files handed to the scanner (0 if none or
     * if nothing ran). It used to run on EVERY start of the main screen: it walked the whole storage
     * and sent up to 20 000 files to the system scanner at once, which made the phone crawl (UI
     * freezes of 100 s in the log, "excessive cpu usage" kill). Now:
     *  - at most once a week, or every 6 hours while the last run still found files to index,
     *  - 2 000 files per run, in batches of 40 with a pause, one batch at a time,
     *  - low thread priority, and it stops (and is retried later) when the screen goes off or
     *    battery saver is on,
     *  - files already handed to the scanner once are remembered, so files the system refuses to
     *    index are not sent again forever.
     */
    fun run(context: Context, force: Boolean = false, done: (Int) -> Unit = {}) {
        val ctx = context.applicationContext
        if (scanning) { done(0); return }
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val wait = if (prefs.getInt("last_found", 0) > 0) RETRY_MS else WEEK_MS
        if (!force && now - prefs.getLong("last_run", 0L) < wait) { done(0); return }
        scanning = true
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            var handed = 0
            var finished = false
            try {
                handed = scanMissing(ctx)
                finished = handed >= 0
            } catch (e: Throwable) {
                code.name.monkey.retromusic.service.ServiceLog.add(ctx, "library rescan failed: " + e.javaClass.simpleName)
            } finally {
                scanning = false
            }
            if (finished) {
                prefs.edit().putLong("last_run", System.currentTimeMillis())
                    .putInt("last_found", handed.coerceAtLeast(0)).apply()
            }
            done(handed.coerceAtLeast(0))
        }.start()
    }

    /** For the diagnostics screen: audio files found on storage vs known to the index. */
    fun report(ctx: Context): String {
        val sb = StringBuilder()
        val root = Environment.getExternalStorageDirectory()
        sb.appendLine("Storage root: ${root.absolutePath}, listable=${root.listFiles()?.size ?: "NO (cannot list)"}")
        var total = 0
        val known = HashSet<String>()
        val uri = if (android.os.Build.VERSION.SDK_INT >= 29)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { known.add(it) }
        }
        var missing = 0
        val samples = ArrayList<String>()
        fun walk(dir: File, depth: Int) {
            if (depth > 8) return
            val list = dir.listFiles() ?: return
            if (list.any { it.name == ".nomedia" }) return
            for (f in list) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    if (depth == 0 && f.name.equals("Android", true)) continue
                    walk(f, depth + 1)
                } else if (f.extension.lowercase() in exts) {
                    total++
                    if (f.absolutePath !in known) { missing++; if (samples.size < 3) samples.add(f.absolutePath) }
                }
            }
        }
        walk(root, 0)
        sb.appendLine("Audio files found on storage: $total, not in the index: $missing")
        samples.forEach { sb.appendLine("  e.g. $it") }
        return sb.toString()
    }

    /** Returns the number of files handed to the scanner, or -1 when it stopped early (retry later). */
    private fun scanMissing(ctx: Context): Int {
        val known = HashSet<String>()
        val uri = if (android.os.Build.VERSION.SDK_INT >= 29)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { known.add(it) }
        } ?: return 0

        val triedFile = File(ctx.filesDir, TRIED_FILE)
        val tried = HashSet<String>()
        if (triedFile.exists()) runCatching { triedFile.forEachLine { tried.add(it) } }

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        // Quiet phone only: screen on and no battery saver. The walk itself is slowed down on purpose:
        // the system kills a background app that uses more than about a quarter of a core for 5 minutes
        // ("excessive cpu usage", seen twice in the owner's log, 5 to 10 minutes after a start).
        fun calm() = pm == null || (pm.isInteractive && !pm.isPowerSaveMode)

        val missing = ArrayList<String>()
        var visited = 0
        fun walk(dir: File, depth: Int) {
            if (depth > 8 || missing.size >= MAX_PER_RUN) return
            if (!calm()) throw StoppedEarly()
            val list = dir.listFiles() ?: return
            if (list.any { it.name == ".nomedia" }) return
            for (f in list) {
                if (missing.size >= MAX_PER_RUN) return
                if (++visited % 100 == 0) Thread.sleep(25)
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    if (depth == 0 && f.name.equals("Android", ignoreCase = true)) continue
                    walk(f, depth + 1)
                } else if (f.extension.lowercase() in exts && f.absolutePath !in known &&
                    f.absolutePath !in tried && f.length() > 0
                ) {
                    missing.add(f.absolutePath)
                }
            }
        }
        try {
            walk(Environment.getExternalStorageDirectory(), 0)
        } catch (e: StoppedEarly) {
            code.name.monkey.retromusic.service.ServiceLog.add(ctx, "library rescan paused while looking for files (screen off or battery saver)")
            return -1
        }
        if (missing.isEmpty()) return 0

        var sent = 0
        for (batch in missing.chunked(BATCH)) {
            // Quiet phone only: screen on and no battery saver. Otherwise stop and try again later.
            if (!calm()) {
                remember(triedFile, tried)
                code.name.monkey.retromusic.service.ServiceLog.add(ctx, "library rescan paused after $sent files (screen off or battery saver)")
                return -1
            }
            val latch = java.util.concurrent.CountDownLatch(batch.size)
            MediaScannerConnection.scanFile(ctx, batch.toTypedArray(), null) { _, _ -> latch.countDown() }
            latch.await(BATCH_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            tried.addAll(batch)
            sent += batch.size
            Thread.sleep(BATCH_PAUSE_MS)
        }
        remember(triedFile, tried)
        code.name.monkey.retromusic.service.ServiceLog.add(ctx, "library rescan: $sent unindexed files handed to the scanner")
        return sent
    }

    private class StoppedEarly : RuntimeException()

    private fun remember(file: File, tried: Set<String>) {
        runCatching {
            // keep the newest entries only, the file must not grow forever
            val lines = if (tried.size > MAX_TRIED) tried.toList().takeLast(MAX_TRIED) else tried
            file.writeText(lines.joinToString("\n"))
        }
    }
}
