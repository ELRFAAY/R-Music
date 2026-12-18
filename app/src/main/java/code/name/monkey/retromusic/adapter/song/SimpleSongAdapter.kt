/*
 * Copyright (c) 2020 Hemanth Savarla.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic.adapter.song

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.util.MusicUtil

class SimpleSongAdapter(
    context: FragmentActivity,
    songs: ArrayList<Song>,
    layoutRes: Int,
    /** On an artist page every row has the same artist, so the album is more useful there. */
    private val showAlbumAsSubtitle: Boolean = false
) : SongAdapter(context, songs, layoutRes) {

    // Artist page: many covers at once, a 256 px decode keeps scrolling and palette cheap.
    override val coverSizePx: Int get() = if (showAlbumAsSubtitle) 256 else 0

    override fun swapDataSet(dataSet: List<Song>) {
        this.dataSet = dataSet.toMutableList()
        notifyDataSetChanged()
    }

    /** Adds songs at the end without rebinding the rows that are already there. */
    fun appendDataSet(extra: List<Song>) {
        if (extra.isEmpty()) return
        val start = dataSet.size
        dataSet.addAll(extra)
        notifyItemRangeInserted(start, extra.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(LayoutInflater.from(activity).inflate(itemLayoutRes, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        super.onBindViewHolder(holder, position)
        val fixedTrackNumber = MusicUtil.getFixedTrackNumber(dataSet[position].trackNumber)

        holder.imageText?.text = if (fixedTrackNumber > 0) fixedTrackNumber.toString() else "-"
        holder.time?.text = MusicUtil.getReadableDurationString(dataSet[position].duration)
        if (showAlbumAsSubtitle) {
            holder.text?.text = dataSet[position].albumName
        }
    }

    override fun getItemCount(): Int {
        return dataSet.size
    }
}
