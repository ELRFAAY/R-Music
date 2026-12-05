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

import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.fragments.ReloadType
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.RealRepository
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.getViewModel
import org.koin.java.KoinJavaComponent.get

/**
 * "Merge into artist" for one song or for the songs of one album: pick an existing artist (or type a
 * name) and only the artist tag of THESE songs is rewritten, so they show up under that artist.
 * Uses [ArtistMerger] of the main activity (it needs the write permission result).
 */
object MergeIntoArtist {

    /** Name comparison that ignores case, Arabic diacritics / tatweel, hamza forms and invisible marks. */
    private fun key(name: String): String {
        val sb = StringBuilder()
        for (ch in name.trim()) {
            val c = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                else -> ch
            }
            val code = c.code
            val skip = code in 0x064B..0x065F || code == 0x0670 || code == 0x0640 ||
                code in 0x200B..0x200F || code in 0x202A..0x202E || code == 0xFEFF
            if (!skip) sb.append(c)
        }
        return sb.toString().replace(Regex("\\s+"), " ").lowercase()
    }

    fun show(activity: FragmentActivity, songs: List<Song>) {
        val main = activity as? MainActivity ?: return
        if (songs.isEmpty()) return
        activity.lifecycleScope.launch {
            val own = songs.map { it.artistName.trim() }.toSet()
            val all = withContext(Dispatchers.IO) {
                get<RealRepository>(RealRepository::class.java).fetchArtists()
                    .map { it.name }
                    .distinct()
            }
            val names = all.filter { it !in own }.sortedBy { it.lowercase() }
            // Typed Arabic names rarely match the stored spelling letter by letter (hamza forms,
            // diacritics, invisible marks): use the spelling that is already in the library.
            val canonical = all.associateBy { key(it) }
            val input = AutoCompleteTextView(activity).apply {
                setAdapter(ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, names))
                threshold = 1
                setSingleLine()
                hint = activity.getString(R.string.merge_artist_hint)
            }
            val holder = FrameLayout(activity).apply {
                val pad = (20 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad / 2, pad, 0)
                addView(input)
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.merge_into_artist)
                .setMessage(R.string.merge_into_artist_message)
                .setView(holder)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.merge_artist_action) { _, _ ->
                    val typed = input.text.toString().trim()
                    if (typed.isNotEmpty()) {
                        val target = canonical[key(typed)] ?: typed
                        if (songs.all { key(it.artistName) == key(target) && key(it.albumArtist ?: target) == key(target) }) {
                            Toast.makeText(activity, activity.getString(R.string.add_to_artist_same, target), Toast.LENGTH_LONG).show()
                            return@setPositiveButton
                        }
                        main.artistMerger.addToArtist(songs, target) {
                            activity.lifecycleScope.launch {
                                val fresh = withContext(Dispatchers.IO) {
                                    val repo = get<code.name.monkey.retromusic.repository.SongRepository>(
                                        code.name.monkey.retromusic.repository.SongRepository::class.java
                                    )
                                    songs.associate { it.id to repo.song(it.id) }
                                        .filterValues { it.id > 0 }
                                }
                                code.name.monkey.retromusic.helper.MusicPlayerRemote.musicService
                                    ?.replaceSongsById(fresh)
                                // The library must now hold the new name; if not, say what it holds.
                                fresh.values.firstOrNull { key(it.artistName) != key(target) }?.let {
                                    Toast.makeText(
                                        activity,
                                        "Library still says: \"${it.artistName}\" (wanted \"$target\")",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            val libraryViewModel = activity.getViewModel() as LibraryViewModel
                            libraryViewModel.forceReload(ReloadType.Songs)
                            libraryViewModel.forceReload(ReloadType.Albums)
                            libraryViewModel.forceReload(ReloadType.Artists)
                            Toast.makeText(activity, activity.getString(R.string.add_to_artist_done_to, target), Toast.LENGTH_LONG).show()
                        }
                    }
                }
                .show()
        }
    }
}
