package code.name.monkey.retromusic.fragments.folder

import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.os.Bundle
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.adapter.artist.GlassPopupMenu
import code.name.monkey.retromusic.fragments.base.AbsRecyclerViewFragment
import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.providers.BlacklistStore
import code.name.monkey.retromusic.util.PreferenceUtil
import java.io.File

/** A folder that holds songs of the library, with how many. */
class SongFolder(val path: String, val songs: Int) {
    val name: String get() = File(path).name.ifEmpty { path }
}

/**
 * The folders tab: only folders that contain songs the app shows. Long press: hide it from this
 * list or add it to the blacklist. The toolbar filter shows the hidden ones again so they can be
 * un-hidden. The first row opens the normal file browser ([FoldersFragment]).
 */
class SongFoldersFragment :
    AbsRecyclerViewFragment<SongFoldersFragment.Adapter, LinearLayoutManager>() {

    private var showHidden = false
    private var folders: List<SongFolder> = emptyList()

    override val titleRes: Int get() = R.string.folders
    override val isShuffleVisible: Boolean get() = false
    override val emptyMessage: Int get() = R.string.no_songs_folders

    override fun createLayoutManager() = LinearLayoutManager(requireContext())

    override fun createAdapter() = Adapter()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        libraryViewModel.getSongs().observe(viewLifecycleOwner) { songs -> rebuild(songs) }
    }

    private fun rebuild(songs: List<Song>) {
        folders = songs.groupBy { File(it.data).parent ?: "" }
            .filterKeys { it.isNotEmpty() }
            .map { SongFolder(it.key, it.value.size) }
            .sortedBy { it.name.lowercase() }
        refresh()
    }

    private fun refresh() {
        val hidden = hiddenFolders()
        val shown = if (showHidden) folders else folders.filter { it.path !in hidden }
        adapter?.submit(shown, hidden)
    }

    private fun hiddenFolders(): Set<String> =
        PreferenceManager.getDefaultSharedPreferences(requireContext())
            .getString(KEY_HIDDEN, "").orEmpty().split('\n').filter { it.isNotBlank() }.toSet()

    private fun setHidden(path: String, hide: Boolean) {
        val set = hiddenFolders().toMutableSet()
        if (hide) set.add(path) else set.remove(path)
        PreferenceManager.getDefaultSharedPreferences(requireContext()).edit()
            .putString(KEY_HIDDEN, set.joinToString("\n")).apply()
        refresh()
    }

    private fun openBrowser(startAt: File? = null) {
        if (startAt != null && startAt.isDirectory) PreferenceUtil.lastDirectory = startAt
        findNavController().navigate(R.id.action_folder_browser)
    }

    private fun onLongPress(folder: SongFolder, anchor: View) {
        val isHidden = folder.path in hiddenFolders()
        val popup = GlassPopupMenu(requireActivity(), anchor)
        popup.menu.add(0, 1, 0, if (isHidden) R.string.folder_unhide else R.string.folder_hide)
        popup.menu.add(0, 2, 1, R.string.action_add_to_blacklist)
        popup.setOnMenuItemClickListener { item: MenuItem ->
            when (item.itemId) {
                1 -> setHidden(folder.path, !isHidden)
                2 -> BlacklistStore.getInstance(requireContext()).addPath(File(folder.path))
            }
            true
        }
        popup.show()
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateMenu(menu, inflater)
        menu.removeItem(R.id.action_grid_size)
        menu.removeItem(R.id.action_layout_type)
        menu.removeItem(R.id.action_sort_order)
        menu.add(0, ID_SHOW_HIDDEN, 0, R.string.folder_show_hidden).apply {
            isCheckable = true
            isChecked = showHidden
            setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (item.itemId == ID_SHOW_HIDDEN) {
            showHidden = !showHidden
            item.isChecked = showHidden
            refresh()
            return true
        }
        return super.onMenuItemSelected(item)
    }

    inner class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        private var items: List<SongFolder> = emptyList()
        private var hidden: Set<String> = emptySet()

        fun submit(list: List<SongFolder>, hiddenSet: Set<String>) {
            items = list
            hidden = hiddenSet
            notifyDataSetChanged()
        }

        // position 0 is the "browse files" row
        override fun getItemCount() = items.size + 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_song_folder, parent, false)
        )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            if (position == 0) {
                holder.icon.setImageResource(R.drawable.ic_storage)
                holder.title.setText(R.string.folder_browse_files)
                holder.subtitle.setText(R.string.folder_browse_files_summary)
                holder.itemView.alpha = 1f
                holder.itemView.setOnClickListener { openBrowser() }
                holder.itemView.setOnLongClickListener(null)
                return
            }
            val f = items[position - 1]
            val isHidden = f.path in hidden
            holder.icon.setImageResource(R.drawable.ic_folder)
            holder.title.text = f.name
            holder.subtitle.text = "${f.songs}  •  ${f.path}"
            holder.itemView.alpha = if (isHidden) 0.5f else 1f
            holder.itemView.setOnClickListener { openBrowser(File(f.path)) }
            holder.itemView.setOnLongClickListener { v -> onLongPress(f, v); true }
        }

        inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.icon)
            val title: TextView = v.findViewById(R.id.title)
            val subtitle: TextView = v.findViewById(R.id.subtitle)
        }
    }

    companion object {
        private const val KEY_HIDDEN = "hidden_song_folders"
        private const val ID_SHOW_HIDDEN = 0x5F01
    }
}
