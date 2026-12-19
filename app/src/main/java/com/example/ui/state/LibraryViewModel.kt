package com.example.ui.state

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.LibraryCloudRepository
import com.example.data.model.PlaylistDoc
import com.example.data.model.PlaylistTrackDoc
import com.example.data.model.Track
import com.example.data.model.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: LibraryCloudRepository,
    private val currentUserId: String,
    userDisplayName: String,
    userPhotoUrl: String?,
) : ViewModel() {

    private val _selectedPlaylistId = MutableStateFlow<String?>(null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val favoritesState: StateFlow<UiState<List<Track>>> = repository.observeFavorites(currentUserId)
        .map<List<Track>, UiState<List<Track>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing favorites", fsError ?: error)
            emit(UiState.Error((fsError ?: error).message ?: "Failed to sync liked tracks."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading,
        )

    val favoriteIds: StateFlow<Set<String>> = favoritesState
        .map { state ->
            when (state) {
                is UiState.Success -> state.data.map { it.trackId }.toSet()
                else -> emptySet()
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptySet(),
        )

    val playlistsState: StateFlow<UiState<List<PlaylistDoc>>> = repository.observePlaylists(currentUserId)
        .map<List<PlaylistDoc>, UiState<List<PlaylistDoc>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing playlists", fsError ?: error)
            emit(UiState.Error((fsError ?: error).message ?: "Failed to sync playlists."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading,
        )

    val activePlaylistTracksState: StateFlow<UiState<List<PlaylistTrackDoc>>> = _selectedPlaylistId
        .flatMapLatest { playlistId ->
            if (playlistId.isNullOrBlank()) {
                flowOf<UiState<List<PlaylistTrackDoc>>>(UiState.Success(emptyList()))
            } else {
                repository.observePlaylistTracks(currentUserId, playlistId)
                    .map<List<PlaylistTrackDoc>, UiState<List<PlaylistTrackDoc>>> { UiState.Success(it) }
                    .catch { error ->
                        val fsError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fsError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing playlist tracks", fsError ?: error)
                        emit(UiState.Error((fsError ?: error).message ?: "Failed to load playlist tracks."))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading,
        )

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(currentUserId, userDisplayName, userPhotoUrl)
        }
    }

    fun selectPlaylist(playlistId: String?) {
        _selectedPlaylistId.value = playlistId
    }

    fun toggleFavorite(track: Track) {
        val isFav = favoriteIds.value.contains(track.trackId)
        viewModelScope.launch {
            repository.toggleFavorite(currentUserId, track, isFav)
                .onSuccess { nowFav ->
                    _messages.tryEmit(
                        if (nowFav) "Saved \"${track.title}\" to Liked Tracks"
                        else "Removed from Liked Tracks",
                    )
                }
                .onFailure {
                    _messages.tryEmit("Could not update favorites. Please retry.")
                }
        }
    }

    fun createPlaylist(name: String, description: String, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            repository.createPlaylist(currentUserId, name, description)
                .onSuccess { id ->
                    _messages.tryEmit("Playlist \"${name.trim()}\" created")
                    onCreated(id)
                }
                .onFailure { err ->
                    _messages.tryEmit(err.localizedMessage ?: "Couldn't create playlist.")
                }
        }
    }

    fun updatePlaylist(playlistId: String, name: String, description: String) {
        viewModelScope.launch {
            repository.updatePlaylist(currentUserId, playlistId, name, description)
                .onSuccess { _messages.tryEmit("Playlist updated") }
                .onFailure { err ->
                    _messages.tryEmit(err.localizedMessage ?: "Couldn't update playlist.")
                }
        }
    }

    fun deletePlaylist(playlistId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deletePlaylist(currentUserId, playlistId)
                .onSuccess {
                    if (_selectedPlaylistId.value == playlistId) {
                        _selectedPlaylistId.value = null
                    }
                    _messages.tryEmit("Playlist deleted")
                    onDeleted()
                }
                .onFailure {
                    _messages.tryEmit("Couldn't delete playlist.")
                }
        }
    }

    fun addTrackToPlaylist(playlist: PlaylistDoc, track: Track) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(currentUserId, playlist, track)
                .onSuccess { added ->
                    _messages.tryEmit(
                        if (added) "Added to \"${playlist.name}\""
                        else "Already in \"${playlist.name}\"",
                    )
                }
                .onFailure {
                    _messages.tryEmit("Couldn't add track to playlist.")
                }
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        val current = (activePlaylistTracksState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(currentUserId, playlistId, trackId, current)
                .onSuccess { _messages.tryEmit("Removed from playlist") }
                .onFailure { _messages.tryEmit("Couldn't remove track.") }
        }
    }

    fun showMessage(message: String) {
        _messages.tryEmit(message)
    }

    private companion object {
        const val TAG = "LibraryVM"
    }
}
