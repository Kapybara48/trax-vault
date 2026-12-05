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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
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
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.EmeraldSurfaceTint
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianSurface
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun PlaylistDetailScreen(
    playlistId: Int,
    repository: TraxRepository,
    playerController: PlayerController,
    downloadManager: OfflineDownloadManager,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val playlist by repository.observePlaylist(playlistId).collectAsState(initial = null)
    val tracks by repository.observeTracksForPlaylist(playlistId).collectAsState(initial = emptyList())
    val allPlaylists by repository.observePlaylists().collectAsState(initial = emptyList())
    val downloadedIdsList by repository.observeDownloadedTrackIds().collectAsState(initial = emptyList())
    val playerState by playerController.state.collectAsState()
    val dlState by downloadManager.state.collectAsState()
    val downloadedIds = remember(downloadedIdsList) { downloadedIdsList.toSet() }

    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isReorderMode by remember { mutableStateOf(false) }
    var addToPlaylistTrack by remember { mutableStateOf<TrackEntity?>(null) }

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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                    }
                    Row {
                        IconButton(onClick = { downloadManager.enqueuePlaylist(playlistId) }) {
                            Icon(Icons.Rounded.Download, "Download Playlist", tint = EmeraldBright)
                        }
                        IconButton(onClick = { showEditDialog = true }) {
                            Icon(Icons.Rounded.Edit, "Edit Playlist", tint = TextPrimary)
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Rounded.Delete, "Delete Playlist", tint = RoseError)
                        }
                    }
                }

                val coverUrl = playlist?.coverUrl ?: tracks.firstOrNull()?.albumCoverUrl
                if (coverUrl != null) {
                    ArtworkImage(
                        model = repository.resolveCoverModel(coverUrl),
                        contentDescription = playlist?.name,
                        modifier = Modifier.size(160.dp),
                        cornerRadius = 16.dp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(160.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(EmeraldDark.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = EmeraldBright, modifier = Modifier.size(64.dp))
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(playlist?.name ?: "Playlist", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                playlist?.comment?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = TextSecondary, fontSize = 13.sp)
                }
                Text("${tracks.size} songs", color = TextSecondary, fontSize = 12.sp)

                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text("Shuffle", color = TextPrimary)
                    }
                }

                if (tracks.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { isReorderMode = !isReorderMode }) {
                        Text(
                            if (isReorderMode) "Done Reordering" else "Reorder Tracks",
                            color = EmeraldBright,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isReorderMode) {
                    Column {
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    val ids = tracks.map { it.id }.toMutableList()
                                    val moved = ids.removeAt(index)
                                    ids.add(index - 1, moved)
                                    scope.launch { repository.reorderPlaylistTracks(playlistId, ids) }
                                }
                            },
                            enabled = index > 0,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, "Move Up", tint = EmeraldBright, modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = {
                                if (index < tracks.lastIndex) {
                                    val ids = tracks.map { it.id }.toMutableList()
                                    val moved = ids.removeAt(index)
                                    ids.add(index + 1, moved)
                                    scope.launch { repository.reorderPlaylistTracks(playlistId, ids) }
                                }
                            },
                            enabled = index < tracks.lastIndex,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, "Move Down", tint = EmeraldBright, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    TrackRowItem(
                        track = track,
                        indexLabel = "${index + 1}",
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
                        },
                        extraMenuActionLabel = "Remove from Playlist",
                        onExtraMenuAction = {
                            scope.launch { repository.removeTrackFromPlaylist(playlistId, index) }
                        }
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showEditDialog && playlist != null) {
        CreatePlaylistDialog(
            initialName = playlist!!.name,
            initialComment = playlist!!.comment ?: "",
            title = "Edit Playlist",
            confirmLabel = "Save",
            onDismiss = { showEditDialog = false },
            onConfirm = { name, comment ->
                showEditDialog = false
                scope.launch { repository.updatePlaylistInfo(playlistId, name, comment) }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = ObsidianSurface,
            title = { Text("Delete Playlist?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("This removes \"${playlist?.name}\" from Trax Vault. Audio files are not deleted.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            repository.deletePlaylist(playlistId)
                            onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError)
                ) {
                    Text("Delete", color = TextPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    addToPlaylistTrack?.let { tr ->
        AddToPlaylistSheet(
            track = tr,
            playlists = allPlaylists,
            onDismiss = { addToPlaylistTrack = null },
            onSelectPlaylist = { pl ->
                addToPlaylistTrack = null
                scope.launch { repository.addTrackToPlaylist(pl.id, tr.id) }
            },
            onCreateNew = { addToPlaylistTrack = null }
        )
    }
}
