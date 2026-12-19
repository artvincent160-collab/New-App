package com.example.data.remote

import com.example.data.model.Track
import com.example.data.model.sanitizeFirestoreId
import kotlinx.coroutines.CancellationException

class MusicCatalogRepository(
    private val api: ItunesApiService = NetworkModule.itunesApi,
) {
    suspend fun searchTracks(query: String, limit: Int = 25): Result<List<Track>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())
        return try {
            val response = api.searchSongs(term = trimmed, limit = limit)
            val tracks = response.results.mapNotNull { it.toDomainTrack() }
            Result.success(tracks.distinctBy { it.trackId })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshPreviewUrl(trackId: String): String? {
        return try {
            val numericId = trackId.filter { it.isDigit() }
            if (numericId.isEmpty()) return null
            api.lookupTrack(numericId).results.firstOrNull()?.previewUrl?.takeIf { it.startsWith("https://") }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun ItunesTrackDto.toDomainTrack(): Track? {
        val id = trackId?.toString()?.let(::sanitizeFirestoreId) ?: return null
        val preview = previewUrl?.takeIf { it.startsWith("https://") } ?: return null
        val name = trackName?.trim()?.take(200)?.takeIf { it.isNotEmpty() } ?: return null
        val artist = artistName?.trim()?.take(200)?.takeIf { it.isNotEmpty() } ?: return null
        val highResArt = artworkUrl100
            ?.replace("100x100bb.jpg", "600x600bb.jpg")
            ?.replace("100x100bb.png", "600x600bb.png")
            ?.take(600)
            .orEmpty()
        return Track(
            trackId = id,
            title = name,
            artist = artist,
            album = collectionName?.trim()?.take(200).orEmpty(),
            genre = primaryGenreName?.trim()?.take(80).orEmpty(),
            artworkUrl = highResArt,
            previewUrl = preview.take(800),
            durationMs = 30_000L,
            trackTimeMillis = (trackTimeMillis ?: 0L).coerceIn(0L, 36_000_000L),
        )
    }
}
