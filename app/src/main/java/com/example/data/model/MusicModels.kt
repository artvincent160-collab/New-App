package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

data class Track(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val artworkUrl: String,
    val previewUrl: String,
    val durationMs: Long = 30_000L,
    val trackTimeMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class FavoriteTrackDoc(
    @DocumentId val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val artworkUrl: String = "",
    val previewUrl: String = "",
    val durationMs: Long = 30_000L,
    val trackTimeMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
) {
    fun toTrack(): Track = Track(
        trackId = id,
        title = title,
        artist = artist,
        album = album,
        genre = genre,
        artworkUrl = artworkUrl,
        previewUrl = previewUrl,
        durationMs = durationMs,
        trackTimeMillis = trackTimeMillis,
    )
}

@Keep
@IgnoreExtraProperties
data class PlaylistDoc(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val trackCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class PlaylistTrackDoc(
    @DocumentId val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val artworkUrl: String = "",
    val previewUrl: String = "",
    val durationMs: Long = 30_000L,
    val trackTimeMillis: Long = 0L,
    val order: Long = 0L,
    @ServerTimestamp val addedAt: Timestamp? = null,
) {
    fun toTrack(): Track = Track(
        trackId = id,
        title = title,
        artist = artist,
        album = album,
        genre = genre,
        artworkUrl = artworkUrl,
        previewUrl = previewUrl,
        durationMs = durationMs,
        trackTimeMillis = trackTimeMillis,
    )
}

data class GenreMood(
    val id: String,
    val label: String,
    val query: String,
    val accentHex: Long,
)

val CuratedGenres: List<GenreMood> = listOf(
    GenreMood("trending", "Trending", "top hits pop 2025", 0xFFFF6B4A),
    GenreMood("synthwave", "Synthwave", "synthwave retrowave night", 0xFF38E1B8),
    GenreMood("lofi", "Lo-Fi", "lofi chill beats study", 0xFF8B7DFF),
    GenreMood("indie", "Indie", "indie alternative dream pop", 0xFFFFB454),
    GenreMood("electronic", "Electronic", "electronic house melodic", 0xFF3EC6FF),
    GenreMood("jazz", "Late Jazz", "late night smooth jazz", 0xFFE58F65),
    GenreMood("rnb", "R&B", "modern r&b soul", 0xFFFF5C8A),
    GenreMood("acoustic", "Acoustic", "acoustic singer songwriter", 0xFF7BE495),
)

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

fun formatDurationMs(ms: Long): String {
    val safeSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = safeSeconds / 60L
    val seconds = safeSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

fun sanitizeFirestoreId(raw: String): String {
    val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
    return cleaned.take(120).ifBlank { "track_${raw.hashCode().toUInt()}" }
}
