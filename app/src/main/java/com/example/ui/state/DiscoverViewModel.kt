package com.example.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.CuratedGenres
import com.example.data.model.GenreMood
import com.example.data.model.Track
import com.example.data.model.UiState
import com.example.data.remote.MusicCatalogRepository
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class DiscoverViewModel(
    private val catalogRepository: MusicCatalogRepository = MusicCatalogRepository(),
) : ViewModel() {

    private val _selectedGenre = MutableStateFlow(CuratedGenres.first())
    val selectedGenre: StateFlow<GenreMood> = _selectedGenre.asStateFlow()

    private val _feedState = MutableStateFlow<UiState<List<Track>>>(UiState.Loading)
    val feedState: StateFlow<UiState<List<Track>>> = _feedState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchState = MutableStateFlow<UiState<List<Track>>>(UiState.Success(emptyList()))
    val searchState: StateFlow<UiState<List<Track>>> = _searchState.asStateFlow()

    private val _recentSearches = MutableStateFlow(
        listOf("Daft Punk", "The Weeknd", "Nujabes", "Tame Impala"),
    )
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val genreCache = mutableMapOf<String, List<Track>>()

    init {
        loadGenre(CuratedGenres.first())
        viewModelScope.launch {
            _searchQuery
                .debounce(350L)
                .distinctUntilChanged()
                .collectLatest { raw ->
                    val query = raw.trim()
                    if (query.isEmpty()) {
                        _searchState.value = UiState.Success(emptyList())
                        return@collectLatest
                    }
                    executeSearch(query)
                }
        }
    }

    fun selectGenre(genre: GenreMood) {
        if (_selectedGenre.value.id == genre.id && _feedState.value is UiState.Success) return
        _selectedGenre.value = genre
        loadGenre(genre)
    }

    fun retryFeed() {
        genreCache.remove(_selectedGenre.value.id)
        loadGenre(_selectedGenre.value)
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _searchState.value = UiState.Success(emptyList())
        } else {
            _searchState.value = UiState.Loading
        }
    }

    fun submitSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        _searchQuery.value = trimmed
        recordRecentSearch(trimmed)
        viewModelScope.launch { executeSearch(trimmed) }
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _searchState.value = UiState.Success(emptyList())
    }

    fun retrySearch() {
        val q = _searchQuery.value.trim()
        if (q.isNotEmpty()) {
            viewModelScope.launch { executeSearch(q) }
        }
    }

    private fun loadGenre(genre: GenreMood) {
        val cached = genreCache[genre.id]
        if (cached != null) {
            _feedState.value = UiState.Success(cached)
            return
        }
        _feedState.value = UiState.Loading
        viewModelScope.launch {
            catalogRepository.searchTracks(genre.query, limit = 24)
                .onSuccess { tracks ->
                    if (tracks.isEmpty()) {
                        _feedState.value = UiState.Error("No previews returned for ${genre.label}.")
                    } else {
                        genreCache[genre.id] = tracks
                        _feedState.value = UiState.Success(tracks)
                    }
                }
                .onFailure { err ->
                    _feedState.value = UiState.Error(
                        err.localizedMessage ?: "Couldn't load music catalog. Check your connection.",
                    )
                }
        }
    }

    private suspend fun executeSearch(query: String) {
        _searchState.value = UiState.Loading
        catalogRepository.searchTracks(query, limit = 30)
            .onSuccess { tracks ->
                _searchState.value = UiState.Success(tracks)
                if (tracks.isNotEmpty()) {
                    recordRecentSearch(query)
                }
            }
            .onFailure { err ->
                _searchState.value = UiState.Error(
                    err.localizedMessage ?: "Search failed. Please try again.",
                )
            }
    }

    private fun recordRecentSearch(query: String) {
        _recentSearches.update { current ->
            (listOf(query) + current.filterNot { it.equals(query, ignoreCase = true) }).take(6)
        }
    }
}
