package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import cz.kapyhub.traxvault.data.remote.UserStatsResponse
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.playback.PlayerController
import cz.kapyhub.traxvault.ui.components.ArtworkImage
import cz.kapyhub.traxvault.ui.theme.AmberAccent
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private fun formatListenMs(ms: Long): String {
    if (ms < 1000L) return "0m"
    val totalSec = ms / 1000L
    val days = totalSec / 86400L
    val hours = (totalSec % 86400L) / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return when {
        days > 0 -> "${days}d ${hours}h ${mins}m"
        hours > 0 -> "${hours}h ${mins}m"
        mins > 0 -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}

@Composable
fun StatsScreen(
    repository: TraxRepository,
    playerController: PlayerController,
    onBack: () -> Unit,
    onOpenAlbum: (Int) -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val ranges = listOf("today" to "Today", "7d" to "7D", "30d" to "30D", "year" to "Year", "all" to "All")
    var selectedRange by remember { mutableStateOf("30d") }
    var songQuery by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var stats by remember { mutableStateOf<UserStatsResponse?>(null) }

    fun loadStats() {
        scope.launch {
            loading = true
            error = null
            repository.fetchUserStats(selectedRange, songQuery.takeIf { it.isNotBlank() })
                .onSuccess { stats = it }
                .onFailure { error = it.message ?: "Unable to load stats (offline?)" }
            loading = false
        }
    }

    LaunchedEffect(selectedRange) {
        loadStats()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Icon(Icons.Rounded.BarChart, null, tint = EmeraldBright, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Listening Stats",
                color = TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { loadStats() }, enabled = !loading) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = EmeraldPrimary, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, "Refresh", tint = TextSecondary)
                }
            }
        }

        // Range Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ranges.forEach { (key, label) ->
                FilterChip(
                    selected = selectedRange == key,
                    onClick = { selectedRange = key },
                    label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldDark,
                        selectedLabelColor = EmeraldBright,
                        containerColor = ObsidianCard,
                        labelColor = TextSecondary
                    )
                )
            }
        }

        if (error != null && stats == null) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(error!!, color = RoseError, fontSize = 13.sp)
            }
        } else if (stats == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = EmeraldPrimary)
            }
        } else {
            val st = stats!!
            val fidelityTotal = (st.fidelity.hiResMs + st.fidelity.losslessMs + st.fidelity.lossyMs).coerceAtLeast(1L)
            val hiResPct = ((st.fidelity.hiResMs * 100L) / fidelityTotal).toInt()
            val losslessPct = ((st.fidelity.losslessMs * 100L) / fidelityTotal).toInt()
            val lossyPct = (100 - hiResPct - losslessPct).coerceAtLeast(0)

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Hero KPIs
                item {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        StatKpiCard(
                            title = "Time Listened",
                            value = formatListenMs(st.overview.totalListenedMs),
                            subtitle = "Avg ${formatListenMs(st.overview.dailyAvgMs)}/day",
                            modifier = Modifier.weight(1f)
                        )
                        StatKpiCard(
                            title = "Tracks Played",
                            value = "${st.overview.totalPlays}",
                            subtitle = "${st.overview.uniqueTracks} unique songs",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        StatKpiCard(
                            title = "Streak",
                            value = "${st.overview.currentStreakDays}d",
                            subtitle = "Best: ${st.overview.longestStreakDays}d",
                            valueColor = AmberAccent,
                            modifier = Modifier.weight(1f)
                        )
                        StatKpiCard(
                            title = "Listener Style",
                            value = st.overview.listenerPersona,
                            subtitle = "${st.overview.completionRate}% completed",
                            valueColor = EmeraldBright,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Fidelity Card
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Audio Fidelity", color = EmeraldBright, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Hi-Res: $hiResPct%", color = AmberAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Lossless: $losslessPct%", color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Lossy: $lossyPct%", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Specific Song Search + Top Songs
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Top Songs & Song Lookup", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = songQuery,
                            onValueChange = {
                                songQuery = it
                                loadStats()
                            },
                            placeholder = { Text("Search any specific song...", color = TextMuted, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                itemsIndexed(st.topSongs.take(25), key = { idx, s -> "song_${s.trackId}_$idx" }) { idx, song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                scope.launch {
                                    val albumTracks = repository.getTracksForAlbumSync(song.albumId)
                                    val targetIdx = albumTracks.indexOfFirst { it.id == song.trackId }.coerceAtLeast(0)
                                    if (albumTracks.isNotEmpty()) {
                                        playerController.playTracks(albumTracks, targetIdx)
                                    }
                                }
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${idx + 1}",
                            color = TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(24.dp)
                        )
                        ArtworkImage(
                            model = repository.resolveAlbumCoverModel(song.albumId, song.coverUrl),
                            contentDescription = song.title,
                            modifier = Modifier.size(42.dp),
                            cornerRadius = 8.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatListenMs(song.listenedMs), color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("${song.playCount} plays", color = TextMuted, fontSize = 10.sp)
                        }
                    }
                }

                // Top Artists
                if (st.topArtists.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text("Top Artists", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    itemsIndexed(st.topArtists.take(10), key = { idx, a -> "art_${a.artist}_$idx" }) { idx, artist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                                .clickable { onOpenArtist(artist.artist) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${idx + 1}", color = TextMuted, fontSize = 12.sp, modifier = Modifier.width(24.dp))
                            ArtworkImage(
                                model = repository.resolveArtistAvatarModel(artist.artist, artist.avatarUrl, artist.fallbackCoverUrl),
                                contentDescription = artist.artist,
                                modifier = Modifier.size(40.dp),
                                cornerRadius = 20.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(artist.artist, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${artist.playCount} plays • ${artist.uniqueTracks} tracks", color = TextSecondary, fontSize = 11.sp)
                            }
                            Text(formatListenMs(artist.listenedMs), color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Top Albums
                if (st.topAlbums.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text("Top Albums", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    itemsIndexed(st.topAlbums.take(10), key = { idx, a -> "alb_${a.albumId}_$idx" }) { idx, alb ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                                .clickable { onOpenAlbum(alb.albumId) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${idx + 1}", color = TextMuted, fontSize = 12.sp, modifier = Modifier.width(24.dp))
                            ArtworkImage(
                                model = repository.resolveAlbumCoverModel(alb.albumId, alb.coverUrl),
                                contentDescription = alb.title,
                                modifier = Modifier.size(42.dp),
                                cornerRadius = 8.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(alb.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${alb.artist} • ${alb.playCount} plays", color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(formatListenMs(alb.listenedMs), color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun StatKpiCard(
    title: String,
    value: String,
    subtitle: String,
    valueColor: Color = TextPrimary,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text(title, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
