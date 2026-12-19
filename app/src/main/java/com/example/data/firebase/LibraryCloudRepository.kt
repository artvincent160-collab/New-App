package com.example.data.firebase

import com.example.data.model.FavoriteTrackDoc
import com.example.data.model.PlaylistDoc
import com.example.data.model.PlaylistTrackDoc
import com.example.data.model.Track
import com.example.data.model.sanitizeFirestoreId
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class LibraryCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private fun requireAuthorizedUid(expectedUserId: String): String {
        val current = auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to sync your library.")
        check(current == expectedUserId) { "Account changed; refusing cross-user access." }
        return current
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)
    private fun favoritesCol(uid: String) = userDoc(uid).collection("favorites")
    private fun playlistsCol(uid: String) = userDoc(uid).collection("playlists")
    private fun playlistTracksCol(uid: String, playlistId: String) =
        playlistsCol(uid).document(playlistId).collection("tracks")

    fun observeFavorites(userId: String): Flow<List<Track>> =
        favoritesCol(userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    FavoriteTrackDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                    .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    .map { it.toTrack() }
            }

    fun observePlaylists(userId: String): Flow<List<PlaylistDoc>> =
        playlistsCol(userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    PlaylistDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                    .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }

    fun observePlaylistTracks(userId: String, playlistId: String): Flow<List<PlaylistTrackDoc>> =
        playlistTracksCol(userId, playlistId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    PlaylistTrackDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                    .sortedWith(
                        compareBy<PlaylistTrackDoc> { it.order }
                            .thenBy { it.addedAt ?: Timestamp(0, 0) },
                    )
            }

    suspend fun ensureUserProfile(
        userId: String,
        displayName: String,
        photoUrl: String?,
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireAuthorizedUid(userId)
            val safeName = displayName.trim().ifBlank { "Nocturne Listener" }.take(100)
            val safePhoto = photoUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500)
            val docRef = userDoc(uid)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val createPayload = mutableMapOf<String, Any>(
                    "displayName" to safeName,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (safePhoto != null) createPayload["photoUrl"] = safePhoto
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any>(
                    "displayName" to safeName,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (safePhoto != null) updatePayload["photoUrl"] = safePhoto
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(userId: String, track: Track, currentlyFavorite: Boolean): Result<Boolean> {
        val safeTrackId = sanitizeFirestoreId(track.trackId)
        val path = "users/$userId/favorites/$safeTrackId"
        return try {
            val uid = requireAuthorizedUid(userId)
            val ref = favoritesCol(uid).document(safeTrackId)
            if (currentlyFavorite) {
                ref.delete().await()
                Result.success(false)
            } else {
                val payload = trackCoreMap(track).toMutableMap().apply {
                    put("createdAt", FieldValue.serverTimestamp())
                }
                ref.set(payload).await()
                Result.success(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (currentlyFavorite) OperationType.DELETE else OperationType.CREATE,
                path,
            )
            Result.failure(e)
        }
    }

    suspend fun createPlaylist(
        userId: String,
        name: String,
        description: String,
    ): Result<String> {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() || trimmedName.length > 80) {
            return Result.failure(IllegalArgumentException("Playlist name must be 1 to 80 characters."))
        }
        val trimmedDesc = description.trim().take(300)
        var path = "users/$userId/playlists"
        return try {
            val uid = requireAuthorizedUid(userId)
            val docRef = playlistsCol(uid).document()
            path = docRef.path
            val payload = mapOf(
                "name" to trimmedName,
                "description" to trimmedDesc,
                "coverUrl" to "",
                "trackCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePlaylist(
        userId: String,
        playlistId: String,
        name: String,
        description: String,
    ): Result<Unit> {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() || trimmedName.length > 80) {
            return Result.failure(IllegalArgumentException("Playlist name must be 1 to 80 characters."))
        }
        val trimmedDesc = description.trim().take(300)
        val path = "users/$userId/playlists/$playlistId"
        return try {
            val uid = requireAuthorizedUid(userId)
            require(playlistId.isNotBlank()) { "Playlist ID is required." }
            playlistsCol(uid).document(playlistId).update(
                mapOf(
                    "name" to trimmedName,
                    "description" to trimmedDesc,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePlaylist(userId: String, playlistId: String): Result<Unit> {
        val path = "users/$userId/playlists/$playlistId"
        return try {
            val uid = requireAuthorizedUid(userId)
            require(playlistId.isNotBlank()) { "Playlist ID is required." }
            val tracksSnap = playlistTracksCol(uid, playlistId).get().await()
            val chunks = tracksSnap.documents.chunked(350)
            for (chunk in chunks) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            playlistsCol(uid).document(playlistId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addTrackToPlaylist(
        userId: String,
        playlist: PlaylistDoc,
        track: Track,
    ): Result<Boolean> {
        val safeTrackId = sanitizeFirestoreId(track.trackId)
        val path = "users/$userId/playlists/${playlist.id}/tracks/$safeTrackId"
        return try {
            val uid = requireAuthorizedUid(userId)
            require(playlist.id.isNotBlank()) { "Playlist ID is required." }
            val playlistRef = playlistsCol(uid).document(playlist.id)
            val trackRef = playlistTracksCol(uid, playlist.id).document(safeTrackId)

            val existingTrack = trackRef.get().await()
            if (existingTrack.exists()) {
                return Result.success(false) // Already in playlist
            }

            val nextCount = (playlist.trackCount + 1L).coerceAtMost(500L)
            val nextOrder = playlist.trackCount.coerceIn(0L, 10_000L)
            val coverToUse = playlist.coverUrl.ifBlank { track.artworkUrl }.take(600)

            val trackPayload = trackCoreMap(track).toMutableMap().apply {
                put("order", nextOrder)
                put("addedAt", FieldValue.serverTimestamp())
            }

            val batch = db.batch()
            batch.set(trackRef, trackPayload)
            batch.update(
                playlistRef,
                mapOf(
                    "trackCount" to nextCount,
                    "coverUrl" to coverToUse,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.commit().await()
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun removeTrackFromPlaylist(
        userId: String,
        playlistId: String,
        trackId: String,
        remainingTracks: List<PlaylistTrackDoc>,
    ): Result<Unit> {
        val safeTrackId = sanitizeFirestoreId(trackId)
        val path = "users/$userId/playlists/$playlistId/tracks/$safeTrackId"
        return try {
            val uid = requireAuthorizedUid(userId)
            val playlistRef = playlistsCol(uid).document(playlistId)
            val trackRef = playlistTracksCol(uid, playlistId).document(safeTrackId)
            val nextList = remainingTracks.filter { it.id != safeTrackId }
            val nextCount = nextList.size.toLong().coerceIn(0L, 500L)
            val nextCover = nextList.firstOrNull()?.artworkUrl?.take(600).orEmpty()

            val batch = db.batch()
            batch.delete(trackRef)
            batch.update(
                playlistRef,
                mapOf(
                    "trackCount" to nextCount,
                    "coverUrl" to nextCover,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun trackCoreMap(track: Track): Map<String, Any> = mapOf(
        "title" to track.title.trim().ifBlank { "Untitled Track" }.take(200),
        "artist" to track.artist.trim().ifBlank { "Unknown Artist" }.take(200),
        "album" to track.album.trim().take(200),
        "genre" to track.genre.trim().take(80),
        "artworkUrl" to track.artworkUrl.trim().take(600),
        "previewUrl" to track.previewUrl.trim().take(800),
        "durationMs" to track.durationMs.coerceIn(0L, 600_000L),
        "trackTimeMillis" to track.trackTimeMillis.coerceIn(0L, 36_000_000L),
    )
}
