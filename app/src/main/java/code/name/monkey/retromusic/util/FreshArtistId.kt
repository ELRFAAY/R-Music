package code.name.monkey.retromusic.util

import code.name.monkey.retromusic.model.Song
import code.name.monkey.retromusic.repository.SongRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.get

/**
 * MediaStore gives an artist a new id when songs are re-tagged, so the artistId a queued or listed Song
 * carries can be stale (the artist page then opens empty). Ask the library for the song's current artist id.
 */
suspend fun Song.freshArtistId(): Long = withContext(Dispatchers.IO) {
    runCatching {
        get<SongRepository>(SongRepository::class.java).song(id).takeIf { it.id > 0 }?.artistId
    }.getOrNull() ?: artistId
}
