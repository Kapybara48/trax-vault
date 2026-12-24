package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(
    repository: TraxRepository,
    playerController: PlayerController,
    downloadManager: OfflineDownloadManager,
    onOpenAlbum: (Int) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()

    val albums by remember(trimmed) {
        if (trimmed.isEmpty()) flowOf(emptyList()) else repository.searchAlbums(trimmed)
    }.collectAsState(initial = emptyList())

    val tracks by remember(trimmed) {
        if (trimmed.isEmpty()) flowOf(emptyList()) else repository.searchTracks(trimmed)
    }.collectAsState(initial = emptyList())

    val artists by remember(trimmed) {
        if (trimmed.isEmpty()) flowOf(emptyList()) else repository.searchArtists(trimmed)
    }.collectAsState(initial = emptyList())

    val playlists by remember(trimmed) {
        if (trimmed.isEmpty()) flowOf(emptyList()) else repository.searchPlaylists(trimmed)
    }.collectAsState(initial = emptyList())

    val allPlaylists by repository.observePlaylists().collectAsState(initial = emptyList())
    val downloadedIdsList by repository.observeDownloadedTrackIds().collectAsState(initial = emptyList())
    val downloadedIds = remember(downloadedIdsList) { downloadedIdsList.toSet() }
    val playerState by playerController.state.collectAsState()
    val dlState by downloadManager.state.collectAsState()

    var addToPlaylistTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var createPlaylistForTrack by remember { mutableStateOf<TrackEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Search", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Songs, albums, artists, playlists...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = EmeraldBright) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, "Clear", tint = TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (trimmed.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Instant Offline-Ready Search", color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text("Searches your entire synced library locally.", color = TextMuted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (artists.isNotEmpty()) {
                    item { SectionLabel("Artists") }
                    items(artists.take(5), key = { "art_${it.name}" }) { artist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenArtist(artist.name) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                model = repository.resolveArtistAvatarModel(
                                    artistName = artist.name,
                                    avatarUrl = artist.avatarUrl,
                                    fallbackCoverUrl = artist.coverUrl
                                ),
                                contentDescription = artist.name,
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 22.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(artist.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("${artist.albumCount} albums • ${artist.songCount} songs", color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }

                val regularMatchedAlbums = albums.filter { !it.isSingles }
                if (regularMatchedAlbums.isNotEmpty()) {
                    item { SectionLabel("Albums") }
                    items(regularMatchedAlbums.take(8), key = { "alb_${it.id}" }) { album ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenAlbum(album.id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                model = repository.resolveAlbumCoverModel(album.id, album.coverUrl),
                                contentDescription = album.title,
                                modifier = Modifier.size(48.dp),
                                cornerRadius = 8.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(album.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(album.artist, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                if (playlists.isNotEmpty()) {
                    item { SectionLabel("Playlists") }
                    items(playlists.take(5), key = { "pl_${it.id}" }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPlaylist(pl.id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                model = repository.resolveCoverModel(pl.coverUrl),
                                contentDescription = pl.name,
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 8.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(pl.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("${pl.songCount} songs", color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }

                if (tracks.isNotEmpty()) {
                    item { SectionLabel("Tracks") }
                    itemsIndexed(tracks, key = { _, t -> "tr_${t.id}" }) { idx, track ->
                        TrackRowItem(
                            track = track,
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
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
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
            onCreateNew = {
                createPlaylistForTrack = tr
                addToPlaylistTrack = null
            }
        )
    }

    createPlaylistForTrack?.let { tr ->
        CreatePlaylistDialog(
            onDismiss = { createPlaylistForTrack = null },
            onConfirm = { name, comment ->
                createPlaylistForTrack = null
                scope.launch { repository.createPlaylist(name, comment, listOf(tr.id)) }
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = EmeraldBright,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
