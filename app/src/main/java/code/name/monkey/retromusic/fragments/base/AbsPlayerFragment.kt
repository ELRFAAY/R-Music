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
package code.name.monkey.retromusic.fragments.base

import code.name.monkey.retromusic.util.freshArtistId
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.drawable.AnimatedVectorDrawable
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.constraintlayout.widget.ConstraintLayout
import code.name.monkey.retromusic.activities.base.AbsSlidingMusicPanelActivity
import code.name.monkey.retromusic.util.SeasonTheme
import code.name.monkey.retromusic.views.SeasonBackgroundView
import android.widget.RelativeLayout
import androidx.annotation.LayoutRes
import androidx.appcompat.widget.Toolbar
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.navigation.findNavController
import androidx.navigation.navOptions
import androidx.viewpager.widget.ViewPager
import code.name.monkey.appthemehelper.util.VersionUtils
import code.name.monkey.retromusic.EXTRA_ALBUM_ID
import code.name.monkey.retromusic.EXTRA_ARTIST_ID
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.activities.tageditor.AbsTagEditorActivity
import code.name.monkey.retromusic.activities.tageditor.SongTagEditorActivity
import code.name.monkey.retromusic.db.PlaylistEntity
import code.name.monkey.retromusic.db.toSongEntity
import code.name.monkey.retromusic.dialogs.AddToPlaylistDialog
import code.name.monkey.retromusic.dialogs.CreatePlaylistDialog
import code.name.monkey.retromusic.dialogs.DeleteSongsDialog
import code.name.monkey.retromusic.dialogs.PlaybackSpeedDialog
import code.name.monkey.retromusic.dialogs.SleepTimerDialog
import code.name.monkey.retromusic.dialogs.SongDetailDialog
import code.name.monkey.retromusic.dialogs.SongShareDialog
import code.name.monkey.retromusic.extensions.currentFragment
import code.name.monkey.retromusic.extensions.getTintedDrawable
import code.name.monkey.retromusic.extensions.hide
import code.name.monkey.retromusic.extensions.keepScreenOn
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.extensions.whichFragment
import code.name.monkey.retromusic.fragments.lyrics.LyricsSheetFragment
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.fragments.NowPlayingScreen
import code.name.monkey.retromusic.fragments.ReloadType
import code.name.monkey.retromusic.fragments.player.PlayerAlbumCoverFragment
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.interfaces.IPaletteColorHolder
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.RealRepository
import code.name.monkey.retromusic.service.MusicService
import code.name.monkey.retromusic.util.NavigationUtil
import code.name.monkey.retromusic.util.PreferenceUtil
import code.name.monkey.retromusic.util.RingtoneManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.get
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import kotlin.math.abs

