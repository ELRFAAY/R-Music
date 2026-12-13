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
package code.name.monkey.retromusic.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.lifecycle.lifecycleScope
import androidx.navigation.contains
import androidx.navigation.ui.setupWithNavController
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.base.AbsCastActivity
import code.name.monkey.retromusic.extensions.*
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.helper.SearchQueryHelper.getSongs
import code.name.monkey.retromusic.interfaces.IScrollHelper
import code.name.monkey.retromusic.model.CategoryInfo
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.PlaylistSongsLoader
import code.name.monkey.retromusic.service.MusicService
import code.name.monkey.retromusic.util.AppRater
import code.name.monkey.retromusic.util.PreferenceUtil
import code.name.monkey.retromusic.util.logE
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get

class MainActivity : AbsCastActivity() {
    companion object {
        const val TAG = "MainActivity"
        const val EXPAND_PANEL = "expand_panel"
    }

    /** Offers the stack trace of the last crash, once, so it can be sent for fixing. */
    private fun offerLastCrash() {
        val f = java.io.File(filesDir, "last_crash.txt")
        if (!f.exists()) return
        val text = try { f.readText() } catch (e: Exception) { return }
        f.delete()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.last_crash_title)
            .setMessage(text.take(1500))
            .setPositiveButton(R.string.last_crash_share) { _, _ ->
                startActivity(
                    android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, text),
                        null
                    )
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        offerLastCrash()
        setTaskDescriptionColorAuto()
        hideStatusBar()
        updateTabs()
        AppRater.appLaunched(this)

        setupNavigationController()

