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

    fun show(activity: FragmentActivity, songs: List<Song>) {
        val main = activity as? MainActivity ?: return
        if (songs.isEmpty()) return
        activity.lifecycleScope.launch {
            val own = songs.map { it.artistName.trim() }.toSet()
            val names = withContext(Dispatchers.IO) {
                get<RealRepository>(RealRepository::class.java).fetchArtists()
                    .map { it.name }
                    .filter { it !in own }
                    .distinct()
                    .sortedBy { it.lowercase() }
            }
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
                    val target = input.text.toString().trim()
                    if (target.isNotEmpty()) {
                        main.artistMerger.merge(songs, target) {
                            val libraryViewModel = activity.getViewModel() as LibraryViewModel
                            libraryViewModel.forceReload(ReloadType.Songs)
                            libraryViewModel.forceReload(ReloadType.Albums)
                            libraryViewModel.forceReload(ReloadType.Artists)
                        }
                    }
                }
                .show()
        }
    }
}
