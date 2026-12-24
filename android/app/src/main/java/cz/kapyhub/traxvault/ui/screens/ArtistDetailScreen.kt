package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.download.OfflineDownloadManager
import cz.kapyhub.traxvault.playback.PlayerController
import cz.kapyhub.traxvault.ui.components.AddToPlaylistSheet
import cz.kapyhub.traxvault.ui.components.ArtworkImage
import cz.kapyhub.traxvault.ui.components.CreatePlaylistDialog
import cz.kapyhub.traxvault.ui.components.TrackRowItem
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.EmeraldSurfaceTint
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun ArtistDetailScreen(
    artistName: String,
    repository: TraxRepository,
    playerController: PlayerController,
    downloadManager: OfflineDownloadManager,
    onBack: () -> Unit,
    onOpenAlbum: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val artist by repository.observeArtist(artistName).collectAsState(initial = null)
    val albums by repository.observeAlbumsByArtist(artistName).collectAsState(initial = emptyList())
    val regularAlbums = remember(albums) { albums.filter { !it.isSingles } }
    val singlesContainerIds = remember(albums) { albums.filter { it.isSingles }.map { it.id }.toSet() }
    val tracks by repository.observeTracksForArtist(artistName).collectAsState(initial = emptyList())
    val singleTracks = remember(tracks, singlesContainerIds) { tracks.filter { it.albumId in singlesContainerIds } }
    val playlists by repository.observePlaylists().collectAsState(initial = emptyList())
    val downloadedIdsList by repository.observeDownloadedTrackIds().collectAsState(initial = emptyList())
    val playerState by playerController.state.collectAsState()
    val dlState by downloadManager.state.collectAsState()
    val downloadedIds = remember(downloadedIdsList) { downloadedIdsList.toSet() }

    var addToPlaylistTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var showCreatePlaylistForTrack by remember { mutableStateOf<TrackEntity?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(EmeraldSurfaceTint, ObsidianBg)))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                    }
                    IconButton(onClick = { downloadManager.enqueueArtist(artistName) }) {
                        Icon(Icons.Rounded.Download, "Download Artist", tint = EmeraldBright)
                    }
                }
                ArtworkImage(
                    model = repository.resolveArtistAvatarModel(
                        artistName = artistName,
                        avatarUrl = artist?.avatarUrl,
                        fallbackCoverUrl = artist?.coverUrl,
                        fallbackAlbumIds = albums.map { it.id }
                    ),
                    contentDescription = artistName,
                    modifier = Modifier.size(130.dp),
                    cornerRadius = 65.dp
                )
                Spacer(Modifier.height(12.dp))
                Text(artistName, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text(
                    buildString {
                        append("${regularAlbums.size} ${if (regularAlbums.size == 1) "album" else "albums"}")
                        if (singleTracks.isNotEmpty()) {
                            append(" • ${singleTracks.size} ${if (singleTracks.size == 1) "single" else "singles"}")
                        }
                        append(" • ${tracks.size} songs")
                    },
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { playerController.playTracks(tracks, 0) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = ObsidianBg)
                        Spacer(Modifier.width(4.dp))
                        Text("Play All", color = ObsidianBg, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { playerController.playTracks(tracks, 0, shuffle = true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Shuffle, null, tint = EmeraldBright)
                        Spacer(Modifier.width(4.dp))
                        Text("Shuffle", color = TextPrimary)
                    }
                }
            }
        }

        if (regularAlbums.isNotEmpty()) {
            item {
                Text(
                    "Albums",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(regularAlbums, key = { it.id }) { album ->
                        Column(
                            modifier = Modifier
                                .width(130.dp)
                                .clickable { onOpenAlbum(album.id) }
                        ) {
                            ArtworkImage(
                                model = repository.resolveAlbumCoverModel(album.id, album.coverUrl),
                                contentDescription = album.title,
                                modifier = Modifier.size(130.dp),
                                cornerRadius = 10.dp
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(album.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            album.releaseYear?.let {
                                Text("$it", color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        if (singleTracks.isNotEmpty()) {
            item {
                Text(
                    "Singles",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            itemsIndexed(singleTracks, key = { _, t -> "single_${t.id}" }) { idx, track ->
                TrackRowItem(
                    track = track,
                    coverModel = repository.resolveCoverModel(track.albumCoverUrl),
                    isCurrent = playerState.currentTrack?.id == track.id,
                    isDownloaded = track.id in downloadedIds,
                    isQueuedForDownload = track.id in dlState.queuedTrackIds,
                    onClick = { playerController.playTracks(singleTracks, idx) },
                    onPlayNext = { playerController.playNext(track) },
                    onAddToQueue = { playerController.addToQueue(track) },
                    onAddToPlaylist = { addToPlaylistTrack = track },
                    onDownloadOrDelete = {
                        if (track.id in downloadedIds) downloadManager.deleteTrackDownload(track.id)
                        else downloadManager.enqueueTracks(listOf(track))
                    }
                )
            }
            item { Spacer(Modifier.height(12.dp)) }
        }

        item {
            Text(
                "All Tracks",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
            TrackRowItem(
                track = track,
                indexLabel = "${idx + 1}",
                isCurrent = playerState.currentTrack?.id == track.id,
                isDownloaded = track.id in downloadedIds,
                isQueuedForDownload = track.id in dlState.queuedTrackIds,
                onClick = { playerController.playTracks(tracks, idx) },
                onPlayNext = { playerController.playNext(track) },
                onAddToQueue = { playerController.addToQueue(track) },
                onAddToPlaylist = { addToPlaylistTrack = track },
                onDownloadOrDelete = {
                    if (track.id in downloadedIds) downloadManager.deleteTrackDownload(track.id)
                    else downloadManager.enqueueTracks(listOf(track))
                }
            )
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    addToPlaylistTrack?.let { tr ->
        AddToPlaylistSheet(
            track = tr,
            playlists = playlists,
            onDismiss = { addToPlaylistTrack = null },
            onSelectPlaylist = { pl ->
                addToPlaylistTrack = null
                scope.launch { repository.addTrackToPlaylist(pl.id, tr.id) }
            },
            onCreateNew = {
                showCreatePlaylistForTrack = tr
                addToPlaylistTrack = null
            }
        )
    }

    showCreatePlaylistForTrack?.let { tr ->
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistForTrack = null },
            onConfirm = { name, comment ->
                showCreatePlaylistForTrack = null
                scope.launch { repository.createPlaylist(name, comment, listOf(tr.id)) }
            }
        )
    }
}
