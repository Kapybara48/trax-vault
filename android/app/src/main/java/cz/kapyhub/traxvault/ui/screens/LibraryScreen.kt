package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.data.local.AlbumEntity
import cz.kapyhub.traxvault.data.local.ArtistEntity
import cz.kapyhub.traxvault.data.local.PlaylistEntity
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.download.OfflineDownloadManager
import cz.kapyhub.traxvault.ui.components.ArtworkImage
import cz.kapyhub.traxvault.ui.components.CreatePlaylistDialog
import cz.kapyhub.traxvault.ui.theme.AmberAccent
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    repository: TraxRepository,
    downloadManager: OfflineDownloadManager,
    onOpenAlbum: (Int) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (Int) -> Unit,
    onOpenStats: () -> Unit = {},
    initialOfflineOnly: Boolean = false
) {
    val scope = rememberCoroutineScope()
    val albums by repository.observeAlbums().collectAsState(initial = emptyList())
    val artists by repository.observeArtists().collectAsState(initial = emptyList())
    val playlists by repository.observePlaylists().collectAsState(initial = emptyList())
    val downloadedTracks by repository.observeDownloadedTracks().collectAsState(initial = emptyList())
    val albumGridColumns by repository.prefs.albumGridColumns.collectAsState()
    val isSyncing by repository.isSyncing.collectAsState()

    val downloadedByAlbum = remember(downloadedTracks) {
        downloadedTracks.groupBy { it.albumId }
    }
    val localCoverByAlbum = remember(downloadedTracks) {
        downloadedTracks.mapNotNull { dt -> dt.localCoverPath?.let { dt.albumId to it } }.toMap()
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=Albums, 1=Singles, 2=Artists, 3=Playlists
    var isGridView by rememberSaveable { mutableStateOf(true) }
    var offlineOnly by rememberSaveable(initialOfflineOnly) { mutableStateOf(initialOfflineOnly) }
    var showCreatePlaylist by remember { mutableStateOf(false) }

    val regularAlbums = remember(albums) { albums.filter { !it.isSingles } }
    val singlesAlbums = remember(albums) {
        albums.filter { it.isSingles }.sortedBy { it.artist.lowercase() }
    }
    val totalSinglesTrackCount = remember(singlesAlbums) { singlesAlbums.sumOf { it.trackCount } }

    val filteredAlbums = remember(regularAlbums, offlineOnly, downloadedByAlbum) {
        if (!offlineOnly) regularAlbums else regularAlbums.filter { (downloadedByAlbum[it.id]?.size ?: 0) > 0 }
    }
    val filteredSingles = remember(singlesAlbums, offlineOnly, downloadedByAlbum) {
        if (!offlineOnly) singlesAlbums else singlesAlbums.filter { (downloadedByAlbum[it.id]?.size ?: 0) > 0 }
    }

    Scaffold(
        containerColor = ObsidianBg,
        floatingActionButton = {
            if (selectedTab == 3) {
                FloatingActionButton(
                    onClick = { showCreatePlaylist = true },
                    containerColor = EmeraldPrimary,
                    contentColor = ObsidianBg
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Create Playlist")
                }
            }
        }
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPad.calculateBottomPadding())
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Your Library", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    Text(
                        buildString {
                            append("${regularAlbums.size} albums")
                            if (totalSinglesTrackCount > 0) append(" • $totalSinglesTrackCount singles")
                            append(" • ${downloadedTracks.size} offline")
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenStats) {
                        Icon(Icons.Rounded.BarChart, contentDescription = "Listening Stats", tint = EmeraldBright)
                    }
                    if (selectedTab == 0 || selectedTab == 1) {
                        IconButton(onClick = { downloadManager.enqueueAllLibrary() }) {
                            Icon(Icons.Rounded.Download, contentDescription = "Download All", tint = EmeraldBright)
                        }
                        IconButton(onClick = { isGridView = !isGridView }) {
                            Icon(
                                if (isGridView) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = "Toggle Layout",
                                tint = TextSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = { scope.launch { repository.syncCatalog() } },
                        enabled = !isSyncing
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = EmeraldPrimary, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Sync Library", tint = TextSecondary)
                        }
                    }
                }
            }

            // Tab Chips + Offline Filter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Albums", "Singles", "Artists", "Playlists").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianCard,
                            labelColor = TextSecondary
                        )
                    )
                }
                if (selectedTab == 0 || selectedTab == 1) {
                    FilterChip(
                        selected = offlineOnly,
                        onClick = { offlineOnly = !offlineOnly },
                        label = { Text("Offline", fontSize = 11.sp) },
                        leadingIcon = {
                            Icon(Icons.Rounded.CloudOff, null, modifier = Modifier.size(14.dp))
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldPrimary,
                            selectedLabelColor = ObsidianBg,
                            selectedLeadingIconColor = ObsidianBg,
                            containerColor = ObsidianCard,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            when (selectedTab) {
                0 -> {
                    if (filteredAlbums.isEmpty()) {
                        EmptyLibraryHint(
                            title = if (offlineOnly) "No Offline Albums Yet" else "No Albums Found",
                            subtitle = if (offlineOnly) "Tap the download button on any album to listen offline." else "Pull or tap Refresh to sync your Trax Vault library."
                        )
                    } else if (isGridView) {
                        val gridSpacing = if (albumGridColumns >= 4) 8.dp else if (albumGridColumns == 3) 10.dp else 12.dp
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(albumGridColumns),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing + 2.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredAlbums, key = { it.id }) { album ->
                                AlbumGridCard(
                                    album = album,
                                    coverModel = repository.resolveAlbumCoverModel(album.id, album.coverUrl, localCoverByAlbum[album.id]),
                                    compact = albumGridColumns >= 3,
                                    onClick = { onOpenAlbum(album.id) }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredAlbums, key = { it.id }) { album ->
                                AlbumListRow(
                                    album = album,
                                    coverModel = repository.resolveAlbumCoverModel(album.id, album.coverUrl, localCoverByAlbum[album.id]),
                                    onClick = { onOpenAlbum(album.id) }
                                )
                            }
                        }
                    }
                }

                1 -> {
                    if (filteredSingles.isEmpty()) {
                        EmptyLibraryHint(
                            title = if (offlineOnly) "No Offline Singles Yet" else "No Singles Found",
                            subtitle = if (offlineOnly) "Download an artist's singles to listen offline." else "Singles organized by artist will appear here."
                        )
                    } else if (isGridView) {
                        val gridSpacing = if (albumGridColumns >= 4) 8.dp else if (albumGridColumns == 3) 10.dp else 12.dp
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(albumGridColumns),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                            verticalArrangement = Arrangement.spacedBy(gridSpacing + 2.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredSingles, key = { it.id }) { singlesAlbum ->
                                val matchingArtist = artists.firstOrNull { it.name.equals(singlesAlbum.artist, ignoreCase = true) }
                                val coverModel = repository.resolveArtistAvatarModel(
                                    artistName = singlesAlbum.artist,
                                    avatarUrl = matchingArtist?.avatarUrl,
                                    fallbackCoverUrl = singlesAlbum.coverUrl ?: matchingArtist?.coverUrl,
                                    fallbackAlbumIds = listOf(singlesAlbum.id)
                                )
                                SinglesGridCard(
                                    album = singlesAlbum,
                                    coverModel = coverModel,
                                    compact = albumGridColumns >= 3,
                                    onClick = { onOpenAlbum(singlesAlbum.id) }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredSingles, key = { it.id }) { singlesAlbum ->
                                val matchingArtist = artists.firstOrNull { it.name.equals(singlesAlbum.artist, ignoreCase = true) }
                                val coverModel = repository.resolveArtistAvatarModel(
                                    artistName = singlesAlbum.artist,
                                    avatarUrl = matchingArtist?.avatarUrl,
                                    fallbackCoverUrl = singlesAlbum.coverUrl ?: matchingArtist?.coverUrl,
                                    fallbackAlbumIds = listOf(singlesAlbum.id)
                                )
                                SinglesListRow(
                                    album = singlesAlbum,
                                    coverModel = coverModel,
                                    onClick = { onOpenAlbum(singlesAlbum.id) }
                                )
                            }
                        }
                    }
                }

                2 -> {
                    if (artists.isEmpty()) {
                        EmptyLibraryHint("No Artists", "Sync your library to browse artists.")
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(artists, key = { it.name }) { artist ->
                                val artistAlbumIds = remember(albums, artist.name) {
                                    albums.filter { it.artist.equals(artist.name, ignoreCase = true) }.map { it.id }
                                }
                                ArtistRow(
                                    artist = artist,
                                    avatarModel = repository.resolveArtistAvatarModel(
                                        artistName = artist.name,
                                        avatarUrl = artist.avatarUrl,
                                        fallbackCoverUrl = artist.coverUrl,
                                        fallbackAlbumIds = artistAlbumIds
                                    ),
                                    onClick = { onOpenArtist(artist.name) }
                                )
                            }
                        }
                    }
                }

                3 -> {
                    if (playlists.isEmpty()) {
                        EmptyLibraryHint("No Playlists Yet", "Tap + to create your first playlist.")
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(playlists, key = { it.id }) { pl ->
                                PlaylistRow(
                                    playlist = pl,
                                    coverModel = repository.resolveCoverModel(pl.coverUrl),
                                    onClick = { onOpenPlaylist(pl.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylist = false },
            onConfirm = { name, comment ->
                showCreatePlaylist = false
                scope.launch {
                    repository.createPlaylist(name, comment)
                }
            }
        )
    }
}

@Composable
private fun AlbumGridCard(
    album: AlbumEntity,
    coverModel: Any?,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (compact) 10.dp else 12.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(if (compact) 10.dp else 12.dp))
            .clickable(onClick = onClick)
            .padding(if (compact) 6.dp else 8.dp)
    ) {
        ArtworkImage(
            model = coverModel,
            contentDescription = album.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            cornerRadius = if (compact) 6.dp else 8.dp
        )
        Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
        Text(
            text = album.title,
            color = TextPrimary,
            fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (compact) album.artist else "${album.artist}${album.releaseYear?.let { " • $it" } ?: ""}",
            color = TextSecondary,
            fontSize = if (compact) 10.sp else 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AlbumListRow(
    album: AlbumEntity,
    coverModel: Any?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(
            model = coverModel,
            contentDescription = album.title,
            modifier = Modifier.size(54.dp),
            cornerRadius = 8.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(album.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${album.artist}${album.releaseYear?.let { " • $it" } ?: ""} • ${album.trackCount} tracks",
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArtistRow(artist: ArtistEntity, avatarModel: Any?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(
            model = avatarModel,
            contentDescription = artist.name,
            modifier = Modifier.size(50.dp),
            cornerRadius = 25.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(artist.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${artist.albumCount} albums • ${artist.songCount} songs", color = TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PlaylistRow(playlist: PlaylistEntity, coverModel: Any?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (coverModel != null) {
            ArtworkImage(
                model = coverModel,
                contentDescription = playlist.name,
                modifier = Modifier.size(54.dp),
                cornerRadius = 8.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(EmeraldDark.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.QueueMusic, null, tint = EmeraldBright)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(playlist.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${playlist.songCount} songs${playlist.comment?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""}",
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SinglesGridCard(
    album: AlbumEntity,
    coverModel: Any?,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (compact) 10.dp else 12.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(if (compact) 10.dp else 12.dp))
            .clickable(onClick = onClick)
            .padding(if (compact) 6.dp else 8.dp)
    ) {
        ArtworkImage(
            model = coverModel,
            contentDescription = "${album.artist} Singles",
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            cornerRadius = if (compact) 6.dp else 8.dp
        )
        Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
        Text(
            text = album.artist,
            color = TextPrimary,
            fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${album.trackCount} ${if (album.trackCount == 1) "single" else "singles"}",
            color = EmeraldBright,
            fontSize = if (compact) 10.sp else 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SinglesListRow(
    album: AlbumEntity,
    coverModel: Any?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(
            model = coverModel,
            contentDescription = "${album.artist} Singles",
            modifier = Modifier.size(54.dp),
            cornerRadius = 8.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(album.artist, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "Singles • ${album.trackCount} ${if (album.trackCount == 1) "song" else "songs"}",
                color = EmeraldBright,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmptyLibraryHint(title: String, subtitle: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = TextMuted, fontSize = 13.sp)
        }
    }
}
