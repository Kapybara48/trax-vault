package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.download.OfflineDownloadManager
import cz.kapyhub.traxvault.playback.PlayerController
import cz.kapyhub.traxvault.ui.components.AddToPlaylistSheet
import cz.kapyhub.traxvault.ui.components.ArtworkImage
import cz.kapyhub.traxvault.ui.components.ConfirmDeleteDialog
import cz.kapyhub.traxvault.ui.components.CreatePlaylistDialog
import cz.kapyhub.traxvault.ui.components.TrackRowItem
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.EmeraldSurfaceTint
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun AlbumDetailScreen(
    albumId: Int,
    repository: TraxRepository,
    playerController: PlayerController,
    downloadManager: OfflineDownloadManager,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val album by repository.observeAlbum(albumId).collectAsState(initial = null)
    val tracks by repository.observeTracksForAlbum(albumId).collectAsState(initial = emptyList())
    val playlists by repository.observePlaylists().collectAsState(initial = emptyList())
    val downloadedTracks by repository.observeDownloadedTracks().collectAsState(initial = emptyList())
    val playerState by playerController.state.collectAsState()
    val dlState by downloadManager.state.collectAsState()

    val downloadedIds = remember(downloadedTracks) { downloadedTracks.map { it.trackId }.toSet() }
    val localCover = remember(downloadedTracks, albumId) {
        downloadedTracks.firstOrNull { it.albumId == albumId && !it.localCoverPath.isNullOrBlank() }?.localCoverPath
    }
    val allDownloaded = tracks.isNotEmpty() && tracks.all { it.id in downloadedIds }
    val isSinglesAlbum = album?.isSingles == true
    val discGroups = remember(tracks) {
        tracks.groupBy { it.discNumber.coerceAtLeast(1) }.toSortedMap()
    }
    val hasMultipleDiscs = !isSinglesAlbum && discGroups.size > 1
    val globalIndexByTrackId = remember(tracks) {
        tracks.mapIndexed { idx, t -> t.id to idx }.toMap()
    }

    var addToPlaylistTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var showCreatePlaylistForTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var showConfirmDeleteAlbum by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(EmeraldSurfaceTint, ObsidianBg)
                        )
                    )
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                        }
                        IconButton(onClick = {
                            if (allDownloaded) showConfirmDeleteAlbum = true
                            else downloadManager.enqueueAlbum(albumId)
                        }) {
                            Icon(
                                if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                contentDescription = if (allDownloaded) "Delete Offline Album" else "Download Album",
                                tint = if (allDownloaded) EmeraldBright else TextPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    ArtworkImage(
                        model = repository.resolveAlbumCoverModel(albumId, album?.coverUrl, localCover),
                        contentDescription = album?.title,
                        modifier = Modifier.size(210.dp),
                        cornerRadius = 16.dp
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = if (isSinglesAlbum) "${album?.artist ?: "Artist"} — Singles" else (album?.title ?: "Loading..."),
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isSinglesAlbum) {
                            "${tracks.size} ${if (tracks.size == 1) "single" else "singles"}"
                        } else {
                            "${album?.artist ?: ""}${album?.releaseYear?.let { " • $it" } ?: ""} • ${tracks.size} tracks"
                        },
                        color = TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { playerController.playTracks(tracks, 0) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = ObsidianBg)
                            Spacer(Modifier.width(4.dp))
                            Text("Play", color = ObsidianBg, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { playerController.playTracks(tracks, 0, shuffle = true) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = EmeraldBright)
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (hasMultipleDiscs) {
            discGroups.forEach { (discNum, discTracks) ->
                item(key = "disc_header_$discNum") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .padding(top = if (discNum == discGroups.firstKey()) 4.dp else 14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianCard)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                tint = EmeraldBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Disc $discNum",
                                color = EmeraldBright,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${discTracks.size} ${if (discTracks.size == 1) "track" else "tracks"}",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        HorizontalDivider(color = ObsidianBorder)
                    }
                }
                itemsIndexed(discTracks, key = { _, t -> t.id }) { _, track ->
                    val globalIdx = globalIndexByTrackId[track.id] ?: 0
                    TrackRowItem(
                        track = track,
                        indexLabel = "${track.trackNumber}",
                        isCurrent = playerState.currentTrack?.id == track.id,
                        isDownloaded = track.id in downloadedIds,
                        isQueuedForDownload = track.id in dlState.queuedTrackIds,
                        onClick = { playerController.playTracks(tracks, globalIdx) },
                        onPlayNext = { playerController.playNext(track) },
                        onAddToQueue = { playerController.addToQueue(track) },
                        onAddToPlaylist = { addToPlaylistTrack = track },
                        onDownloadOrDelete = {
                            if (track.id in downloadedIds) downloadManager.deleteTrackDownload(track.id)
                            else downloadManager.enqueueTracks(listOf(track))
                        }
                    )
                }
            }
        } else {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                TrackRowItem(
                    track = track,
                    indexLabel = if (isSinglesAlbum) null else "${track.trackNumber}",
                    coverModel = if (isSinglesAlbum) repository.resolveCoverModel(track.albumCoverUrl) else null,
                    isCurrent = playerState.currentTrack?.id == track.id,
                    isDownloaded = track.id in downloadedIds,
                    isQueuedForDownload = track.id in dlState.queuedTrackIds,
                    onClick = { playerController.playTracks(tracks, index) },
                    onPlayNext = { playerController.playNext(track) },
                    onAddToQueue = { playerController.addToQueue(track) },
                    onAddToPlaylist = { addToPlaylistTrack = track },
                    onDownloadOrDelete = {
                        if (track.id in downloadedIds) downloadManager.deleteTrackDownload(track.id)
                        else downloadManager.enqueueTracks(listOf(track))
                    }
                )
            }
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

    if (showConfirmDeleteAlbum) {
        ConfirmDeleteDialog(
            title = "Delete Offline Album?",
            message = "Do you really want to delete the downloaded tracks for \"${album?.title ?: "this album"}\" from this device?",
            onDismiss = { showConfirmDeleteAlbum = false },
            onConfirm = {
                showConfirmDeleteAlbum = false
                downloadManager.deleteAlbumDownloads(albumId)
            }
        )
    }
}
