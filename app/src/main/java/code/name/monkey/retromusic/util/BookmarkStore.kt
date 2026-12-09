package code.name.monkey.retromusic.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Marks the owner puts on a song's timeline ("come back to this part"). Stored per song id. */
object BookmarkStore {
    data class Mark(val positionMs: Int, val name: String)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("song_bookmarks", Context.MODE_PRIVATE)

    fun list(c: Context, songId: Long): List<Mark> {
        val raw = prefs(c).getString("b_$songId", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { val o = a.getJSONObject(it); Mark(o.getInt("ms"), o.optString("n")) }
                .sortedBy { it.positionMs }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(c: Context, songId: Long, marks: List<Mark>) {
        val a = JSONArray()
        marks.forEach { a.put(JSONObject().put("ms", it.positionMs).put("n", it.name)) }
        prefs(c).edit().apply { if (marks.isEmpty()) remove("b_$songId") else putString("b_$songId", a.toString()) }.apply()
    }

    fun add(c: Context, songId: Long, positionMs: Int, name: String) {
        save(c, songId, list(c, songId) + Mark(positionMs, name))
    }

    fun remove(c: Context, songId: Long, mark: Mark) {
        save(c, songId, list(c, songId).filterNot { it.positionMs == mark.positionMs && it.name == mark.name })
    }

    fun format(ms: Int): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}
