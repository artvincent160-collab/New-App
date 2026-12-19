package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.CuratedGenres
import com.example.data.model.GenreMood
import com.example.data.model.Track
import com.example.data.model.UiState
import com.example.player.QueueState
import com.example.ui.components.AlbumSpotlightCard
import com.example.ui.components.CloudSyncPill
import com.example.ui.components.ErrorBanner
import com.example.ui.components.HeroSpotlightCard
import com.example.ui.components.ShimmerTrackPlaceholder
import com.example.ui.components.TrackRow

@Composable
fun HomeScreen(
    userName: String,
    userPhotoUrl: String?,
    selectedGenre: GenreMood,
    feedState: UiState<List<Track>>,
    favoriteIds: Set<String>,
    queueState: QueueState,
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    onSelectGenre: (GenreMood) -> Unit,
    onRetry: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenTrackOptions: (Track) -> Unit,
    onAccountClick: () -> Unit,
) {
    val firstName = userName.trim().substringBefore(" ").ifBlank { "Listener" }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = bottomContentPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Greeting Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CloudSyncPill()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Evening, $firstName",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onAccountClick)
                        .testTag("home_avatar_button"),
                ) {
                    if (!userPhotoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(userPhotoUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = stringResource(R.string.cd_account),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = stringResource(R.string.cd_account),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
        }

        // Genre / Mood filter chips
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                items(CuratedGenres, key = { it.id }) { genre ->
                    val isSelected = genre.id == selectedGenre.id
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectGenre(genre) },
                        label = {
                            Text(
                                text = genre.label,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                            selectedBorderColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("genre_chip_${genre.id}"),
                    )
                }
            }
        }

        // Feed states
        when (feedState) {
            is UiState.Loading -> {
                item {
                    ShimmerTrackPlaceholder(count = 6)
                }
            }
            is UiState.Error -> {
                item {
                    ErrorBanner(
                        message = feedState.message,
                        onRetry = onRetry,
                    )
                }
            }
            is UiState.Success -> {
                val tracks = feedState.data
                val hero = tracks.firstOrNull()
                if (hero != null) {
                    item {
                        val isActive = queueState.currentTrack?.trackId == hero.trackId
                        HeroSpotlightCard(
                            track = hero,
                            isActive = isActive,
                            isPlaying = queueState.isPlaying,
                            isFavorite = favoriteIds.contains(hero.trackId),
                            onPlayClick = {
                                if (isActive) onTogglePlayPause() else onPlayTracks(tracks, 0)
                            },
                            onFavoriteClick = { onToggleFavorite(hero) },
                        )
                    }
                }

                // Horizontal "New & Notable" row
                val shelfTracks = tracks.drop(1).take(10)
                if (shelfTracks.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "New & Notable",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(
                                    items = shelfTracks,
                                    key = { _, t -> "shelf_${t.trackId}" },
                                ) { idx, track ->
                                    val globalIdx = idx + 1
                                    AlbumSpotlightCard(
                                        track = track,
                                        isActive = queueState.currentTrack?.trackId == track.trackId,
                                        isPlaying = queueState.isPlaying,
                                        onClick = { onPlayTracks(tracks, globalIdx) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick Picks vertical list
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Quick Picks · ${selectedGenre.label}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "${tracks.size} tracks",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                itemsIndexed(
                    items = tracks,
                    key = { _, t -> "pick_${t.trackId}" },
                ) { idx, track ->
                    val isActive = queueState.currentTrack?.trackId == track.trackId
                    TrackRow(
                        track = track,
                        isActive = isActive,
                        isPlaying = queueState.isPlaying,
                        isFavorite = favoriteIds.contains(track.trackId),
                        onClick = {
                            if (isActive) onTogglePlayPause() else onPlayTracks(tracks, idx)
                        },
                        onFavoriteClick = { onToggleFavorite(track) },
                        onMoreClick = { onOpenTrackOptions(track) },
                    )
                }
            }
        }
    }
}
