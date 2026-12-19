package com.example.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.data.remote.MusicCatalogRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class QueueState(
    val items: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 30_000L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val errorMessage: String? = null,
) {
    val currentTrack: Track?
        get() = items.getOrNull(currentIndex)
}

class PlaybackEngine(
    context: Context,
    private val scope: CoroutineScope,
    private val catalogRepository: MusicCatalogRepository = MusicCatalogRepository(),
) {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try {
                    mediaPlayer?.setVolume(0.25f, 0.25f)
                } catch (_: Exception) {
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    mediaPlayer?.setVolume(1f, 1f)
                } catch (_: Exception) {
                }
            }
        }
    }

    private var focusRequest: AudioFocusRequest? = null
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null
    private var prepareToken: Int = 0
    private var retriedRefreshForTrackId: String? = null

    private val _state = MutableStateFlow(QueueState())
    val state: StateFlow<QueueState> = _state.asStateFlow()

    fun playFromList(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val clamped = startIndex.coerceIn(0, tracks.lastIndex)
        _state.update {
            it.copy(
                items = tracks,
                currentIndex = clamped,
                positionMs = 0L,
                errorMessage = null,
            )
        }
        startTrackAt(clamped)
    }

    fun playSingleTrack(track: Track) {
        val current = _state.value.items
        val existingIdx = current.indexOfFirst { it.trackId == track.trackId }
        if (existingIdx >= 0) {
            _state.update { it.copy(currentIndex = existingIdx, positionMs = 0L, errorMessage = null) }
            startTrackAt(existingIdx)
        } else {
            val updated = current + track
            val newIdx = updated.lastIndex
            _state.update {
                it.copy(
                    items = updated,
                    currentIndex = newIdx,
                    positionMs = 0L,
                    errorMessage = null,
                )
            }
            startTrackAt(newIdx)
        }
    }

    fun playAt(index: Int) {
        val items = _state.value.items
        if (index !in items.indices) return
        _state.update { it.copy(currentIndex = index, positionMs = 0L, errorMessage = null) }
        startTrackAt(index)
    }

    fun addToQueue(track: Track) {
        _state.update { st ->
            if (st.items.isEmpty()) {
                return@update st.copy(items = listOf(track), currentIndex = 0)
            }
            st.copy(items = st.items + track)
        }
        if (_state.value.items.size == 1 && !_state.value.isPlaying && !_state.value.isBuffering) {
            startTrackAt(0)
        }
    }

    fun playNext(track: Track) {
        var shouldStart = false
        _state.update { st ->
            if (st.items.isEmpty() || st.currentIndex < 0) {
                shouldStart = true
                st.copy(items = listOf(track), currentIndex = 0)
            } else {
                val insertAt = (st.currentIndex + 1).coerceAtMost(st.items.size)
                val nextItems = st.items.toMutableList().apply { add(insertAt, track) }
                st.copy(items = nextItems)
            }
        }
        if (shouldStart) {
            startTrackAt(0)
        }
    }

    fun moveItem(fromIndex: Int, toIndex: Int) {
        _state.update { st ->
            if (fromIndex !in st.items.indices || toIndex !in st.items.indices || fromIndex == toIndex) {
                return@update st
            }
            val list = st.items.toMutableList()
            val currentTrack = st.currentTrack
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            val updatedCurrentIdx = currentTrack?.let { ct -> list.indexOfFirst { it === ct } } ?: st.currentIndex
            st.copy(items = list, currentIndex = updatedCurrentIdx)
        }
    }

    fun removeAt(index: Int) {
        var playNewCurrent = false
        val st = _state.value
        if (index !in st.items.indices) return
        val mutable = st.items.toMutableList()
        mutable.removeAt(index)
        if (mutable.isEmpty()) {
            stopAndClear()
            return
        }
        val newCurrent = when {
            index < st.currentIndex -> st.currentIndex - 1
            index == st.currentIndex -> {
                playNewCurrent = true
                index.coerceAtMost(mutable.lastIndex)
            }
            else -> st.currentIndex
        }
        _state.update { it.copy(items = mutable, currentIndex = newCurrent) }
        if (playNewCurrent) {
            startTrackAt(newCurrent)
        }
    }

    fun clearUpcoming() {
        _state.update { st ->
            val current = st.currentTrack ?: return@update st.copy(items = emptyList(), currentIndex = -1)
            st.copy(items = listOf(current), currentIndex = 0)
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer
        val st = _state.value
        if (st.isBuffering) return
        if (st.isPlaying) {
            pause()
        } else if (mp != null && st.currentTrack != null) {
            if (requestAudioFocus()) {
                try {
                    mp.start()
                    _state.update { it.copy(isPlaying = true, errorMessage = null) }
                    startProgressPolling()
                } catch (_: Exception) {
                    startTrackAt(st.currentIndex)
                }
            }
        } else if (st.currentTrack != null) {
            startTrackAt(st.currentIndex)
        }
    }

    fun pause() {
        try {
            mediaPlayer?.let { if (it.isPlaying) it.pause() }
        } catch (_: Exception) {
        }
        progressJob?.cancel()
        _state.update { it.copy(isPlaying = false) }
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(1L))
        try {
            mediaPlayer?.seekTo(safePos.toInt())
        } catch (_: Exception) {
        }
        _state.update { it.copy(positionMs = safePos) }
    }

    fun next() {
        val st = _state.value
        if (st.items.isEmpty()) return
        val nextIdx = if (st.shuffleEnabled && st.items.size > 1) {
            val candidates = st.items.indices.filter { it != st.currentIndex }
            candidates.random()
        } else {
            val candidate = st.currentIndex + 1
            when {
                candidate < st.items.size -> candidate
                st.repeatMode == RepeatMode.ALL -> 0
                else -> {
                    seekTo(0L)
                    pause()
                    return
                }
            }
        }
        _state.update { it.copy(currentIndex = nextIdx, positionMs = 0L, errorMessage = null) }
        startTrackAt(nextIdx)
    }

    fun previous() {
        val st = _state.value
        if (st.items.isEmpty()) return
        if (st.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (st.currentIndex - 1 >= 0) {
            st.currentIndex - 1
        } else if (st.repeatMode == RepeatMode.ALL) {
            st.items.lastIndex
        } else {
            0
        }
        _state.update { it.copy(currentIndex = prevIdx, positionMs = 0L, errorMessage = null) }
        startTrackAt(prevIdx)
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _state.update { st ->
            val nextMode = when (st.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            st.copy(repeatMode = nextMode)
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun retryCurrentTrack() {
        val idx = _state.value.currentIndex
        if (idx in _state.value.items.indices) {
            retriedRefreshForTrackId = null
            startTrackAt(idx)
        }
    }

    private fun startTrackAt(index: Int, overrideUrl: String? = null) {
        val track = _state.value.items.getOrNull(index) ?: return
        val url = overrideUrl ?: track.previewUrl
        if (url.isBlank()) {
            _state.update { it.copy(isBuffering = false, isPlaying = false, errorMessage = "Preview unavailable for this track.") }
            return
        }

        val myToken = ++prepareToken
        progressJob?.cancel()
        releasePlayer()

        _state.update {
            it.copy(
                currentIndex = index,
                isBuffering = true,
                isPlaying = false,
                positionMs = 0L,
                durationMs = track.durationMs.coerceAtLeast(30_000L),
                errorMessage = null,
            )
        }

        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(audioAttributes)
            mp.setDataSource(url)
            mp.setOnPreparedListener { player ->
                if (myToken != prepareToken) return@setOnPreparedListener
                val dur = player.duration.takeIf { it > 0 }?.toLong() ?: 30_000L
                val gotFocus = requestAudioFocus()
                if (gotFocus) {
                    player.start()
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = true,
                            durationMs = dur,
                            positionMs = 0L,
                            errorMessage = null,
                        )
                    }
                    startProgressPolling()
                } else {
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = false,
                            durationMs = dur,
                        )
                    }
                }
            }
            mp.setOnCompletionListener {
                if (myToken != prepareToken) return@setOnCompletionListener
                when (_state.value.repeatMode) {
                    RepeatMode.ONE -> startTrackAt(_state.value.currentIndex)
                    RepeatMode.ALL, RepeatMode.OFF -> next()
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                if (myToken != prepareToken) return@setOnErrorListener true
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra for ${track.title}")
                if (retriedRefreshForTrackId != track.trackId) {
                    retriedRefreshForTrackId = track.trackId
                    scope.launch {
                        val refreshed = catalogRepository.refreshPreviewUrl(track.trackId)
                        if (refreshed != null && myToken == prepareToken) {
                            startTrackAt(index, overrideUrl = refreshed)
                        } else if (myToken == prepareToken) {
                            _state.update {
                                it.copy(
                                    isBuffering = false,
                                    isPlaying = false,
                                    errorMessage = "Could not stream this preview. Tap retry or skip.",
                                )
                            }
                        }
                    }
                } else {
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = false,
                            errorMessage = "Could not stream this preview. Check your connection.",
                        )
                    }
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to prepare preview stream", e)
            _state.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorMessage = "Unable to play this preview.",
                )
            }
        }
    }

    private fun startProgressPolling() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer
                if (mp != null) {
                    try {
                        if (mp.isPlaying) {
                            val pos = mp.currentPosition.toLong().coerceAtLeast(0L)
                            val dur = mp.duration.takeIf { it > 0 }?.toLong() ?: _state.value.durationMs
                            _state.update { it.copy(positionMs = pos, durationMs = dur) }
                        }
                    } catch (_: Exception) {
                    }
                }
                delay(200L)
            }
        }
    }

    private fun stopAndClear() {
        prepareToken++
        progressJob?.cancel()
        releasePlayer()
        abandonAudioFocus()
        _state.value = QueueState()
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(audioAttributes)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusChangeListener)
        }
    }

    private fun releasePlayer() {
        try {
            mediaPlayer?.reset()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    fun release() {
        prepareToken++
        progressJob?.cancel()
        releasePlayer()
        abandonAudioFocus()
    }

    private companion object {
        const val TAG = "PlaybackEngine"
    }
}
