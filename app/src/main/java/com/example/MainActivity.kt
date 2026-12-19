package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.firebase.LibraryCloudRepository
import com.example.data.model.PlaylistDoc
import com.example.data.model.Track
import com.example.data.model.UiState
import com.example.ui.components.AddToPlaylistSheet
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.NowPlayingOverlay
import com.example.ui.components.PlaylistEditorDialog
import com.example.ui.components.TrackOptionsSheet
import com.example.ui.components.UpNextQueueSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.WebsitePreviewScreen
import com.example.ui.state.DiscoverViewModel
import com.example.ui.state.LibraryViewModel
import com.example.ui.state.PlayerViewModel
import com.example.ui.theme.NocturneTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_tab_home"),
    SEARCH(R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search, "nav_tab_search"),
    LIBRARY(R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_tab_library"),
}

private sealed interface LibraryDetailRoute {
    data object None : LibraryDetailRoute
    data object Favorites : LibraryDetailRoute
    data class Playlist(val playlistId: String) : LibraryDetailRoute
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NocturneTheme {
                NocturneAppRoot()
            }
        }
    }
}

@Composable
private fun NocturneAppRoot(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
    } else {
        key(user.uid) {
            NocturneAuthenticatedShell(user = user)
        }
    }
}

@Composable
private fun NocturneAuthenticatedShell(user: FirebaseUser) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val discoverViewModel: DiscoverViewModel = viewModel(
        key = "discover_${user.uid}",
        factory = viewModelFactory {
            initializer { DiscoverViewModel() }
        },
    )

    val playerViewModel: PlayerViewModel = viewModel(
        key = "player_${user.uid}",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                PlayerViewModel(app.applicationContext)
            }
        },
    )

    val libraryViewModel: LibraryViewModel = viewModel(
        key = "library_${user.uid}",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                LibraryViewModel(
                    repository = LibraryCloudRepository(db),
                    currentUserId = user.uid,
                    userDisplayName = user.displayName ?: "Nocturne Listener",
                    userPhotoUrl = user.photoUrl?.toString(),
                )
            }
        },
    )

    // Collect reactive state
    val selectedGenre by discoverViewModel.selectedGenre.collectAsStateWithLifecycle()
    val feedState by discoverViewModel.feedState.collectAsStateWithLifecycle()
    val searchQuery by discoverViewModel.searchQuery.collectAsStateWithLifecycle()
    val searchState by discoverViewModel.searchState.collectAsStateWithLifecycle()
    val recentSearches by discoverViewModel.recentSearches.collectAsStateWithLifecycle()

    val favoritesState by libraryViewModel.favoritesState.collectAsStateWithLifecycle()
    val favoriteIds by libraryViewModel.favoriteIds.collectAsStateWithLifecycle()
    val playlistsState by libraryViewModel.playlistsState.collectAsStateWithLifecycle()
    val activePlaylistTracksState by libraryViewModel.activePlaylistTracksState.collectAsStateWithLifecycle()

    val queueState by playerViewModel.queueState.collectAsStateWithLifecycle()
    val isPlayerExpanded by playerViewModel.isPlayerExpanded.collectAsStateWithLifecycle()
    val isQueueVisible by playerViewModel.isQueueVisible.collectAsStateWithLifecycle()

    // Navigation & modal UI state
    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var libraryDetail by remember { mutableStateOf<LibraryDetailRoute>(LibraryDetailRoute.None) }
    var optionsTrack by remember { mutableStateOf<Track?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistDoc?>(null) }
    var pendingAddAfterCreate by remember { mutableStateOf<Track?>(null) }
    var showWebsitePreview by remember { mutableStateOf(false) }

    LaunchedEffect(libraryDetail) {
        val pid = (libraryDetail as? LibraryDetailRoute.Playlist)?.playlistId
        libraryViewModel.selectPlaylist(pid)
    }

    LaunchedEffect(libraryViewModel) {
        libraryViewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(enabled = isPlayerExpanded) {
        playerViewModel.collapsePlayer()
    }

    val playlists = (playlistsState as? UiState.Success)?.data.orEmpty()
    val hasMiniPlayer = queueState.currentTrack != null
    val contentBottomPadding = if (hasMiniPlayer) 104.dp else 28.dp

    val performSignOut: () -> Unit = {
        playerViewModel.pause()
        signOut(credentialManager = credentialManager, scope = scope)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = if (hasMiniPlayer) 80.dp else 8.dp),
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.navigationBars),
                        ) {
                            AnimatedVisibility(visible = hasMiniPlayer) {
                                MiniPlayerBar(
                                    queueState = queueState,
                                    isFavorite = queueState.currentTrack?.let { favoriteIds.contains(it.trackId) } == true,
                                    onExpandClick = { playerViewModel.expandPlayer() },
                                    onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                    onToggleFavorite = {
                                        queueState.currentTrack?.let { libraryViewModel.toggleFavorite(it) }
                                    },
                                    onNextClick = { playerViewModel.next() },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = WindowInsets(0, 0, 0, 0),
                            ) {
                                AppTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            if (currentTab == tab && tab == AppTab.LIBRARY) {
                                                libraryDetail = LibraryDetailRoute.None
                                            }
                                            currentTab = tab
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes),
                                            )
                                        },
                                        label = { Text(stringResource(tab.labelRes)) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        modifier = Modifier.testTag(tab.testTag),
                                    )
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .statusBarsPadding(),
                ) {
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            Spacer(Modifier.height(16.dp))
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        if (currentTab == tab && tab == AppTab.LIBRARY) {
                                            libraryDetail = LibraryDetailRoute.None
                                        }
                                        currentTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes),
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.testTag(tab.testTag),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 860.dp),
                        ) {
                            when (currentTab) {
                                AppTab.HOME -> HomeScreen(
                                    userName = user.displayName.orEmpty(),
                                    userPhotoUrl = user.photoUrl?.toString(),
                                    selectedGenre = selectedGenre,
                                    feedState = feedState,
                                    favoriteIds = favoriteIds,
                                    queueState = queueState,
                                    bottomContentPadding = contentBottomPadding,
                                    onSelectGenre = { discoverViewModel.selectGenre(it) },
                                    onRetry = { discoverViewModel.retryFeed() },
                                    onPlayTracks = { list, idx -> playerViewModel.playFromList(list, idx) },
                                    onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                                    onOpenTrackOptions = { optionsTrack = it },
                                    onAccountClick = {
                                        libraryDetail = LibraryDetailRoute.None
                                        currentTab = AppTab.LIBRARY
                                    },
                                )

                                AppTab.SEARCH -> SearchScreen(
                                    query = searchQuery,
                                    recentSearches = recentSearches,
                                    searchState = searchState,
                                    favoriteIds = favoriteIds,
                                    queueState = queueState,
                                    bottomContentPadding = contentBottomPadding,
                                    onQueryChange = { discoverViewModel.onSearchQueryChange(it) },
                                    onSubmitQuery = { discoverViewModel.submitSearch(it) },
                                    onClearQuery = { discoverViewModel.clearSearch() },
                                    onRetry = { discoverViewModel.retrySearch() },
                                    onPlayTracks = { list, idx -> playerViewModel.playFromList(list, idx) },
                                    onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                    onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                                    onOpenTrackOptions = { optionsTrack = it },
                                )

                                AppTab.LIBRARY -> when (val detail = libraryDetail) {
                                    LibraryDetailRoute.None -> LibraryScreen(
                                        userName = user.displayName.orEmpty(),
                                        userEmail = user.email,
                                        userPhotoUrl = user.photoUrl?.toString(),
                                        favoritesState = favoritesState,
                                        playlistsState = playlistsState,
                                        bottomContentPadding = contentBottomPadding,
                                        onOpenFavorites = { libraryDetail = LibraryDetailRoute.Favorites },
                                        onOpenPlaylist = { libraryDetail = LibraryDetailRoute.Playlist(it.id) },
                                        onCreatePlaylistClick = { showCreatePlaylistDialog = true },
                                        onOpenWebsiteClick = {
                                            playerViewModel.pause()
                                            showWebsitePreview = true
                                        },
                                        onSignOutClick = performSignOut,
                                    )

                                    LibraryDetailRoute.Favorites -> PlaylistDetailScreen(
                                        title = stringResource(R.string.liked_tracks),
                                        description = "Tracks saved across your devices",
                                        coverUrl = "",
                                        isFavoritesCollection = true,
                                        tracksState = favoritesState,
                                        favoriteIds = favoriteIds,
                                        queueState = queueState,
                                        bottomContentPadding = contentBottomPadding,
                                        onBack = { libraryDetail = LibraryDetailRoute.None },
                                        onPlayTracks = { list, idx -> playerViewModel.playFromList(list, idx) },
                                        onShufflePlay = { list ->
                                            playerViewModel.playFromList(list.shuffled(), 0)
                                        },
                                        onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                        onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                                        onOpenTrackOptions = { optionsTrack = it },
                                    )

                                    is LibraryDetailRoute.Playlist -> {
                                        val pl = playlists.firstOrNull { it.id == detail.playlistId }
                                        val mappedTracksState: UiState<List<Track>> = when (val st = activePlaylistTracksState) {
                                            is UiState.Loading -> UiState.Loading
                                            is UiState.Error -> UiState.Error(st.message)
                                            is UiState.Success -> UiState.Success(st.data.map { it.toTrack() })
                                        }
                                        PlaylistDetailScreen(
                                            title = pl?.name ?: "Playlist",
                                            description = pl?.description.orEmpty(),
                                            coverUrl = pl?.coverUrl.orEmpty(),
                                            isFavoritesCollection = false,
                                            tracksState = mappedTracksState,
                                            favoriteIds = favoriteIds,
                                            queueState = queueState,
                                            bottomContentPadding = contentBottomPadding,
                                            onBack = { libraryDetail = LibraryDetailRoute.None },
                                            onPlayTracks = { list, idx -> playerViewModel.playFromList(list, idx) },
                                            onShufflePlay = { list ->
                                                playerViewModel.playFromList(list.shuffled(), 0)
                                            },
                                            onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                            onToggleFavorite = { libraryViewModel.toggleFavorite(it) },
                                            onOpenTrackOptions = { optionsTrack = it },
                                            onEditPlaylist = pl?.let { { editingPlaylist = it } },
                                            onDeletePlaylist = pl?.let {
                                                {
                                                    libraryViewModel.deletePlaylist(it.id) {
                                                        libraryDetail = LibraryDetailRoute.None
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (useNavRail && hasMiniPlayer) {
                            MiniPlayerBar(
                                queueState = queueState,
                                isFavorite = queueState.currentTrack?.let { favoriteIds.contains(it.trackId) } == true,
                                onExpandClick = { playerViewModel.expandPlayer() },
                                onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                onToggleFavorite = {
                                    queueState.currentTrack?.let { libraryViewModel.toggleFavorite(it) }
                                },
                                onNextClick = { playerViewModel.next() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .widthIn(max = 720.dp)
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                                    .windowInsetsPadding(WindowInsets.navigationBars),
                            )
                        }
                    }
                }
            }
        }

        // Full-screen Now Playing Overlay
        AnimatedVisibility(
            visible = isPlayerExpanded && queueState.currentTrack != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                NowPlayingOverlay(
                    queueState = queueState,
                    isFavorite = queueState.currentTrack?.let { favoriteIds.contains(it.trackId) } == true,
                    onCollapse = { playerViewModel.collapsePlayer() },
                    onTogglePlayPause = { playerViewModel.togglePlayPause() },
                    onNext = { playerViewModel.next() },
                    onPrevious = { playerViewModel.previous() },
                    onSeekTo = { playerViewModel.seekTo(it) },
                    onToggleShuffle = { playerViewModel.toggleShuffle() },
                    onCycleRepeat = { playerViewModel.cycleRepeatMode() },
                    onToggleFavorite = {
                        queueState.currentTrack?.let { libraryViewModel.toggleFavorite(it) }
                    },
                    onAddToPlaylist = { addToPlaylistTrack = it },
                    onOpenQueue = { playerViewModel.showQueue() },
                    onRetryStream = { playerViewModel.retryCurrentTrack() },
                )
            }
        }

        // Track Options Bottom Sheet
        optionsTrack?.let { track ->
            val currentPlaylistId = (libraryDetail as? LibraryDetailRoute.Playlist)
                ?.takeIf { currentTab == AppTab.LIBRARY }
                ?.playlistId
            TrackOptionsSheet(
                track = track,
                isFavorite = favoriteIds.contains(track.trackId),
                onDismiss = { optionsTrack = null },
                onPlayNext = {
                    playerViewModel.playNext(track)
                    libraryViewModel.showMessage("Playing \"${track.title}\" next")
                },
                onAddToQueue = {
                    playerViewModel.addToQueue(track)
                    libraryViewModel.showMessage("Added \"${track.title}\" to queue")
                },
                onToggleFavorite = { libraryViewModel.toggleFavorite(track) },
                onAddToPlaylist = { addToPlaylistTrack = track },
                onRemoveFromPlaylist = currentPlaylistId?.let { pid ->
                    { libraryViewModel.removeTrackFromPlaylist(pid, track.trackId) }
                },
            )
        }

        // Add to Playlist Sheet
        addToPlaylistTrack?.let { track ->
            AddToPlaylistSheet(
                track = track,
                playlists = playlists,
                onDismiss = { addToPlaylistTrack = null },
                onSelectPlaylist = { pl -> libraryViewModel.addTrackToPlaylist(pl, track) },
                onCreateNewPlaylist = {
                    pendingAddAfterCreate = track
                    showCreatePlaylistDialog = true
                },
            )
        }

        // Up Next Queue Sheet
        if (isQueueVisible) {
            UpNextQueueSheet(
                queueState = queueState,
                onDismiss = { playerViewModel.hideQueue() },
                onPlayAt = { playerViewModel.playAt(it) },
                onMoveItem = { from, to -> playerViewModel.moveItem(from, to) },
                onRemoveAt = { playerViewModel.removeAt(it) },
                onClearUpcoming = { playerViewModel.clearUpcoming() },
            )
        }

        // Create Playlist Dialog
        if (showCreatePlaylistDialog) {
            PlaylistEditorDialog(
                title = "New Playlist",
                confirmLabel = stringResource(R.string.create),
                onDismiss = {
                    showCreatePlaylistDialog = false
                    pendingAddAfterCreate = null
                },
                onConfirm = { name, desc ->
                    showCreatePlaylistDialog = false
                    val pendingTrack = pendingAddAfterCreate
                    pendingAddAfterCreate = null
                    libraryViewModel.createPlaylist(name, desc) { newId ->
                        if (pendingTrack != null) {
                            val stubPlaylist = PlaylistDoc(
                                id = newId,
                                name = name,
                                description = desc,
                                coverUrl = "",
                                trackCount = 0L,
                            )
                            libraryViewModel.addTrackToPlaylist(stubPlaylist, pendingTrack)
                        }
                    }
                },
            )
        }

        // Edit Playlist Dialog
        editingPlaylist?.let { pl ->
            PlaylistEditorDialog(
                title = "Edit Playlist",
                confirmLabel = stringResource(R.string.save),
                initialName = pl.name,
                initialDescription = pl.description,
                onDismiss = { editingPlaylist = null },
                onConfirm = { name, desc ->
                    editingPlaylist = null
                    libraryViewModel.updatePlaylist(pl.id, name, desc)
                },
            )
        }

        // Bundled Website Preview Overlay
        AnimatedVisibility(
            visible = showWebsitePreview,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            WebsitePreviewScreen(onBack = { showWebsitePreview = false })
        }
    }
}
