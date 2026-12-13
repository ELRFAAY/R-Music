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
    private const val MAX_FILES = 20000

    /** Returns how many unindexed files were handed to the scanner. [done] runs after scanning. */
    fun run(context: Context, done: (Int) -> Unit = {}) {
        Thread {
            val count = runCatching { scanMissing(context.applicationContext, done) }.getOrDefault(0)
            if (count == 0) done(0)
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

    private fun scanMissing(ctx: Context, done: (Int) -> Unit): Int {
        val known = HashSet<String>()
        val uri = if (android.os.Build.VERSION.SDK_INT >= 29)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { known.add(it) }
        } ?: return 0

        val missing = ArrayList<String>()
        fun walk(dir: File, depth: Int) {
            if (depth > 8 || missing.size >= MAX_FILES) return
            val list = dir.listFiles() ?: return
            if (list.any { it.name == ".nomedia" }) return
            for (f in list) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    if (depth == 0 && f.name.equals("Android", ignoreCase = true)) continue
                    walk(f, depth + 1)
                } else if (f.length() > 0 && f.extension.lowercase() in exts && f.absolutePath !in known) {
                    missing.add(f.absolutePath)
                }
            }
        }
        walk(Environment.getExternalStorageDirectory(), 0)
        if (missing.isEmpty()) return 0
        var left = missing.size
        MediaScannerConnection.scanFile(ctx, missing.toTypedArray(), null) { _, _ ->
            synchronized(this) { left-- ; if (left == 0) done(missing.size) }
        }
        return missing.size
    }
}
