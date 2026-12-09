package code.name.monkey.retromusic.fragments.artists

import android.content.Context
import android.widget.EditText
import android.widget.LinearLayout
import androidx.preference.PreferenceManager
import code.name.monkey.retromusic.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

/**
 * Recently used artist names for the merge / "add to artist" dialogs: shown as chips under the
 * input, a tap fills it in. Newest first, at most [MAX].
 */
object ArtistNameHistory {
    private const val KEY = "recent_merge_artists"
    private const val MAX = 12

    fun recent(context: Context): List<String> =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, "")
            .orEmpty().split('\n').filter { it.isNotBlank() }

    fun remember(context: Context, name: String) {
        val n = name.trim().replace('\n', ' ')
        if (n.isEmpty()) return
        val list = listOf(n) + recent(context).filter { !it.equals(n, ignoreCase = true) }
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(KEY, list.take(MAX).joinToString("\n")).apply()
    }

    /** The dialog body: [input] with the recent names (chips) under it. */
    fun holder(context: Context, input: EditText): LinearLayout {
        val pad = (20 * context.resources.displayMetrics.density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
            val names = recent(context)
            if (names.isNotEmpty()) {
                addView(android.widget.TextView(context).apply {
                    setText(R.string.merge_recent_artists)
                    setPadding(0, pad / 2, 0, pad / 4)
                })
                addView(ChipGroup(context).apply {
                    names.forEach { n ->
                        addView(Chip(context).apply {
                            text = n
                            setOnClickListener { input.setText(n); input.setSelection(n.length) }
                        })
                    }
                })
            }
        }
    }
}
