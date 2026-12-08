package code.name.monkey.retromusic.util

import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.SongRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.get

/**
 * Playlists, history and play counts keep their own copy of a song's tags. After a tag edit that copy is
 * stale (old artist name), so show the library's current data for the songs that still exist.
 */
suspend fun List<Song>.withFreshTags(): List<Song> {
    if (isEmpty()) return this
    return withContext(Dispatchers.IO) {
        runCatching {
            val library = get<SongRepository>(SongRepository::class.java).songs().associateBy { it.id }
            map { library[it.id] ?: it }
        }.getOrDefault(this@withFreshTags)
    }
}