        WhatsNewFragment.showChangeLog(this)
        checkPendingArtistMerge()
        // Audio files the phone's media index forgot are registered again (see LibraryRescan).
        code.name.monkey.retromusic.util.LibraryRescan.run(this) { n ->
            if (n > 0) runOnUiThread {
                val vm = libraryViewModel
                vm.forceReload(code.name.monkey.retromusic.fragments.ReloadType.Songs)
                vm.forceReload(code.name.monkey.retromusic.fragments.ReloadType.Albums)
                vm.forceReload(code.name.monkey.retromusic.fragments.ReloadType.Artists)
            }
        }
        // A restored backup can change the saved icon without touching the launcher.
        code.name.monkey.retromusic.util.AppIconHelper.sync(this)
    }

    val artistMerger = code.name.monkey.retromusic.fragments.artists.ArtistMerger(this)

    /** After a restore: offer to write the remembered artist merges into the files again. */
    private fun checkPendingArtistMerge() {
        val marker = code.name.monkey.retromusic.fragments.artists.ArtistMerger.pendingMarker(this)
        // Also once per install of this version, without a restore: fixes names changed by earlier merges.
        val repairKey = "artist_names_repair_v1"
        val repairDue = !androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean(repairKey, false)
        if (!marker.exists() && !repairDue) return
        val merger = code.name.monkey.retromusic.fragments.artists.ArtistMerger
        lifecycleScope.launch {
            // Best source: the artist snapshot saved inside the backup (exact state at backup time).
            if (code.name.monkey.retromusic.fragments.artists.ArtistMerger.snapshotFile(this@MainActivity).exists()) {
                val diffs = merger.findSnapshotDiffs(this@MainActivity)
                    ?: return@launch // no songs yet (permission): retry next start
                val finish = {
                    merger.snapshotFile(this@MainActivity).delete()
                    marker.delete()
                }
                if (diffs.isEmpty()) finish()
                else artistMerger.restoreNames(diffs, forgetAliases = false) {
                    finish()
                    android.widget.Toast.makeText(
                        this@MainActivity, R.string.r_fix_artists_done, android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                return@launch
            }
            // Step 1 (automatic): original names back from the restored listening history.
            val originals = merger.findOriginalNames()
            if (repairDue && merger.findPendingGroups() != null) {
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(this@MainActivity).edit().putBoolean(repairKey, true).apply()
            }
            if (originals.isNotEmpty()) {
                artistMerger.restoreNames(originals) { applyPendingMerges(marker) }
            } else {
                applyPendingMerges(marker)
            }
        }
    }

    /** Step 2 (automatic, no questions): the merges remembered in the backup are written again. */
    private fun applyPendingMerges(marker: java.io.File) {
        lifecycleScope.launch {
            val groups = code.name.monkey.retromusic.fragments.artists.ArtistMerger.findPendingGroups()
                ?: return@launch // no songs yet (permission); try again at the next start
            if (groups.isEmpty()) {
                marker.delete()
                return@launch
            }
            artistMerger.mergeGroups(groups) {
                marker.delete()
            }
        }
    }

    private fun setupNavigationController() {
        val navController = findNavController(R.id.fragment_container)
        val navInflater = navController.navInflater
        val navGraph = navInflater.inflate(R.navigation.main_graph)

        val categoryInfo: CategoryInfo = PreferenceUtil.libraryCategory.first { it.visible }
        if (categoryInfo.visible) {
            if (!navGraph.contains(PreferenceUtil.lastTab)) PreferenceUtil.lastTab =
                categoryInfo.category.id
            navGraph.setStartDestination(
                if (PreferenceUtil.rememberLastTab) {
                    PreferenceUtil.lastTab.let {
                        if (it == 0) {
                            categoryInfo.category.id
                        } else {
                            it
                        }
                    }
                } else categoryInfo.category.id
            )
        }
        navController.graph = navGraph
        navigationView.setupWithNavController(navController)
        // Scroll Fragment to top
        navigationView.setOnItemReselectedListener {
            currentFragment(R.id.fragment_container).apply {
                if (this is IScrollHelper) {
                    scrollToTop()
                }
            }
        }
        navController.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.id == navGraph.startDestinationId) {
                currentFragment(R.id.fragment_container)?.enterTransition = null
            }
            when (destination.id) {
                R.id.action_home, R.id.action_song, R.id.action_album, R.id.action_artist, R.id.action_folder, R.id.action_playlist, R.id.action_genre, R.id.action_search -> {
                    // Save the last tab
                    if (PreferenceUtil.rememberLastTab) {
                        saveTab(destination.id)
                    }
                    // Show Bottom Navigation Bar
                    setBottomNavVisibility(visible = true, animate = true)
                }
                R.id.playing_queue_fragment -> {
                    setBottomNavVisibility(visible = false, hideBottomSheet = true)
                }
                else -> setBottomNavVisibility(
                    visible = false,
                    animate = true
                ) // Hide Bottom Navigation Bar
            }
        }
    }

    private fun saveTab(id: Int) {
        if (PreferenceUtil.libraryCategory.firstOrNull { it.category.id == id }?.visible == true) {
            PreferenceUtil.lastTab = id
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        val expand = intent?.extra<Boolean>(EXPAND_PANEL)?.value ?: false
        if (expand && PreferenceUtil.isExpandPanel) {
            fromNotification = true
            slidingPanel.bringToFront()
            expandPanel()
            intent?.removeExtra(EXPAND_PANEL)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        intent ?: return
        handlePlaybackIntent(intent)
    }

    @Suppress("deprecation")
    private fun handlePlaybackIntent(intent: Intent) {
        lifecycleScope.launch(IO) {
            val uri: Uri? = intent.data
            val mimeType: String? = intent.type
            var handled = false
            if (intent.action != null &&
                intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
            ) {
                val songs: List<Song> = getSongs(intent.extras!!)
                if (MusicPlayerRemote.shuffleMode == MusicService.SHUFFLE_MODE_SHUFFLE) {
                    MusicPlayerRemote.openAndShuffleQueue(songs, true)
                } else {
                    MusicPlayerRemote.openQueue(songs, 0, true)
                }
                handled = true
            }
            if (uri != null && uri.toString().isNotEmpty()) {
                MusicPlayerRemote.playFromUri(this@MainActivity, uri)
                handled = true
            } else if (MediaStore.Audio.Playlists.CONTENT_TYPE == mimeType) {
                val id = parseLongFromIntent(intent, "playlistId", "playlist")
                if (id >= 0L) {
                    val position: Int = intent.getIntExtra("position", 0)
                    val songs: List<Song> = PlaylistSongsLoader.getPlaylistSongList(get(), id)
                    MusicPlayerRemote.openQueue(songs, position, true)
                    handled = true
                }
            } else if (MediaStore.Audio.Albums.CONTENT_TYPE == mimeType) {
                val id = parseLongFromIntent(intent, "albumId", "album")
                if (id >= 0L) {
                    val position: Int = intent.getIntExtra("position", 0)
                    val songs = libraryViewModel.albumById(id).songs
                    MusicPlayerRemote.openQueue(
                        songs,
                        position,
                        true
                    )
                    handled = true
                }
            } else if (MediaStore.Audio.Artists.CONTENT_TYPE == mimeType) {
                val id = parseLongFromIntent(intent, "artistId", "artist")
                if (id >= 0L) {
                    val position: Int = intent.getIntExtra("position", 0)
                    val songs: List<Song> = libraryViewModel.artistById(id).songs
                    MusicPlayerRemote.openQueue(
                        songs,
                        position,
                        true
                    )
                    handled = true
                }
            }
            if (handled) {
                setIntent(Intent())
            }
        }
    }

    private fun parseLongFromIntent(
        intent: Intent,
        longKey: String,
        stringKey: String,
    ): Long {
        var id = intent.getLongExtra(longKey, -1)
        if (id < 0) {
            val idString = intent.getStringExtra(stringKey)
            if (idString != null) {
                try {
                    id = idString.toLong()
                } catch (e: NumberFormatException) {
                    logE(e)
                }
            }
        }
        return id
    }
}
