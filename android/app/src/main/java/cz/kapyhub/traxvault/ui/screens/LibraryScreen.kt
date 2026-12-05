package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
    onOpenPlaylist: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val albums by repository.observeAlbums().collectAsState(initial = emptyList())
    val artists by repository.observeArtists().collectAsState(initial = emptyList())
    val playlists by repository.observePlaylists().collectAsState(initial = emptyList())
    val downloadedTracks by repository.observeDownloadedTracks().collectAsState(initial = emptyList())
    val albumGridColumns by repository.prefs.albumGridColumns.collectAsState()
    val isSyncing by repository.isSyncing.collectAsState()
    val dlState by downloadManager.state.collectAsState()

    val downloadedByAlbum = remember(downloadedTracks) {
        downloadedTracks.groupBy { it.albumId }
    }
    val localCoverByAlbum = remember(downloadedTracks) {
        downloadedTracks.mapNotNull { dt -> dt.localCoverPath?.let { dt.albumId to it } }.toMap()
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Albums, 1=Artists, 2=Playlists
    var isGridView by remember { mutableStateOf(true) }
    var offlineOnly by remember { mutableStateOf(false) }
    var showCreatePlaylist by remember { mutableStateOf(false) }

    val filteredAlbums = remember(albums, offlineOnly, downloadedByAlbum) {
        if (!offlineOnly) albums else albums.filter { (downloadedByAlbum[it.id]?.size ?: 0) > 0 }
    }

    Scaffold(
        containerColor = ObsidianBg,
        floatingActionButton = {
            if (selectedTab == 2) {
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
                        "${albums.size} albums • ${downloadedTracks.size} offline tracks",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selectedTab == 0) {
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
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Albums", "Artists", "Playlists").forEachIndexed { idx, label ->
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
                Spacer(Modifier.weight(1f))
                if (selectedTab == 0) {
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
                                val dlCount = downloadedByAlbum[album.id]?.size ?: 0
                                val isComplete = album.trackCount > 0 && dlCount >= album.trackCount
                                val isQueued = dlState.activeItem?.track?.albumId == album.id ||
                                    dlState.pending.any { it.track.albumId == album.id }
                                AlbumGridCard(
                                    album = album,
                                    coverModel = repository.resolveCoverModel(album.coverUrl, localCoverByAlbum[album.id]),
                                    isDownloaded = isComplete,
                                    isQueued = isQueued,
                                    compact = albumGridColumns >= 3,
                                    onClick = { onOpenAlbum(album.id) },
                                    onDownloadClick = {
                                        if (isComplete) downloadManager.deleteAlbumDownloads(album.id)
                                        else downloadManager.enqueueAlbum(album.id)
                                    }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredAlbums, key = { it.id }) { album ->
                                val dlCount = downloadedByAlbum[album.id]?.size ?: 0
                                val isComplete = album.trackCount > 0 && dlCount >= album.trackCount
                                val isQueued = dlState.activeItem?.track?.albumId == album.id ||
                                    dlState.pending.any { it.track.albumId == album.id }
                                AlbumListRow(
                                    album = album,
                                    coverModel = repository.resolveCoverModel(album.coverUrl, localCoverByAlbum[album.id]),
                                    isDownloaded = isComplete,
                                    isQueued = isQueued,
                                    onClick = { onOpenAlbum(album.id) },
                                    onDownloadClick = {
                                        if (isComplete) downloadManager.deleteAlbumDownloads(album.id)
                                        else downloadManager.enqueueAlbum(album.id)
                                    }
                                )
                            }
                        }
                    }
                }

                1 -> {
                    if (artists.isEmpty()) {
                        EmptyLibraryHint("No Artists", "Sync your library to browse artists.")
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(artists, key = { it.name }) { artist ->
                                ArtistRow(
                                    artist = artist,
                                    avatarModel = repository.resolveCoverModel(artist.avatarUrl ?: artist.coverUrl),
                                    onClick = { onOpenArtist(artist.name) }
                                )
                            }
                        }
                    }
                }

                2 -> {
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
    isDownloaded: Boolean,
    isQueued: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit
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
        Box(modifier = Modifier.fillMaxWidth()) {
            ArtworkImage(
                model = coverModel,
                contentDescription = album.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = if (compact) 6.dp else 8.dp
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(if (compact) 4.dp else 6.dp)
                    .size(if (compact) 24.dp else 30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = onDownloadClick),
                contentAlignment = Alignment.Center
            ) {
                val iconSize = if (compact) 13.dp else 17.dp
                when {
                    isQueued -> CircularProgressIndicator(modifier = Modifier.size(iconSize), color = AmberAccent, strokeWidth = 2.dp)
                    isDownloaded -> Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = EmeraldBright, modifier = Modifier.size(iconSize))
                    else -> Icon(Icons.Rounded.Download, "Download", tint = TextPrimary, modifier = Modifier.size(iconSize))
                }
            }
        }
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
    isDownloaded: Boolean,
    isQueued: Boolean,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit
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
        IconButton(onClick = onDownloadClick) {
            when {
                isQueued -> CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AmberAccent, strokeWidth = 2.dp)
                isDownloaded -> Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = EmeraldBright)
                else -> Icon(Icons.Rounded.Download, "Download", tint = TextSecondary)
            }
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
private fun EmptyLibraryHint(title: String, subtitle: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = TextMuted, fontSize = 13.sp)
        }
    }
}
