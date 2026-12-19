package com.example.ui.state

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.Track
import com.example.player.PlaybackEngine
import com.example.player.QueueState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PlayerViewModel(
    appContext: Context,
) : ViewModel() {

    private val engine = PlaybackEngine(appContext, viewModelScope)

    val queueState: StateFlow<QueueState> = engine.state

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    private val _isQueueVisible = MutableStateFlow(false)
    val isQueueVisible: StateFlow<Boolean> = _isQueueVisible.asStateFlow()

    fun playFromList(tracks: List<Track>, startIndex: Int) = engine.playFromList(tracks, startIndex)
    fun playSingleTrack(track: Track) = engine.playSingleTrack(track)
    fun playAt(index: Int) = engine.playAt(index)
    fun addToQueue(track: Track) = engine.addToQueue(track)
    fun playNext(track: Track) = engine.playNext(track)
    fun moveItem(fromIndex: Int, toIndex: Int) = engine.moveItem(fromIndex, toIndex)
    fun removeAt(index: Int) = engine.removeAt(index)
    fun clearUpcoming() = engine.clearUpcoming()
    fun togglePlayPause() = engine.togglePlayPause()
    fun pause() = engine.pause()
    fun seekTo(positionMs: Long) = engine.seekTo(positionMs)
    fun next() = engine.next()
    fun previous() = engine.previous()
    fun toggleShuffle() = engine.toggleShuffle()
    fun cycleRepeatMode() = engine.cycleRepeatMode()
    fun retryCurrentTrack() = engine.retryCurrentTrack()
    fun clearError() = engine.clearError()

    fun expandPlayer() {
        _isPlayerExpanded.value = true
    }

    fun collapsePlayer() {
        _isPlayerExpanded.value = false
    }

    fun showQueue() {
        _isQueueVisible.value = true
    }

    fun hideQueue() {
        _isQueueVisible.value = false
    }

    override fun onCleared() {
        engine.release()
        super.onCleared()
    }
}
