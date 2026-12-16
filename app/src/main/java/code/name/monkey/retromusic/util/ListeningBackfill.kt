package code.name.monkey.retromusic.util

import android.content.Context
import code.name.monkey.retromusic.db.ListeningEventEntity
import code.name.monkey.retromusic.db.RetroDatabase
import code.name.monkey.retromusic.providers.HistoryStore
import code.name.monkey.retromusic.repository.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

/**
 * Stats are computed from listening events, the play history from its own store. When a session
 * was never saved as an event (app killed, older versions) the history still knows the song was
 * played: this adds one estimated event for each history row that has no event around its time.
 * The listened time is estimated as the full song length. Safe to run again: it only adds events
 * where none exists near the history time.
 */
object ListeningBackfill {
    private const val WINDOW_MS = 90_000L

    /** Returns how many events were added. */
    suspend fun run(context: Context): Int = withContext(Dispatchers.IO) {
        runCatching {
            val koin = GlobalContext.get()
            val songs = koin.get<Repository>().allSongs()
            if (songs.isEmpty()) return@runCatching 0
            val byId = songs.associateBy { it.id }
            val dao = koin.get<RetroDatabase>().listeningEventDao()

            fun key(t: String, a: String) = t.trim().lowercase() + "\u0000" + a.trim().lowercase()
            val times = HashMap<String, MutableList<Long>>()
            dao.allEvents().forEach { times.getOrPut(key(it.title, it.artistName)) { mutableListOf() }.add(it.playedAt) }

            var added = 0
            val db = HistoryStore.getInstance(context).readableDatabase
            db.query(
                HistoryStore.RecentStoreColumns.NAME,
                arrayOf(HistoryStore.RecentStoreColumns.ID, HistoryStore.RecentStoreColumns.TIME_PLAYED),
                null, null, null, null, null
            ).use { c ->
                while (c.moveToNext()) {
                    val song = byId[c.getLong(0)] ?: continue
                    val at = c.getLong(1)
                    if (at <= 0L || song.duration <= 0L) continue
                    val near = times[key(song.title, song.artistName)]
                        ?.any { kotlin.math.abs(it - at) <= WINDOW_MS } == true
                    if (near) continue
                    dao.insert(
                        ListeningEventEntity(
                            songId = song.id, title = song.title, artistName = song.artistName,
                            albumName = song.albumName, duration = song.duration,
                            playedAt = at, listenedMs = song.duration
                        )
                    )
                    times.getOrPut(key(song.title, song.artistName)) { mutableListOf() }.add(at)
                    added++
                }
            }
            added
        }.getOrDefault(0)
    }
}
