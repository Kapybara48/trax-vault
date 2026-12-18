package cz.kapyhub.traxvault.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.media3.common.Player
import cz.kapyhub.traxvault.playback.PlayerController
import cz.kapyhub.traxvault.playback.PlayerUiState
import cz.kapyhub.traxvault.ui.components.ArtworkImage
import cz.kapyhub.traxvault.ui.components.formatDuration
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

@Composable
fun NowPlayingSheet(
    state: PlayerUiState,
    coverModel: Any?,
    playerController: PlayerController,
    onDismiss: () -> Unit,
    onOpenAlbum: (Int) -> Unit,
    onReportLyricsIssue: suspend (trackId: Int, reason: String, note: String?) -> Result<Unit>
) {
    val track = state.currentTrack ?: return
    var activeTab by remember { mutableIntStateOf(0) } // 0=Artwork, 1=Lyrics, 2=Queue
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableStateOf(0f) }

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }.coerceAtLeast(360f)
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }.coerceAtLeast(640f)
    val horizontalThresholdPx = with(density) { 64.dp.toPx() }
    val verticalThresholdPx = with(density) { 90.dp.toPx() }
    val artOffsetX = remember { Animatable(0f) }
    val sheetOffsetY = remember { Animatable(0f) }

    fun animateTrackSwitch(direction: Int) {
        // direction = -1 -> Next (current cover slides off left, next cover enters from right)
        // direction = +1 -> Previous (current cover slides off right, previous cover enters from left)
        scope.launch {
            val outTarget = direction * screenWidthPx
            artOffsetX.animateTo(
                targetValue = outTarget,
                animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing)
            )
            if (direction < 0) playerController.skipNext() else playerController.skipPrevious()
            artOffsetX.snapTo(-outTarget)
            artOffsetX.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing)
            )
        }
    }

    fun animateDismissToAlbum(albumId: Int) {
        scope.launch {
            sheetOffsetY.animateTo(
                targetValue = screenHeightPx,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
            )
            onOpenAlbum(albumId)
            sheetOffsetY.snapTo(0f)
        }
    }

    BackHandler {
        if (activeTab != 0) {
            activeTab = 0
        } else {
            onDismiss()
        }
    }

    val duration = state.durationMs.coerceAtLeast(1L)
    val sliderValue = if (isDraggingSlider) dragPositionMs else state.positionMs.toFloat().coerceIn(0f, duration.toFloat())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, sheetOffsetY.value.roundToInt()) }
            .background(ObsidianBg)
            .background(
                Brush.verticalGradient(
                    listOf(EmeraldSurfaceTint, ObsidianBg, ObsidianBg)
                )
            )
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {}
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 10.dp)
    ) {
        // TOP VISUAL AREA:
        // - In Artwork mode (tab 0): subtle album label at top, big artwork in center, title/artist below artwork
        //   Supports full-screen swipe down -> go to album, full-width swipe left/right -> next/previous song!
        // - In Lyrics/Queue mode (tab 1/2): compact Track Name + Artist + mini cover pushed UP to the top, Lyrics/Queue in the middle!
        if (activeTab == 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(track.id) {
                        var totalX = 0f
                        var totalY = 0f
                        var lockedAxis: Char? = null // 'H' or 'V'
                        detectDragGestures(
                            onDragStart = {
                                totalX = 0f
                                totalY = 0f
                                lockedAxis = null
                            },
                            onDrag = { change, dragAmount ->
                                totalX += dragAmount.x
                                totalY += dragAmount.y
                                if (lockedAxis == null && (abs(totalX) > 14f || abs(totalY) > 14f)) {
                                    lockedAxis = if (abs(totalX) >= abs(totalY)) 'H' else 'V'
                                }
                                when (lockedAxis) {
                                    'H' -> {
                                        change.consume()
                                        scope.launch {
                                            artOffsetX.snapTo(totalX.coerceIn(-screenWidthPx, screenWidthPx))
                                        }
                                    }
                                    'V' -> {
                                        if (totalY > 0f) {
                                            change.consume()
                                            scope.launch {
                                                sheetOffsetY.snapTo(totalY.coerceIn(0f, screenHeightPx))
                                            }
                                        }
                                    }
                                }
                            },
                            onDragEnd = {
                                val axis = lockedAxis
                                val dx = totalX
                                val dy = totalY
                                if (axis == 'V') {
                                    if (dy >= verticalThresholdPx) {
                                        animateDismissToAlbum(track.albumId)
                                    } else {
                                        scope.launch { sheetOffsetY.animateTo(0f, animationSpec = tween(200)) }
                                    }
                                } else if (axis == 'H') {
                                    if (dx <= -horizontalThresholdPx) {
                                        animateTrackSwitch(-1)
                                    } else if (dx >= horizontalThresholdPx) {
                                        animateTrackSwitch(1)
                                    } else {
                                        scope.launch { artOffsetX.animateTo(0f, animationSpec = tween(200)) }
                                    }
                                } else {
                                    scope.launch { artOffsetX.animateTo(0f, animationSpec = tween(180)) }
                                    scope.launch { sheetOffsetY.animateTo(0f, animationSpec = tween(180)) }
                                }
                            },
                            onDragCancel = {
                                scope.launch { artOffsetX.animateTo(0f, animationSpec = tween(180)) }
                                scope.launch { sheetOffsetY.animateTo(0f, animationSpec = tween(180)) }
                            }
                        )
                    }
            ) {
                // Minimal visual-only top bar (tap album title to open album)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAlbum(track.albumId) }
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(ObsidianBorder)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (state.isPlayingOfflineFile) "PLAYING OFFLINE" else "NOW PLAYING",
                        color = if (state.isPlayingOfflineFile) EmeraldBright else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = track.albumTitle,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Big Artwork Visual pushed up in center — full-bleed width so cover slides completely off-screen
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clipToBounds(),
                    contentAlignment = Alignment.Center
                ) {
                    ArtworkImage(
                        model = coverModel,
                        contentDescription = track.title,
                        modifier = Modifier
                            .fillMaxWidth(0.84f)
                            .aspectRatio(1f)
                            .offset { IntOffset(artOffsetX.value.roundToInt(), 0) },
                        cornerRadius = 20.dp
                    )
                }

                // Track Title + Artist + Fidelity Badge above controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    Text(
                        text = track.title,
                        color = TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.displayArtist,
                        color = TextSecondary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = track.fidelityLabel,
                            color = EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(EmeraldDark)
                                .border(1.dp, EmeraldPrimary, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                        if (state.isPlayingOfflineFile) {
                            Text(
                                text = "LOCAL FILE",
                                color = ObsidianBg,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EmeraldPrimary)
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // Lyrics / Queue mode: Track Name + Artist + Mini Artwork pushed UP to the top!
            // Swipe down or tap header to jump to the album.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAlbum(track.albumId) }
                    .pointerInput(track.id) {
                        var totalY = 0f
                        detectVerticalDragGestures(
                            onDragStart = { totalY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                totalY += dragAmount
                                if (totalY > 0f) {
                                    scope.launch {
                                        sheetOffsetY.snapTo(totalY.coerceIn(0f, screenHeightPx))
                                    }
                                }
                            },
                            onDragEnd = {
                                val dy = totalY
                                if (dy >= verticalThresholdPx) {
                                    animateDismissToAlbum(track.albumId)
                                } else {
                                    scope.launch { sheetOffsetY.animateTo(0f, animationSpec = tween(200)) }
                                }
                            },
                            onDragCancel = {
                                scope.launch { sheetOffsetY.animateTo(0f, animationSpec = tween(180)) }
                            }
                        )
                    }
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ArtworkImage(
                    model = coverModel,
                    contentDescription = track.title,
                    modifier = Modifier.size(46.dp),
                    cornerRadius = 10.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.displayArtist,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = track.format.uppercase(),
                    color = EmeraldBright,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(EmeraldDark)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }

            // Lyrics / Queue centered in the middle!
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                if (activeTab == 1) {
                    LyricsPanel(
                        state = state,
                        onSeekTo = { playerController.seekTo(it) },
                        onReportLyricsIssue = onReportLyricsIssue
                    )
                } else {
                    QueuePanel(
                        state = state,
                        onJump = { playerController.jumpToQueueIndex(it) },
                        onRemove = { playerController.removeFromQueue(it) },
                        onClearUserQueue = { playerController.clearUserQueue() }
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // BOTTOM ONE-HAND ERGONOMIC CONTROLS ZONE:
        // Scrubber + Transport Controls + Mode Switcher (Artwork / Lyrics / Queue / Close) all within easy thumb reach!
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
        Slider(
            value = sliderValue,
            onValueChange = {
                isDraggingSlider = true
                dragPositionMs = it
            },
            onValueChangeFinished = {
                playerController.seekTo(dragPositionMs.toLong())
                isDraggingSlider = false
            },
            valueRange = 0f..duration.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = EmeraldBright,
                activeTrackColor = EmeraldPrimary,
                inactiveTrackColor = ObsidianBorder
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatDuration(sliderValue.toLong()), color = TextSecondary, fontSize = 11.sp)
            Text(formatDuration(state.durationMs), color = TextSecondary, fontSize = 11.sp)
        }

        Spacer(Modifier.height(8.dp))

        // Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { playerController.toggleShuffle() }) {
                Icon(
                    Icons.Rounded.Shuffle,
                    "Shuffle",
                    tint = if (state.shuffleEnabled) EmeraldBright else TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }
            IconButton(onClick = {
                if (activeTab == 0) animateTrackSwitch(1) else playerController.skipPrevious()
            }) {
                Icon(Icons.Rounded.SkipPrevious, "Previous", tint = TextPrimary, modifier = Modifier.size(36.dp))
            }
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(EmeraldPrimary)
                    .clickable { playerController.togglePlayPause() },
                contentAlignment = Alignment.Center
            ) {
                if (state.isBuffering) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = ObsidianBg, strokeWidth = 3.dp)
                } else {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play/Pause",
                        tint = ObsidianBg,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
            IconButton(onClick = {
                if (activeTab == 0) animateTrackSwitch(-1) else playerController.skipNext()
            }) {
                Icon(Icons.Rounded.SkipNext, "Next", tint = TextPrimary, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = { playerController.cycleRepeatMode() }) {
                Icon(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Repeat",
                    tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) EmeraldBright else TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Bottom Thumb Bar: Collapse + Artwork / Lyrics / Queue switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianCard)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomModeButton(
                icon = Icons.Rounded.KeyboardArrowDown,
                label = "Close",
                selected = false,
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            BottomModeButton(
                icon = Icons.Rounded.Album,
                label = "Art",
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                modifier = Modifier.weight(1f)
            )
            BottomModeButton(
                icon = Icons.Rounded.Lyrics,
                label = "Lyrics",
                selected = activeTab == 1,
                onClick = { activeTab = if (activeTab == 1) 0 else 1 },
                modifier = Modifier.weight(1f)
            )
            BottomModeButton(
                icon = Icons.Rounded.QueueMusic,
                label = "Queue",
                selected = activeTab == 2,
                onClick = { activeTab = if (activeTab == 2) 0 else 2 },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun BottomModeButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) EmeraldDark else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) EmeraldBright else TextSecondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = if (selected) EmeraldBright else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun LyricsPanel(
    state: PlayerUiState,
    onSeekTo: (Long) -> Unit,
    onReportLyricsIssue: suspend (trackId: Int, reason: String, note: String?) -> Result<Unit>
) {
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val track = state.currentTrack
    var showReportDialog by remember { mutableStateOf(false) }
    var reportNote by remember { mutableStateOf("") }
    var isReporting by remember { mutableStateOf(false) }
    var flaggedTrackId by remember { mutableStateOf<Int?>(null) }

    fun submitReport(reason: String) {
        val tid = track?.id ?: return
        if (isReporting) return
        scope.launch {
            isReporting = true
            val res = onReportLyricsIssue(tid, reason, reportNote.takeIf { it.isNotBlank() })
            isReporting = false
            showReportDialog = false
            reportNote = ""
            if (res.isSuccess) {
                flaggedTrackId = tid
                Toast.makeText(context, "Lyrics flagged in The Fixer", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not report lyrics (offline?)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(state.activeLyricIndex) {
        val targetIdx = state.activeLyricIndex
        if (targetIdx >= 0 && state.lyrics.isSynced) {
            runCatching {
                val layoutInfo = listState.layoutInfo
                val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
                val targetCenterOffset = viewportHeight / 3
                val visibleItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
                if (visibleItem != null) {
                    val delta = (visibleItem.offset - targetCenterOffset).toFloat()
                    if (kotlin.math.abs(delta) > 6f) {
                        listState.animateScrollBy(
                            value = delta,
                            animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing)
                        )
                    }
                } else {
                    listState.animateScrollToItem(
                        index = targetIdx,
                        scrollOffset = -targetCenterOffset
                    )
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            state.isLoadingLyrics -> {
                CircularProgressIndicator(color = EmeraldPrimary)
            }
            state.lyrics.isInstrumental -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.MusicNote, null, tint = EmeraldBright, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Instrumental Track", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            state.lyrics.lines.isEmpty() -> {
                Text("No lyrics available for this track.", color = TextMuted, fontSize = 14.sp)
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(state.lyrics.lines) { idx, line ->
                        val isActive = state.lyrics.isSynced && idx == state.activeLyricIndex
                        val isPast = state.lyrics.isSynced && state.activeLyricIndex >= 0 && idx < state.activeLyricIndex

                        val animatedColor by animateColorAsState(
                            targetValue = when {
                                isActive -> EmeraldBright
                                !state.lyrics.isSynced -> TextPrimary
                                isPast -> TextMuted
                                else -> TextSecondary
                            },
                            animationSpec = tween(durationMillis = 320),
                            label = "lyricColor"
                        )
                        val animatedBg by animateColorAsState(
                            targetValue = if (isActive) EmeraldSurfaceTint else Color.Transparent,
                            animationSpec = tween(durationMillis = 320),
                            label = "lyricBg"
                        )
                        val animatedAccent by animateColorAsState(
                            targetValue = if (isActive) EmeraldPrimary else Color.Transparent,
                            animationSpec = tween(durationMillis = 320),
                            label = "lyricAccent"
                        )
                        val animatedAlpha by animateFloatAsState(
                            targetValue = when {
                                isActive -> 1f
                                !state.lyrics.isSynced -> 0.95f
                                isPast -> 0.45f
                                else -> 0.72f
                            },
                            animationSpec = tween(durationMillis = 320),
                            label = "lyricAlpha"
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(animatedBg)
                                .clickable(enabled = state.lyrics.isSynced && line.timeMs >= 0L) {
                                    onSeekTo(line.timeMs)
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .graphicsLayer { alpha = animatedAlpha },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .clip(CircleShape)
                                    .background(animatedAccent)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = line.text,
                                color = animatedColor,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 23.sp,
                                textAlign = TextAlign.Start,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Report Lyrics Issue button (top-right inside Lyrics panel whenever lyrics are shown)
        if (!state.isLoadingLyrics && track != null && (state.lyrics.lines.isNotEmpty() || state.lyrics.isInstrumental)) {
            val isFlagged = flaggedTrackId == track.id
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isFlagged) Color(0xFF451A03) else ObsidianBg)
                    .border(
                        1.dp,
                        if (isFlagged) AmberAccent else ObsidianBorder,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable {
                        reportNote = ""
                        showReportDialog = true
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Flag,
                    contentDescription = "Report Lyrics Issue",
                    tint = if (isFlagged) AmberAccent else TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (isFlagged) "Flagged" else "Report",
                    color = if (isFlagged) AmberAccent else TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showReportDialog && track != null) {
        AlertDialog(
            onDismissRequest = { if (!isReporting) showReportDialog = false },
            containerColor = ObsidianSurface,
            title = {
                Text("Report Lyrics Issue", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Flag \"${track.title}\" in The Fixer so its lyrics can be fixed or re-synced.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = reportNote,
                        onValueChange = { reportNote = it },
                        placeholder = { Text("Optional note (e.g. timing off)", color = TextMuted, fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { submitReport("out_of_sync") },
                        enabled = !isReporting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberAccent)
                    ) {
                        Text("Out of Sync / Bad Timing", color = ObsidianBg, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { submitReport("wrong_lyrics") },
                        enabled = !isReporting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = RoseError)
                    ) {
                        Text("Wrong / Inaccurate Lyrics", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { submitReport("censored") },
                        enabled = !isReporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Censored Lyrics (f***)", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showReportDialog = false }, enabled = !isReporting) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun QueuePanel(
    state: PlayerUiState,
    onJump: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClearUserQueue: () -> Unit
) {
    val curIdx = state.currentIndex
    val userQueueStart = if (curIdx >= 0) curIdx + 1 else 0
    val userQueueEnd = (userQueueStart + state.userQueueCount).coerceAtMost(state.queue.size)
    val userQueuedItems = if (userQueueStart < userQueueEnd) {
        (userQueueStart until userQueueEnd).map { idx -> idx to state.queue[idx] }
    } else emptyList()
    val currentTrack = state.queue.getOrNull(curIdx)
    val nextAlbumIdx = when {
        userQueueEnd in state.queue.indices && userQueueEnd != curIdx -> userQueueEnd
        else -> null
    }
    val nextAlbumTrack = nextAlbumIdx?.let { state.queue.getOrNull(it) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (state.userQueueCount > 0) "Queue (${state.userQueueCount})" else "Queue",
                color = EmeraldBright,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            if (state.userQueueCount > 0) {
                Text(
                    text = "Clear",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ObsidianBg)
                        .clickable(onClick = onClearUserQueue)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (currentTrack != null) {
            Text(
                text = "NOW PLAYING",
                color = TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(EmeraldSurfaceTint)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        currentTrack.title,
                        color = EmeraldBright,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(currentTrack.displayArtist, color = TextSecondary, fontSize = 11.sp, maxLines = 1)
                }
            }
        }

        Text(
            text = if (userQueuedItems.isNotEmpty()) "UP NEXT IN QUEUE (${userQueuedItems.size})" else "UP NEXT IN QUEUE",
            color = EmeraldBright,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp, start = 4.dp)
        )

        if (userQueuedItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Queue is empty.\nSwipe or tap a song to add it to Queue.",
                    color = TextMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(userQueuedItems, key = { (idx, t) -> "${t.id}_$idx" }) { (idx, tr) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0E251E))
                            .clickable { onJump(idx) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                tr.title,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(tr.displayArtist, color = TextSecondary, fontSize = 11.sp, maxLines = 1)
                        }
                        IconButton(onClick = { onRemove(idx) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "Remove", tint = TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        if (nextAlbumTrack != null && nextAlbumIdx != null) {
            HorizontalDivider(color = ObsidianBorder, modifier = Modifier.padding(vertical = 8.dp))
            Text(
                text = if (state.userQueueCount > 0) "RESUMES AFTER QUEUE" else "NEXT SONG",
                color = TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianBg)
                    .clickable { onJump(nextAlbumIdx) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        nextAlbumTrack.title,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(nextAlbumTrack.displayArtist, color = TextSecondary, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}
