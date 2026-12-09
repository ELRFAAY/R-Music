/*
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 */
package code.name.monkey.retromusic.fragments.artists

import android.app.Activity
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import code.name.monkey.appthemehelper.util.VersionUtils
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.tageditor.TagWriter
import code.name.monkey.retromusic.db.RetroDatabase
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.model.AudioTagInfo
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.ArtistGroups
import code.name.monkey.retromusic.repository.Repository
import code.name.monkey.retromusic.util.MusicUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.jaudiotagger.tag.FieldKey
import org.koin.core.context.GlobalContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Writes a new artist name into the tags of a list of songs, so that two artists that are really
 * the same one (different spelling, "feat." variants) end up as a single artist in the library.
 * Every successful merge is also remembered BY NAME (old name -> new name, table artist_aliases),
 * which goes into the backup; after a restore, [findPendingGroups] finds the songs whose files are
 * not merged yet so the same merge can be written into them again.
 * Create it as a property of the fragment or activity: it registers an activity result launcher.
 */
class ArtistMerger private constructor(
    caller: ActivityResultCaller,
    private val contextProvider: () -> Context?,
    private val scopeProvider: () -> CoroutineScope
) {
    constructor(fragment: Fragment) : this(
        fragment, { fragment.context?.applicationContext }, { fragment.lifecycleScope }
    )

    constructor(activity: ComponentActivity) : this(
        activity, { activity.applicationContext }, { activity.lifecycleScope }
    )

    private class Item(val cache: File, val uri: Uri, val path: String)

    private var items: List<Item> = emptyList()
    private var recorded: Map<String, List<String>> = emptyMap()
    private var onDone: (() -> Unit)? = null
    private var remember = true

    private val launcher = caller.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            copyBack()
        } else {
            cleanUp()
            contextProvider()?.showToast(R.string.merge_artist_failed)
        }
    }

    fun merge(songs: List<Song>, newName: String, done: () -> Unit) =
        runMerge(mapOf(newName.trim() to songs), true, done)

    /**
     * "Add to artist": ONLY these songs get the new artist. Unlike [merge] this is not remembered
     * by name (a remembered old -> new name would drag all the other songs of the old artist along
     * after a restore).
     */
    fun addToArtist(songs: List<Song>, newName: String, done: () -> Unit) =
        runMerge(mapOf(newName.trim() to songs), false, done)

    /** [groups]: new artist name -> the songs that get it. One permission request for all. */
    fun mergeGroups(groups: Map<String, List<Song>>, done: () -> Unit) = runMerge(groups, true, done)

    /** Writes the ORIGINAL names back (see [findOriginalNames]); not remembered, and forgets the alias rows. */
    fun restoreNames(
        groups: Map<String, List<Song>>, forgetAliases: Boolean = true, done: () -> Unit
    ) = runMerge(groups, false) {
        scopeProvider().launch(Dispatchers.IO) {
            if (forgetAliases) runCatching {
                val g = ArtistGroups(GlobalContext.get().get<RetroDatabase>().artistAliasDao())
                groups.keys.forEach { g.unmerge(it) }
            }
            withContext(Dispatchers.Main) { done() }
        }
    }

    private fun runMerge(groups: Map<String, List<Song>>, remember: Boolean, done: () -> Unit) {
        val context = contextProvider() ?: return
        val clean = groups.filter { it.key.isNotBlank() && it.value.isNotEmpty() }
        if (clean.isEmpty()) return
        this.remember = remember
        onDone = done
        recorded = clean.mapValues { (name, songs) ->
            // Only the song artists are remembered, never the album artist: it is often a shared label
            // ("Various Artists") and after a restore it would drag unrelated songs into the merge.
            songs.map { it.artistName.trim() }
                .filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) && !isGeneric(it) }
                .distinct()
        }
        scopeProvider().launch {
            if (VersionUtils.hasR()) {
                val all = ArrayList<Item>()
                for ((name, songs) in clean) {
                    val tags = mapOf(FieldKey.ARTIST to name, FieldKey.ALBUM_ARTIST to name)
                    val files = TagWriter.writeTagsToFilesR(
                        context, AudioTagInfo(songs.map { it.data }, tags, null)
                    )
                    if (files.size != songs.size) {
                        files.forEach { it.delete() }
                        all.forEach { it.cache.delete() }
                        context.showToast(R.string.merge_artist_failed)
                        return@launch
                    }
                    songs.forEachIndexed { i, song ->
                        all += Item(files[i], MusicUtil.getSongFileUri(song.id), song.data)
                    }
                }
                items = all
                val request = MediaStore.createWriteRequest(
                    context.contentResolver, all.map { it.uri }.distinct()
                )
                launcher.launch(IntentSenderRequest.Builder(request).build())
            } else {
                for ((name, songs) in clean) {
                    val tags = mapOf(FieldKey.ARTIST to name, FieldKey.ALBUM_ARTIST to name)
                    TagWriter.writeTagsToFiles(context, AudioTagInfo(songs.map { it.data }, tags, null))
                }
                if (remember) recordGroups()
                finish()
            }
        }
    }

    private fun copyBack() {
        val context = contextProvider() ?: return
        scopeProvider().launch {
            withContext(Dispatchers.IO) {
                for (item in items) {
                    context.contentResolver.openOutputStream(item.uri)?.use { output ->
                        item.cache.inputStream().use { it.copyTo(output) }
                    }
                }
            }
            // Wait until the media scanner has put the new tags into MediaStore: the library is
            // reloaded right after this, and an early reload still showed the old artist.
            scanAndWait(context, items.map { it.path })
            cleanUp()
            if (remember) recordGroups()
            finish()
        }
    }

    private suspend fun scanAndWait(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Unit> { cont ->
                var left = paths.size
                MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
                    synchronized(this) {
                        left--
                        if (left == 0 && cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
    }

    /** Remembers old name -> new name, so the merge can be repeated after a restore. */
    private suspend fun recordGroups() = withContext(Dispatchers.IO) {
        runCatching {
            val groups = ArtistGroups(GlobalContext.get().get<RetroDatabase>().artistAliasDao())
            recorded.forEach { (main, olds) -> if (olds.isNotEmpty()) groups.merge(main, olds) }
        }
    }

    private fun cleanUp() {
        items.forEach { it.cache.delete() }
        items = emptyList()
    }

    private fun finish() {
        if (remember) contextProvider()?.showToast(R.string.merge_artist_done)
        onDone?.invoke()
        onDone = null
    }

    companion object {
        /** Exists after a restore brought merge rows that were not applied to the files yet. */
        fun pendingMarker(context: Context) = File(context.filesDir, "pending_artist_merge")

        /**
         * Songs whose artist (or album artist) tag is a remembered old name: main name -> songs.
         * Null when the library has no songs yet (no permission), so the check must be retried.
         */
        suspend fun findPendingGroups(): Map<String, List<Song>>? = withContext(Dispatchers.IO) {
            val koin = GlobalContext.get()
            val songs = koin.get<Repository>().allSongs()
            if (songs.isEmpty()) return@withContext null
            val rows = ArtistGroups(koin.get<RetroDatabase>().artistAliasDao()).allRows()
            // Generic names ("Various Artists", "Unknown") are never merged: they hold unrelated songs.
            val mainOf = rows.filter { !isGeneric(it.aliasName) }
                .associate { ArtistGroups.key(it.aliasName) to it.mainName }
            val groups = HashMap<String, MutableList<Song>>()
            for (song in songs) {
                // Only the song's own artist counts (not the album artist), and a song that already
                // has the main name is left alone.
                val main = mainOf[ArtistGroups.key(song.artistName)] ?: continue
                if (ArtistGroups.key(main) == ArtistGroups.key(song.artistName)) continue
                groups.getOrPut(main) { mutableListOf() }.add(song)
            }
            groups
        }

        /**
         * Songs whose current artist differs from the artist recorded the FIRST time they were played
         * (listening history): original name -> songs. Only songs that were ever played can be found.
         */
        suspend fun findOriginalNames(): Map<String, List<Song>> = withContext(Dispatchers.IO) {
            val koin = GlobalContext.get()
            val songs = koin.get<Repository>().allSongs()
            val rows = koin.get<RetroDatabase>().listeningEventDao().firstArtists()
            val byId = rows.associateBy { it.songId }
            val byTitle = rows.associateBy { ArtistGroups.key(it.title) + "|" + ArtistGroups.key(it.album) }
            val groups = LinkedHashMap<String, MutableList<Song>>()
            for (song in songs) {
                val row = byId[song.id]
                    ?: byTitle[ArtistGroups.key(song.title) + "|" + ArtistGroups.key(song.albumName)]
                    ?: continue
                val orig = row.artist.trim()
                if (isGeneric(orig)) continue
                if (ArtistGroups.key(orig) == ArtistGroups.key(song.artistName)) continue
                groups.getOrPut(orig) { mutableListOf() }.add(song)
            }
            groups
        }

        fun snapshotFile(context: Context) = File(context.filesDir, "artist_tags_snapshot.json")

        /**
         * Backup snapshot (artist per song at backup time) vs the library now: artist name -> songs
         * that must get it. Null = no snapshot; empty map with a snapshot = nothing differs; the
         * library being empty is reported as null-safe by [libraryEmpty].
         */
        suspend fun findSnapshotDiffs(context: Context): Map<String, List<Song>>? = withContext(Dispatchers.IO) {
            val f = snapshotFile(context)
            if (!f.exists()) return@withContext null
            val songs = GlobalContext.get().get<Repository>().allSongs()
            if (songs.isEmpty()) return@withContext null
            val arr = org.json.JSONObject(f.readText()).optJSONArray("songs")
                ?: return@withContext emptyMap()
            fun k(t: String, al: String, d: Long) =
                ArtistGroups.key(t) + "|" + ArtistGroups.key(al) + "|" + d / 1000
            val want = HashMap<String, String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                want[k(o.optString("t"), o.optString("al"), o.optLong("d"))] = o.optString("a")
            }
            val groups = LinkedHashMap<String, MutableList<Song>>()
            for (song in songs) {
                val a = want[k(song.title, song.albumName, song.duration)]?.trim() ?: continue
                if (a.isEmpty() || ArtistGroups.key(a) == ArtistGroups.key(song.artistName)) continue
                groups.getOrPut(a) { mutableListOf() }.add(song)
            }
            groups
        }

        private val genericNames = setOf(
            "various artists", "various", "va", "unknown", "unknown artist", "<unknown>", "[unknown]",
            "artist", "none", "n/a", "مختلفون", "فنانون مختلفون", "غير معروف", "مجهول"
        )

        /** Shared labels that stand for many unrelated artists. */
        fun isGeneric(name: String): Boolean {
            val k = ArtistGroups.key(name)
            return k.isEmpty() || k in genericNames
        }
    }
}