abstract class AbsPlayerFragment(@LayoutRes layout: Int) : AbsMusicServiceFragment(layout),
    Toolbar.OnMenuItemClickListener, IPaletteColorHolder, PlayerAlbumCoverFragment.Callbacks {

    val libraryViewModel: LibraryViewModel by activityViewModel()

    val mainActivity: MainActivity
        get() = activity as MainActivity

    private var playerAlbumCoverFragment: PlayerAlbumCoverFragment? = null

    /** Marks on the song's timeline: add one at the current position, tap one to jump there, long-press to delete. */
    private fun showBookmarks(song: code.name.monkey.retromusic.model.Song) {
        val ctx = requireContext()
        val marks = code.name.monkey.retromusic.util.BookmarkStore.list(ctx, song.id)
        val labels = marks.map {
            val t = code.name.monkey.retromusic.util.BookmarkStore.format(it.positionMs)
            if (it.name.isBlank()) t else "$t  -  ${it.name}"
        }.toTypedArray()
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle(getString(R.string.bookmarks_title))
            .setPositiveButton(R.string.bookmarks_add_here) { _, _ ->
                val pos = MusicPlayerRemote.songProgressMillis
                val input = android.widget.EditText(ctx).apply {
                    hint = getString(R.string.bookmarks_name_hint)
                    setSingleLine()
                }
                com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                    .setTitle(getString(R.string.bookmarks_add_here) + "  " +
                        code.name.monkey.retromusic.util.BookmarkStore.format(pos))
                    .setView(input)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        code.name.monkey.retromusic.util.BookmarkStore.add(
                            ctx, song.id, pos, input.text.toString().trim()
                        )
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (marks.isEmpty()) {
            dialog.setMessage(getString(R.string.bookmarks_empty))
            dialog.show()
            return
        }
        lateinit var shown: androidx.appcompat.app.AlertDialog
        dialog.setItems(labels) { _, which -> MusicPlayerRemote.seekTo(marks[which].positionMs) }
        shown = dialog.show()
        shown.listView.setOnItemLongClickListener { _, _, which, _ ->
            code.name.monkey.retromusic.util.BookmarkStore.remove(ctx, song.id, marks[which])
            shown.dismiss()
            android.widget.Toast.makeText(ctx, R.string.bookmarks_deleted, android.widget.Toast.LENGTH_SHORT).show()
            true
        }
    }

    override fun onMenuItemClick(
        item: MenuItem,
    ): Boolean {
        val song = MusicPlayerRemote.currentSong
        when (item.itemId) {
            R.id.action_bookmarks -> {
                showBookmarks(song)
                return true
            }

            R.id.action_playback_speed -> {
                PlaybackSpeedDialog.newInstance().show(childFragmentManager, "PLAYBACK_SETTINGS")
                return true
            }

            R.id.action_toggle_lyrics -> {
                if (PreferenceUtil.lyricsPanel) {
                    // Panel mode: the button opens the lyrics panel and never touches the cover.
                    LyricsSheetFragment().show(childFragmentManager, LyricsSheetFragment.TAG)
                    return true
                }
                PreferenceUtil.showLyrics = !PreferenceUtil.showLyrics
                showLyricsIcon(item)
                if (PreferenceUtil.lyricsScreenOn && PreferenceUtil.showLyrics) {
                    mainActivity.keepScreenOn(true)
                } else if (!PreferenceUtil.isScreenOnEnabled && !PreferenceUtil.showLyrics) {
                    mainActivity.keepScreenOn(false)
                }
                return true
            }

            R.id.action_go_to_lyrics -> {
                goToLyrics(requireActivity())
                return true
            }

            R.id.action_toggle_favorite -> {
                toggleFavorite(song)
                return true
            }

            R.id.action_share -> {
                SongShareDialog.create(song).show(childFragmentManager, "SHARE_SONG")
                return true
            }

            R.id.action_go_to_drive_mode -> {
                NavigationUtil.gotoDriveMode(requireActivity())
                return true
            }

            R.id.action_delete_from_device -> {
                DeleteSongsDialog.create(song).show(childFragmentManager, "DELETE_SONGS")
                return true
            }

            R.id.action_add_to_playlist -> {
                lifecycleScope.launch(IO) {
                    val playlists = get<RealRepository>().fetchPlaylists()
                    withContext(Main) {
                        AddToPlaylistDialog.create(playlists, song)
                            .show(childFragmentManager, "ADD_PLAYLIST")
                    }
                }
                return true
            }

            R.id.action_clear_playing_queue -> {
                MusicPlayerRemote.clearQueue()
                return true
            }

            R.id.action_save_playing_queue -> {
                CreatePlaylistDialog.create(ArrayList(MusicPlayerRemote.playingQueue))
                    .show(childFragmentManager, "ADD_TO_PLAYLIST")
                return true
            }

            R.id.action_tag_editor -> {
                val intent = Intent(activity, SongTagEditorActivity::class.java)
                intent.putExtra(AbsTagEditorActivity.EXTRA_ID, song.id)
                startActivity(intent)
                return true
            }

            R.id.action_details -> {
                SongDetailDialog.create(song).show(childFragmentManager, "SONG_DETAIL")
                return true
            }

            R.id.action_go_to_album -> {
                //Hide Bottom Bar First, else Bottom Sheet doesn't collapse fully
                mainActivity.setBottomNavVisibility(false)
                mainActivity.collapsePanel()
                requireActivity().findNavController(R.id.fragment_container).navigate(
                    R.id.albumDetailsFragment,
                    bundleOf(EXTRA_ALBUM_ID to song.albumId)
                )
                return true
            }

            R.id.action_artist_info -> {
                code.name.monkey.retromusic.fragments.artists.ArtistInfoSheetFragment
                    .newInstance(MusicPlayerRemote.currentSong.artistName)
                    .show(parentFragmentManager, code.name.monkey.retromusic.fragments.artists.ArtistInfoSheetFragment.TAG)
                return true
            }

            R.id.action_go_to_artist -> {
                goToArtist(requireActivity())
                return true
            }

            R.id.action_merge_into_artist -> {
                code.name.monkey.retromusic.fragments.artists.MergeIntoArtist.show(
                    requireActivity(), listOf(MusicPlayerRemote.currentSong)
                )
                return true
            }

            R.id.now_playing -> {
                requireActivity().findNavController(R.id.fragment_container).navigate(
                    R.id.playing_queue_fragment,
                    null,
                    navOptions { launchSingleTop = true }
                )
                mainActivity.collapsePanel()
                return true
            }

            R.id.action_show_lyrics -> {
                goToLyrics(requireActivity())
                return true
            }

            R.id.action_equalizer -> {
                NavigationUtil.openEqualizer(requireActivity())
                return true
            }

            R.id.action_sleep_timer -> {
                SleepTimerDialog().show(parentFragmentManager, "SLEEP_TIMER")
                return true
            }

            R.id.action_set_as_ringtone -> {
                requireContext().run {
                    if (RingtoneManager.requiresDialog(this)) {
                        RingtoneManager.showDialog(this)
                    } else {
                        RingtoneManager.setRingtone(this, song)
                    }
                }

                return true
            }

            R.id.action_go_to_genre -> {
                val retriever = MediaMetadataRetriever()
                val trackUri =
                    ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        song.id
                    )
                retriever.setDataSource(activity, trackUri)
                var genre: String? =
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                if (genre == null) {
                    genre = "Not Specified"
                }
                showToast(genre)
                return true
            }
        }
        return false
    }

    private fun showLyricsIcon(item: MenuItem) {
        val icon =
            if (PreferenceUtil.showLyrics) R.drawable.ic_lyrics else R.drawable.ic_lyrics_outline
        val drawable = requireContext().getTintedDrawable(
            icon,
            toolbarIconColor()
        )
        item.isChecked = PreferenceUtil.showLyrics
        item.icon = drawable
    }

    abstract fun playerToolbar(): Toolbar?

    abstract fun onShow()

    abstract fun onHide()

    abstract fun toolbarIconColor(): Int

    override fun onServiceConnected() {
        updateIsFavorite()
    }

    override fun onPlayingMetaChanged() {
        updateIsFavorite()
    }

    override fun onFavoriteStateChanged() {
        updateIsFavorite(animate = true)
    }

    protected open fun toggleFavorite(song: Song) {
        lifecycleScope.launch(IO) {
            val playlist: PlaylistEntity = libraryViewModel.favoritePlaylist()
            val songEntity = song.toSongEntity(playlist.playListId)
            val isFavorite = libraryViewModel.isSongFavorite(song.id)
            if (isFavorite) {
                libraryViewModel.removeSongFromPlaylist(songEntity)
            } else {
                libraryViewModel.insertSongs(listOf(song.toSongEntity(playlist.playListId)))
            }
            libraryViewModel.forceReload(ReloadType.Playlists)
            LocalBroadcastManager.getInstance(requireContext())
                .sendBroadcast(Intent(MusicService.FAVORITE_STATE_CHANGED))
        }
    }

    fun updateIsFavorite(animate: Boolean = false) {
        lifecycleScope.launch(IO) {
            val isFavorite: Boolean =
                libraryViewModel.isSongFavorite(MusicPlayerRemote.currentSong.id)
            withContext(Main) {
                val icon = if (animate) {
                    if (isFavorite) R.drawable.avd_favorite else R.drawable.avd_unfavorite
                } else {
                    if (isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border
                }
                val drawable = requireContext().getTintedDrawable(
                    icon,
                    toolbarIconColor()
                )
                if (playerToolbar() != null) {
                    playerToolbar()?.menu?.findItem(R.id.action_toggle_favorite)?.apply {
                        setIcon(drawable)
                        title =
                            if (isFavorite) getString(R.string.action_remove_from_favorites)
                            else getString(R.string.action_add_to_favorites)
                        getIcon().also {
                            if (it is AnimatedVectorDrawable) {
                                it.start()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PreferenceUtil.circlePlayButton) {
            requireContext().theme.applyStyle(R.style.CircleFABOverlay, true)
        } else {
            requireContext().theme.applyStyle(R.style.RoundedFABOverlay, true)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (PreferenceUtil.isFullScreenMode &&
            view.findViewById<View>(R.id.status_bar) != null
        ) {
            view.findViewById<View>(R.id.status_bar).isVisible = false
        }
        playerAlbumCoverFragment = whichFragment(R.id.playerAlbumCoverFragment)
        playerAlbumCoverFragment?.setCallbacks(this)

        view.findViewById<RelativeLayout>(R.id.statusBarShadow)?.hide()
    }

    private var seasonBackground: SeasonBackgroundView? = null
    private val hiddenCoverViews = ArrayList<View>()
    private var seasonSheetCallback: BottomSheetBehavior.BottomSheetCallback? = null

    private fun isPanelOpen(state: Int) =
        state == BottomSheetBehavior.STATE_EXPANDED ||
            state == BottomSheetBehavior.STATE_DRAGGING ||
            state == BottomSheetBehavior.STATE_SETTLING

    /**
     * Season theme: a looping video / animated image behind the player, chosen by the month (settings).
     * Checked on every resume so a change in settings shows when the player comes back.
     */
    private fun refreshSeasonBackground() {
        val key = SeasonTheme.currentKey()
        if (key == seasonBackground?.key) return
        removeSeasonBackground()
        val root = view as? ViewGroup ?: return
        if (key == null) return
        // Many player styles paint a full-size layer (blurred cover, colour gradient) over everything
        // behind the controls. Leaf layers are hidden while a scene is on; a container layer (gradient
        // style) becomes the host so the scene sits inside it, under the controls.
        var group: ViewGroup = root
        for (name in SEASON_COVER_IDS) {
            val id = resources.getIdentifier(name, "id", requireContext().packageName)
            val v = if (id != 0) root.findViewById<View>(id) else null
            if (v == null || v.parent == null) continue
            if (v is ViewGroup) {
                if (v.parent === root && v.childCount > 0) group = v
            } else if (v.visibility != View.INVISIBLE) {
                v.visibility = View.INVISIBLE
                hiddenCoverViews.add(v)
            }
        }
        val bg = SeasonBackgroundView(requireContext())
        val file = SeasonTheme.currentUri()
        if (file != null) {
            bg.setSource(file)
        } else {
            val season = SeasonTheme.current()
            if (SeasonTheme.useTree()) bg.setTreeScene(season, SeasonTheme.treeState(season)) else bg.setScene(season)
        }
        val params: ViewGroup.LayoutParams = if (group is ConstraintLayout) {
            ConstraintLayout.LayoutParams(0, 0).apply {
                topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            }
        } else {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        group.addView(bg, 0, params)
        seasonBackground = bg
        root.addOnLayoutChangeListener(seasonLayoutListener)
        root.post { updateSeasonCover() }
        val behavior = (activity as? AbsSlidingMusicPanelActivity)?.getBottomSheetBehavior()
        bg.setActive(behavior == null || isPanelOpen(behavior.state))
        if (behavior != null) {
            val callback = object : BottomSheetBehavior.BottomSheetCallback() {
                override fun onSlide(bottomSheet: View, slideOffset: Float) = Unit
                override fun onStateChanged(bottomSheet: View, newState: Int) {
                    seasonBackground?.setActive(isPanelOpen(newState))
                }
            }
            behavior.addBottomSheetCallback(callback)
            seasonSheetCallback = callback
        }
    }

    /** The view the season tree wraps (the cover with its ring); null = a default place. */
    protected open fun seasonCoverView(): View? = null

    private val seasonLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateSeasonCover() }

    private fun updateSeasonCover() {
        val bg = seasonBackground ?: return
        val cv = seasonCoverView() ?: return
        if (cv.width == 0 || bg.width == 0) return
        val a = IntArray(2)
        val b = IntArray(2)
        cv.getLocationInWindow(a)
        bg.getLocationInWindow(b)
        bg.setCover(a[0] - b[0] + cv.width / 2f, a[1] - b[1] + cv.height / 2f, minOf(cv.width, cv.height) / 2f)
    }

    private fun removeSeasonBackground() {
        view?.removeOnLayoutChangeListener(seasonLayoutListener)
        seasonSheetCallback?.let { cb ->
            (activity as? AbsSlidingMusicPanelActivity)?.getBottomSheetBehavior()?.removeBottomSheetCallback(cb)
        }
        seasonSheetCallback = null
        seasonBackground?.let {
            it.release()
            (it.parent as? ViewGroup)?.removeView(it)
        }
        seasonBackground = null
        hiddenCoverViews.forEach { it.visibility = View.VISIBLE }
        hiddenCoverViews.clear()
    }

    override fun onPause() {
        super.onPause()
        seasonBackground?.setActive(false)
    }

    override fun onDestroyView() {
        removeSeasonBackground()
        super.onDestroyView()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onResume() {
        super.onResume()
        refreshSeasonBackground()
        val nps = PreferenceUtil.nowPlayingScreen

        if (nps == NowPlayingScreen.Muzio || nps == NowPlayingScreen.Peek || nps == NowPlayingScreen.Tiny) {
            playerToolbar()?.menu?.removeItem(R.id.action_toggle_lyrics)
        } else {
            playerToolbar()?.menu?.findItem(R.id.action_toggle_lyrics)?.apply {
                isChecked = PreferenceUtil.showLyrics
                showLyricsIcon(this)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        addSwipeDetector()
    }

    fun addSwipeDetector() {
        view?.setOnTouchListener(
            if (PreferenceUtil.swipeAnywhereToChangeSong) {
                SwipeDetector(
                    requireContext(),
                    playerAlbumCoverFragment?.viewPager,
                    requireView()
                )
            } else null
        )
    }

    class SwipeDetector(val context: Context, val viewPager: ViewPager?, val view: View) :
        View.OnTouchListener {
        private var flingPlayBackController: GestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onScroll(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    distanceX: Float,
                    distanceY: Float,
                ): Boolean {
                    return when {
                        abs(distanceX) > abs(distanceY) -> {
                            // Disallow Intercept Touch Event so that parent(BottomSheet) doesn't consume the events
                            view.parent.requestDisallowInterceptTouchEvent(true)
                            true
                        }

                        else -> {
                            false
                        }
                    }
                }
            })

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            viewPager?.dispatchTouchEvent(event)
            return flingPlayBackController.onTouchEvent(event)
        }
    }

    companion object {
        val TAG: String = AbsPlayerFragment::class.java.simpleName
        const val VISIBILITY_ANIM_DURATION: Long = 300
    }
}

fun goToArtist(activity: Activity) {
    if (activity !is MainActivity) return
    val song = MusicPlayerRemote.currentSong
    activity.apply {

        // Remove exit transition of current fragment so
        // it doesn't exit with a weird transition
        currentFragment(R.id.fragment_container)?.exitTransition = null

        //Hide Bottom Bar First, else Bottom Sheet doesn't collapse fully
        setBottomNavVisibility(false)
        if (getBottomSheetBehavior().state == BottomSheetBehavior.STATE_EXPANDED) {
            collapsePanel()
        }

        lifecycleScope.launch {
            val artistId = song.freshArtistId()
            findNavController(R.id.fragment_container).navigate(
                R.id.artistDetailsFragment,
                bundleOf(EXTRA_ARTIST_ID to artistId)
            )
        }
    }
}

fun goToAlbum(activity: Activity) {
    if (activity !is MainActivity) return
    val song = MusicPlayerRemote.currentSong
    activity.apply {
        currentFragment(R.id.fragment_container)?.exitTransition = null

        //Hide Bottom Bar First, else Bottom Sheet doesn't collapse fully
        setBottomNavVisibility(false)
        if (getBottomSheetBehavior().state == BottomSheetBehavior.STATE_EXPANDED) {
            collapsePanel()
        }

        findNavController(R.id.fragment_container).navigate(
            R.id.albumDetailsFragment,
            bundleOf(EXTRA_ALBUM_ID to song.albumId)
        )
    }
}

fun goToLyrics(activity: Activity) {
    if (activity !is MainActivity) return
    activity.apply {
        //Hide Bottom Bar First, else Bottom Sheet doesn't collapse fully
        setBottomNavVisibility(false)
        if (getBottomSheetBehavior().state == BottomSheetBehavior.STATE_EXPANDED) {
            collapsePanel()
        }

        findNavController(R.id.fragment_container).navigate(
            R.id.lyrics_fragment,
            null,
            navOptions { launchSingleTop = true }
        )
    }
}

private val SEASON_COVER_IDS = listOf(
    "colorBackground", "colorGradientBackground", "ringBackground", "ringTint", "mask"
)
