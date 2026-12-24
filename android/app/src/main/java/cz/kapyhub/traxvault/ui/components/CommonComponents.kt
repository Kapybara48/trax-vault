package cz.kapyhub.traxvault.ui.components

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import cz.kapyhub.traxvault.data.local.PlaylistEntity
import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.download.DownloadQueueState
import cz.kapyhub.traxvault.playback.PlayerUiState
import cz.kapyhub.traxvault.ui.theme.AmberAccent
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.EmeraldSurfaceTint
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.ObsidianSurface
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}

@Composable
fun ArtworkImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(ObsidianCard),
        contentAlignment = Alignment.Center
    ) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                error = {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(24.dp)
                    )
                },
                loading = {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = TextMuted.copy(alpha = 0.5f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun MiniPlayerBar(
    state: PlayerUiState,
    coverModel: Any?,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = state.currentTrack ?: return
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onExpand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                model = coverModel,
                contentDescription = track.title,
                modifier = Modifier.size(44.dp),
                cornerRadius = 8.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.isPlayingOfflineFile) {
                        Text(
                            text = "OFFLINE • ",
                            color = EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = track.displayArtist,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (state.isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .size(22.dp),
                    color = EmeraldPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = TextPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            IconButton(onClick = onSkipNext) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = TextPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = EmeraldPrimary,
            trackColor = ObsidianBorder
        )
    }
}

@Composable
fun DownloadProgressPill(
    state: DownloadQueueState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isDownloading && !state.isOptimizing && state.failed.isEmpty()) return
    val pct = (state.activeProgress * 100).toInt()
    val isActive = state.isDownloading || state.isOptimizing
    val label = when {
        state.isDownloading -> {
            val currentTitle = state.activeItem?.track?.title ?: "Downloading..."
            "Downloading (${state.completedInBatch + 1}/${state.totalInBatch.coerceAtLeast(1)} • $pct%) • $currentTitle"
        }
        state.isOptimizing -> state.optimizingStatus ?: "Optimizing offline storage..."
        else -> "${state.failed.size} download(s) failed • Tap to retry"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) EmeraldDark else Color(0xFF4C0519))
            .border(
                1.dp,
                if (isActive) EmeraldPrimary.copy(alpha = 0.5f) else RoseError.copy(alpha = 0.5f),
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isActive) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = EmeraldBright,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = RoseError,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsManagerSheet(
    state: DownloadQueueState,
    totalDownloadedCount: Int,
    totalDownloadedBytes: Long,
    onDismiss: () -> Unit,
    onRetryFailed: () -> Unit,
    onCancelAll: () -> Unit,
    onClearAll: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Offline Downloads", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "$totalDownloadedCount tracks saved • ${formatBytes(totalDownloadedBytes)}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Spacer(Modifier.height(12.dp))

            if (state.isDownloading && state.activeItem != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianCard)
                        .border(1.dp, EmeraldPrimary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        "Downloading (${state.completedInBatch + 1}/${state.totalInBatch.coerceAtLeast(1)})",
                        color = EmeraldBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        state.activeItem.track.title,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        state.activeItem.track.displayArtist,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.activeProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = EmeraldPrimary,
                        trackColor = ObsidianBorder
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onCancelAll) {
                            Text("Cancel Queue", color = RoseError, fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (state.pending.isNotEmpty()) {
                Text(
                    "Up Next in Queue (${state.pending.size})",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                LazyColumn(modifier = Modifier.height(140.dp)) {
                    items(state.pending.take(25)) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Download, null, tint = AmberAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${item.track.title} — ${item.track.displayArtist}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (state.failed.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Failed (${state.failed.size})", color = RoseError, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onRetryFailed) {
                        Icon(Icons.Rounded.Refresh, null, tint = EmeraldBright, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry All", color = EmeraldBright, fontSize = 12.sp)
                    }
                }
                state.failed.take(5).forEach { fail ->
                    Text(
                        "• ${fail.track.title}: ${fail.error ?: "Error"}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            if (totalDownloadedCount > 0) {
                var showConfirmClearAll by remember { mutableStateOf(false) }
                HorizontalDivider(color = ObsidianBorder)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showConfirmClearAll = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseError)
                ) {
                    Text("Delete All Offline Music (${formatBytes(totalDownloadedBytes)})")
                }
                if (showConfirmClearAll) {
                    ConfirmDeleteDialog(
                        title = "Delete All Offline Music?",
                        message = "Do you really want to delete all $totalDownloadedCount downloaded tracks (${formatBytes(totalDownloadedBytes)}) from this device?",
                        onDismiss = { showConfirmClearAll = false },
                        onConfirm = {
                            showConfirmClearAll = false
                            onClearAll()
                        }
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun ConfirmDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = "Delete",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(message, color = TextSecondary, fontSize = 14.sp) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = RoseError)
            ) {
                Text(confirmLabel, color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
fun TrackRowItem(
    track: TrackEntity,
    indexLabel: String? = null,
    coverModel: Any? = null,
    isCurrent: Boolean,
    isDownloaded: Boolean,
    isQueuedForDownload: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOrDelete: () -> Unit,
    extraMenuActionLabel: String? = null,
    onExtraMenuAction: (() -> Unit)? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showConfirmDeleteDownload by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = with(density) { 72.dp.toPx() }
    val maxSwipePx = with(density) { 140.dp.toPx() }
    var isDragging by remember(track.id) { mutableStateOf(false) }
    var rawOffsetX by remember(track.id) { mutableFloatStateOf(0f) }
    var hapticFired by remember(track.id) { mutableStateOf(false) }

    val displayOffsetX by animateFloatAsState(
        targetValue = if (isDragging) rawOffsetX else 0f,
        animationSpec = tween(durationMillis = if (isDragging) 0 else 200),
        label = "trackSwipeOffset"
    )

    DisposableEffect(track.id) {
        onDispose {
            isDragging = false
            rawOffsetX = 0f
            hapticFired = false
        }
    }

    val pastThreshold = displayOffsetX >= thresholdPx

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        rawOffsetX = 0f
                        hapticFired = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        val next = (rawOffsetX + dragAmount).coerceIn(0f, maxSwipePx)
                        if (next > 0f || rawOffsetX > 0f) {
                            change.consume()
                            rawOffsetX = next
                            if (next >= thresholdPx && !hapticFired) {
                                hapticFired = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            } else if (next < thresholdPx * 0.85f) {
                                hapticFired = false
                            }
                        }
                    },
                    onDragEnd = {
                        val shouldQueue = rawOffsetX >= thresholdPx
                        isDragging = false
                        rawOffsetX = 0f
                        hapticFired = false
                        if (shouldQueue) {
                            onAddToQueue()
                            Toast.makeText(context, "Added to queue: ${track.title}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        rawOffsetX = 0f
                        hapticFired = false
                    }
                )
            }
    ) {
        // Revealed background when swiping right to add to queue
        if (displayOffsetX > 2f) {
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (pastThreshold) EmeraldPrimary else EmeraldDark)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.QueueMusic,
                    contentDescription = "Add to Queue",
                    tint = if (pastThreshold) ObsidianBg else EmeraldBright,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Add to Queue",
                    color = if (pastThreshold) ObsidianBg else EmeraldBright,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(displayOffsetX.roundToInt(), 0) }
                .background(if (isCurrent) EmeraldSurfaceTint else ObsidianBg)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (coverModel != null) {
                ArtworkImage(
                    model = coverModel,
                    contentDescription = track.title,
                    modifier = Modifier.size(40.dp),
                    cornerRadius = 6.dp
                )
                Spacer(Modifier.width(10.dp))
            } else if (indexLabel != null) {
                Text(
                    text = indexLabel,
                    color = if (isCurrent) EmeraldBright else TextMuted,
                    fontSize = 13.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.width(28.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isCurrent) EmeraldBright else TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isDownloaded) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = EmeraldPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    } else if (isQueuedForDownload) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            color = AmberAccent,
                            strokeWidth = 1.5.dp
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = "${track.displayArtist} • ${track.format.uppercase()}${track.bitrateKbps?.let { " ${it}k" } ?: ""}",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = formatDuration(track.durationMs),
                color = TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Options", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(ObsidianCard)
                ) {
                    DropdownMenuItem(
                        text = { Text("Play Next", color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = EmeraldBright) },
                        onClick = { menuExpanded = false; onPlayNext() }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Queue", color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.QueueMusic, null, tint = TextSecondary) },
                        onClick = { menuExpanded = false; onAddToQueue() }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Playlist", color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null, tint = TextSecondary) },
                        onClick = { menuExpanded = false; onAddToPlaylist() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isDownloaded) "Remove Download" else "Download Track", color = TextPrimary) },
                        leadingIcon = {
                            Icon(
                                if (isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                null,
                                tint = if (isDownloaded) RoseError else EmeraldPrimary
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            if (isDownloaded) {
                                showConfirmDeleteDownload = true
                            } else {
                                onDownloadOrDelete()
                            }
                        }
                    )
                    if (extraMenuActionLabel != null && onExtraMenuAction != null) {
                        DropdownMenuItem(
                            text = { Text(extraMenuActionLabel, color = RoseError) },
                            onClick = { menuExpanded = false; onExtraMenuAction() }
                        )
                    }
                }
            }
        }
    }

    if (showConfirmDeleteDownload) {
        ConfirmDeleteDialog(
            title = "Delete Offline Track?",
            message = "Do you really want to delete \"${track.title}\" from offline storage?",
            onDismiss = { showConfirmDeleteDownload = false },
            onConfirm = {
                showConfirmDeleteDownload = false
                onDownloadOrDelete()
            }
        )
    }
}

@Composable
fun CreatePlaylistDialog(
    initialName: String = "",
    initialComment: String = "",
    title: String = "New Playlist",
    confirmLabel: String = "Create",
    onDismiss: () -> Unit,
    onConfirm: (name: String, comment: String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var comment by remember { mutableStateOf(initialComment) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Description (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim(), comment.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    track: TrackEntity,
    playlists: List<PlaylistEntity>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (PlaylistEntity) -> Unit,
    onCreateNew: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Add to Playlist", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(track.title, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmeraldDark.copy(alpha = 0.5f))
                    .clickable(onClick = onCreateNew)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Add, null, tint = EmeraldBright)
                Spacer(Modifier.width(10.dp))
                Text("Create New Playlist", color = EmeraldBright, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.height(260.dp)) {
                items(playlists) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPlaylist(pl) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = TextSecondary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${pl.songCount} songs", color = TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
