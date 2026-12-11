package cz.kapyhub.traxvault.playback

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import kotlin.math.roundToInt
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.data.remote.SyncPlaybackState
import cz.kapyhub.traxvault.data.remote.SyncSseClient
import cz.kapyhub.traxvault.data.repository.TraxRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUiState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val userQueueCount: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val isPlayingOfflineFile: Boolean = false,
    val lyrics: ParsedLyrics = ParsedLyrics(),
    val isLoadingLyrics: Boolean = false,
    val activeLyricIndex: Int = -1
)

class PlayerController(
    private val context: Context,
    private val repository: TraxRepository,
    private val syncClient: SyncSseClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _state = MutableStateFlow(
        PlayerUiState(
            shuffleEnabled = repository.prefs.shuffleEnabled.value,
            repeatMode = repository.prefs.repeatMode.value
        )
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val trackMap = mutableMapOf<Int, TrackEntity>()
    private val offlineFlags = mutableMapOf<Int, Boolean>()
    private var lastLoadedLyricsTrackId: Int? = null
    private var lastMediaIndex: Int = -1
    private var userQueueCount: Int = 0
    private var isApplyingRemoteSync = false
    private var lastObservedMediaVolume: Int = getCurrentMediaVolumeIndex()
    private var pausedByMute: Boolean = false

    // Active listening time delta tracker (never counts paused or remote-companion time)
    private var statsTrackId: Int? = null
    private var statsTrackDurationMs: Long = 0L
    private var statsPendingMs: Long = 0L
    private var statsSessionTotalMs: Long = 0L
    private var statsPlayCounted: Boolean = false
    private var statsCompletedCounted: Boolean = false
    private var statsLastTickMs: Long = 0L

    private fun resetStatsSession(trackId: Int?, durationMs: Long) {
        statsTrackId = trackId
        statsTrackDurationMs = durationMs.coerceAtLeast(0L)
        statsPendingMs = 0L
        statsSessionTotalMs = 0L
        statsPlayCounted = false
        statsCompletedCounted = false
        statsLastTickMs = System.currentTimeMillis()
    }

    private fun tickListeningStats(controller: Player) {
        if (!controller.isPlaying || isRemoteCompanionMode()) {
            statsLastTickMs = 0L
            return
        }
        val mediaId = controller.currentMediaItem?.mediaId?.toIntOrNull() ?: return
        val dur = controller.duration.takeIf { it > 0L } ?: _state.value.currentTrack?.durationMs ?: 0L
        if (statsTrackId != mediaId) {
            flushListeningStats(isEndingTrack = true)
            resetStatsSession(mediaId, dur)
            return
        }
        if (statsTrackDurationMs <= 0L && dur > 0L) {
            statsTrackDurationMs = dur
        }
        val now = System.currentTimeMillis()
        if (statsLastTickMs > 0L) {
            val delta = now - statsLastTickMs
            if (delta in 1L..2000L) {
                statsPendingMs += delta
                statsSessionTotalMs += delta
            }
        }
        statsLastTickMs = now

        if (statsPendingMs >= 30_000L) {
            flushListeningStats(isEndingTrack = false)
        }
    }

    private fun flushListeningStats(isEndingTrack: Boolean) {
        val tid = statsTrackId ?: return
        val pending = statsPendingMs
        val dur = statsTrackDurationMs
        val playThreshold = if (dur > 0L) minOf(30_000L, (dur * 0.5).toLong()) else 30_000L
        val completeThreshold = if (dur > 0L) (dur * 0.8).toLong() else 120_000L

        var countedPlay = false
        if (!statsPlayCounted && statsSessionTotalMs >= playThreshold) {
            countedPlay = true
            statsPlayCounted = true
        }
        var completed = false
        if (!statsCompletedCounted && statsSessionTotalMs >= completeThreshold) {
            completed = true
            statsCompletedCounted = true
        }
        val skipped = isEndingTrack && !statsPlayCounted && statsSessionTotalMs in 1000L..29_999L

        if (pending >= 1000L || countedPlay || completed || skipped) {
            statsPendingMs = 0L
            repository.recordOrQueueListeningEvent(
                trackId = tid,
                listenedMs = pending,
                countedPlay = countedPlay,
                completed = completed,
                skipped = skipped
            )
        }

        if (isEndingTrack) {
            statsTrackId = null
            statsTrackDurationMs = 0L
            statsPendingMs = 0L
            statsSessionTotalMs = 0L
            statsPlayCounted = false
            statsCompletedCounted = false
            statsLastTickMs = 0L
        }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                handleMediaVolumeCheck()
            }
        }
    }

    init {
        connectController()
        startPositionTicker()
        runCatching {
            ContextCompat.registerReceiver(
                context.applicationContext,
                volumeReceiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                ContextCompat.RECEIVER_EXPORTED
            )
        }
        syncClient.onRemoteStateReceived = { remote ->
            scope.launch { applyRemoteSyncState(remote) }
        }
        syncClient.onRemoteVolumeChanged = { vol ->
            applyRemoteMediaVolume(vol)
        }
        syncClient.onConnectedReportVolume = {
            getCurrentMediaVolumeFraction()
        }
    }

    private fun getCurrentMediaVolumeIndex(): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 1
        return am.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    private fun isInActiveLiveSync(): Boolean {
        val syncState = syncClient.state.value
        val room = syncState.activeRoom ?: return false
        if (!syncState.connected) return false
        val myDevice = room.devices.find { it.deviceId == repository.prefs.deviceId }
        if (myDevice == null || myDevice.isStandalone) return false
        val activeSyncedDevices = room.devices.count { !it.isStandalone }
        return activeSyncedDevices > 1 || room.type != "personal"
    }

    private fun handleMediaVolumeCheck() {
        val curVol = getCurrentMediaVolumeIndex()
        val prevVol = lastObservedMediaVolume
        lastObservedMediaVolume = curVol

        // Sync real phone media volume changes to Live Sync so other devices never show a stale 100%
        if (curVol != prevVol && syncClient.state.value.connected) {
            syncClient.setDeviceVolume(
                repository.prefs.deviceId,
                getCurrentMediaVolumeFraction(),
                applyLocally = false
            )
        }

        if (!repository.prefs.pauseOnMute.value) {
            pausedByMute = false
            return
        }

        if (curVol == 0 && prevVol > 0) {
            val controller = mediaController ?: return
            if (controller.isPlaying && !isInActiveLiveSync()) {
                pausedByMute = true
                controller.pause()
            }
        } else if (curVol > 0 && prevVol == 0 && pausedByMute) {
            pausedByMute = false
            val controller = mediaController ?: return
            if (!controller.isPlaying && !isInActiveLiveSync() && controller.mediaItemCount > 0) {
                if (controller.playbackState == Player.STATE_IDLE) {
                    controller.prepare()
                }
                controller.play()
            }
        }
    }

    private fun getCurrentMediaVolumeFraction(): Float {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 1f
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        return curVol.toFloat() / maxVol.toFloat()
    }

    fun applyRemoteMediaVolume(vol: Float) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetIdx = (vol.coerceIn(0f, 1f) * maxVol).roundToInt().coerceIn(0, maxVol)
        lastObservedMediaVolume = targetIdx
        runCatching {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
        }
    }

    private fun connectController() {
        val token = SessionToken(context, ComponentName(context, TraxPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching {
                    val controller = future.get()
                    mediaController = controller
                    controller.shuffleModeEnabled = repository.prefs.shuffleEnabled.value
                    controller.repeatMode = repository.prefs.repeatMode.value
                    controller.addListener(playerListener)
                    syncFromPlayer(controller)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            mediaController?.let {
                if (!isPlaying) {
                    flushListeningStats(isEndingTrack = false)
                    statsLastTickMs = 0L
                } else {
                    statsLastTickMs = System.currentTimeMillis()
                }
                syncFromPlayer(it)
                broadcastSyncIfNeeded(it)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            mediaController?.let {
                if (playbackState == Player.STATE_ENDED) {
                    flushListeningStats(isEndingTrack = true)
                }
                syncFromPlayer(it)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaController?.let {
                flushListeningStats(isEndingTrack = true)
                val newId = mediaItem?.mediaId?.toIntOrNull()
                val dur = it.duration.takeIf { d -> d > 0L } ?: newId?.let { id -> trackMap[id]?.durationMs } ?: 0L
                resetStatsSession(newId, dur)
                syncFromPlayer(it)
                broadcastSyncIfNeeded(it)
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            mediaController?.let { syncFromPlayer(it) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            mediaController?.let { syncFromPlayer(it) }
        }
    }

    private fun isRemoteCompanionMode(): Boolean {
        val syncState = syncClient.state.value
        if (!syncState.connected) return false
        val myDevice = syncState.activeRoom?.devices?.find { it.deviceId == repository.prefs.deviceId }
        return myDevice != null && !myDevice.isStandalone && !myDevice.isAudioOutput
    }

    private fun startPositionTicker() {
        scope.launch {
            while (isActive) {
                handleMediaVolumeCheck()
                val controller = mediaController
                if (isRemoteCompanionMode()) {
                    val st = _state.value
                    if (st.isPlaying && st.currentTrack != null) {
                        val dur = st.durationMs.takeIf { it > 0L } ?: st.currentTrack.durationMs
                        val nextPos = (st.positionMs + 250L).coerceAtMost(dur.coerceAtLeast(st.positionMs + 250L))
                        _state.value = st.copy(
                            positionMs = nextPos,
                            durationMs = dur,
                            activeLyricIndex = LrcParser.findActiveLineIndex(st.lyrics, nextPos)
                        )
                    }
                } else if (controller != null && (controller.isPlaying || controller.playbackState == Player.STATE_BUFFERING)) {
                    if (controller.isPlaying) {
                        tickListeningStats(controller)
                    }
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0L } ?: _state.value.currentTrack?.durationMs ?: 0L
                    val lyricIdx = LrcParser.findActiveLineIndex(_state.value.lyrics, pos)
                    _state.value = _state.value.copy(
                        positionMs = pos,
                        durationMs = dur,
                        activeLyricIndex = lyricIdx
                    )
                }
                delay(250)
            }
        }
    }

    private fun syncFromPlayer(controller: Player) {
        val mediaId = controller.currentMediaItem?.mediaId?.toIntOrNull()
        val currentTrack = mediaId?.let { trackMap[it] } ?: _state.value.currentTrack
        val currentIdx = controller.currentMediaItemIndex
        if (lastMediaIndex >= 0 && currentIdx > lastMediaIndex && userQueueCount > 0) {
            val stepped = currentIdx - lastMediaIndex
            userQueueCount = (userQueueCount - stepped).coerceAtLeast(0)
        }
        lastMediaIndex = currentIdx

        val pos = controller.currentPosition.coerceAtLeast(0L)
        val dur = controller.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L
        val isOfflineFile = mediaId?.let { offlineFlags[it] } ?: false

        _state.value = _state.value.copy(
            currentTrack = currentTrack,
            currentIndex = currentIdx,
            userQueueCount = userQueueCount,
            isPlaying = controller.isPlaying,
            isBuffering = controller.playbackState == Player.STATE_BUFFERING,
            positionMs = pos,
            durationMs = dur,
            shuffleEnabled = controller.shuffleModeEnabled,
            repeatMode = controller.repeatMode,
            isPlayingOfflineFile = isOfflineFile,
            activeLyricIndex = LrcParser.findActiveLineIndex(_state.value.lyrics, pos)
        )

        if (currentTrack != null && currentTrack.id != lastLoadedLyricsTrackId) {
            loadLyricsForTrack(currentTrack.id)
        }
    }

    private fun loadLyricsForTrack(trackId: Int) {
        lastLoadedLyricsTrackId = trackId
        _state.value = _state.value.copy(isLoadingLyrics = true, lyrics = ParsedLyrics(), activeLyricIndex = -1)
        scope.launch {
            val (rawText, status) = repository.getLyrics(trackId)
            if (lastLoadedLyricsTrackId == trackId) {
                val parsed = LrcParser.parse(rawText, status)
                _state.value = _state.value.copy(
                    isLoadingLyrics = false,
                    lyrics = parsed,
                    activeLyricIndex = LrcParser.findActiveLineIndex(parsed, _state.value.positionMs)
                )
            }
        }
    }

    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0, shuffle: Boolean? = null) {
        if (tracks.isEmpty()) return
        pausedByMute = false
        scope.launch {
            val controller = mediaController ?: return@launch
            val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
            tracks.forEach { trackMap[it.id] = it }

            val effectiveShuffle = shuffle ?: repository.prefs.shuffleEnabled.value
            if (shuffle != null) {
                repository.prefs.setShuffleEnabled(shuffle)
            }

            if (isRemoteCompanionMode()) {
                val track = tracks[safeIndex]
                controller.shuffleModeEnabled = effectiveShuffle
                _state.value = _state.value.copy(
                    queue = tracks,
                    currentTrack = track,
                    currentIndex = safeIndex,
                    isPlaying = true,
                    positionMs = 0L,
                    durationMs = track.durationMs,
                    shuffleEnabled = effectiveShuffle
                )
                loadLyricsForTrack(track.id)
                pushStateOverride(controller, isPlaying = true, positionMs = 0L, queueIndex = safeIndex, track = track)
                return@launch
            }

            val items = tracks.map { track -> buildMediaItem(track) }
            userQueueCount = 0
            lastMediaIndex = safeIndex
            _state.value = _state.value.copy(queue = tracks, userQueueCount = 0)

            controller.shuffleModeEnabled = effectiveShuffle
            controller.repeatMode = repository.prefs.repeatMode.value
            controller.setMediaItems(items, safeIndex, 0L)
            controller.prepare()
            controller.play()
            syncFromPlayer(controller)
            broadcastSyncIfNeeded(controller)
        }
    }

    fun playNext(track: TrackEntity) {
        scope.launch {
            val controller = mediaController ?: return@launch
            if (controller.mediaItemCount == 0) {
                playTracks(listOf(track), 0)
                return@launch
            }
            val item = buildMediaItem(track)
            trackMap[track.id] = track
            val curIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
            val insertIdx = (curIdx + 1).coerceAtMost(controller.mediaItemCount)
            controller.addMediaItem(insertIdx, item)
            userQueueCount += 1
            val newQueue = _state.value.queue.toMutableList()
            newQueue.add(insertIdx.coerceAtMost(newQueue.size), track)
            _state.value = _state.value.copy(queue = newQueue, userQueueCount = userQueueCount)
        }
    }

    fun addToQueue(track: TrackEntity) {
        scope.launch {
            val controller = mediaController ?: return@launch
            if (controller.mediaItemCount == 0) {
                playTracks(listOf(track), 0)
                return@launch
            }
            val item = buildMediaItem(track)
            trackMap[track.id] = track
            val curIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
            // Primary User Queue: insert right after any existing user-queued tracks, BEFORE secondary album/playlist tracks
            val insertIdx = (curIdx + 1 + userQueueCount).coerceAtMost(controller.mediaItemCount)
            controller.addMediaItem(insertIdx, item)
            userQueueCount += 1
            val newQueue = _state.value.queue.toMutableList()
            newQueue.add(insertIdx.coerceAtMost(newQueue.size), track)
            _state.value = _state.value.copy(queue = newQueue, userQueueCount = userQueueCount)
        }
    }

    fun clearUserQueue() {
        val controller = mediaController ?: return
        if (userQueueCount <= 0) return
        val curIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
        val removeStart = curIdx + 1
        val removeEnd = (removeStart + userQueueCount).coerceAtMost(controller.mediaItemCount)
        if (removeStart < removeEnd) {
            controller.removeMediaItems(removeStart, removeEnd)
            val updated = _state.value.queue.toMutableList()
            val safeEnd = removeEnd.coerceAtMost(updated.size)
            if (removeStart < safeEnd) {
                updated.subList(removeStart, safeEnd).clear()
            }
            userQueueCount = 0
            _state.value = _state.value.copy(queue = updated, userQueueCount = 0)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            val curIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
            if (index > curIdx && userQueueCount > 0) {
                val stepped = index - curIdx
                userQueueCount = (userQueueCount - stepped).coerceAtLeast(0)
            } else if (index < curIdx) {
                userQueueCount = 0
            }
            lastMediaIndex = index
            controller.seekToDefaultPosition(index)
            controller.play()
        }
    }

    fun removeFromQueue(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            val curIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
            if (index in (curIdx + 1)..(curIdx + userQueueCount)) {
                userQueueCount = (userQueueCount - 1).coerceAtLeast(0)
            }
            controller.removeMediaItem(index)
            val updated = _state.value.queue.toMutableList()
            if (index in updated.indices) {
                updated.removeAt(index)
                _state.value = _state.value.copy(queue = updated, userQueueCount = userQueueCount)
            }
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        pausedByMute = false
        if (isRemoteCompanionMode()) {
            val st = _state.value
            val nextPlaying = !st.isPlaying
            _state.value = st.copy(isPlaying = nextPlaying)
            pushStateOverride(controller, isPlaying = nextPlaying, positionMs = st.positionMs)
            return
        }
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
                controller.prepare()
            }
            controller.play()
        }
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (isRemoteCompanionMode()) {
            val st = _state.value
            val nextIdx = (st.currentIndex + 1).takeIf { it in st.queue.indices } ?: return
            val nextTrack = st.queue[nextIdx]
            _state.value = st.copy(currentTrack = nextTrack, currentIndex = nextIdx, positionMs = 0L, durationMs = nextTrack.durationMs)
            loadLyricsForTrack(nextTrack.id)
            pushStateOverride(controller, isPlaying = st.isPlaying, positionMs = 0L, queueIndex = nextIdx, track = nextTrack)
            return
        }
        controller.seekToNextMediaItem()
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (isRemoteCompanionMode()) {
            val st = _state.value
            if (st.positionMs > 3000L) {
                _state.value = st.copy(positionMs = 0L)
                pushStateOverride(controller, isPlaying = st.isPlaying, positionMs = 0L)
            } else {
                val prevIdx = (st.currentIndex - 1).takeIf { it in st.queue.indices } ?: return
                val prevTrack = st.queue[prevIdx]
                _state.value = st.copy(currentTrack = prevTrack, currentIndex = prevIdx, positionMs = 0L, durationMs = prevTrack.durationMs)
                loadLyricsForTrack(prevTrack.id)
                pushStateOverride(controller, isPlaying = st.isPlaying, positionMs = 0L, queueIndex = prevIdx, track = prevTrack)
            }
            return
        }
        if (controller.currentPosition > 3000L) {
            controller.seekTo(0L)
        } else {
            controller.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        if (isRemoteCompanionMode()) {
            _state.value = _state.value.copy(
                positionMs = clamped,
                activeLyricIndex = LrcParser.findActiveLineIndex(_state.value.lyrics, clamped)
            )
            pushStateOverride(controller, isPlaying = _state.value.isPlaying, positionMs = clamped)
            return
        }
        controller.seekTo(clamped)
        _state.value = _state.value.copy(
            positionMs = clamped,
            activeLyricIndex = LrcParser.findActiveLineIndex(_state.value.lyrics, clamped)
        )
        broadcastSyncIfNeeded(controller)
    }

    private fun pushStateOverride(
        controller: Player,
        isPlaying: Boolean,
        positionMs: Long,
        queueIndex: Int = _state.value.currentIndex.coerceAtLeast(0),
        track: TrackEntity? = _state.value.currentTrack
    ) {
        val tr = track ?: return
        val repeatStr = when (controller.repeatMode) {
            Player.REPEAT_MODE_ALL -> "all"
            Player.REPEAT_MODE_ONE -> "one"
            else -> "off"
        }
        syncClient.pushPlaybackState(
            currentTrack = tr,
            queue = _state.value.queue.ifEmpty { listOf(tr) },
            queueIndex = queueIndex,
            isPlaying = isPlaying,
            positionSec = positionMs / 1000.0,
            durationSec = (tr.durationMs / 1000.0),
            shuffleEnabled = controller.shuffleModeEnabled,
            repeatMode = repeatStr
        )
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        val next = !controller.shuffleModeEnabled
        controller.shuffleModeEnabled = next
        repository.prefs.setShuffleEnabled(next)
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        val next = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller.repeatMode = next
        repository.prefs.setRepeatMode(next)
    }

    fun stopAndClear() {
        val controller = mediaController ?: return
        pausedByMute = false
        controller.pause()
        controller.stop()
        controller.clearMediaItems()
        _state.value = PlayerUiState()
        lastLoadedLyricsTrackId = null
    }

    private suspend fun buildMediaItem(track: TrackEntity): MediaItem {
        val (uriString, isOffline) = repository.resolveAudioUri(track)
        offlineFlags[track.id] = isOffline

        val downloaded = repository.getDownloadedTrack(track.id)
        val artworkUri = when {
            !downloaded?.localCoverPath.isNullOrBlank() -> Uri.fromFile(java.io.File(downloaded!!.localCoverPath!!))
            else -> repository.api.resolveFullUrl(track.albumCoverUrl)?.let { Uri.parse(it) }
        }

        val extras = Bundle().apply {
            putInt("trackId", track.id)
            putBoolean("isOffline", isOffline)
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.displayArtist)
            .setAlbumTitle(track.albumTitle)
            .setArtworkUri(artworkUri)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(Uri.parse(uriString))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun broadcastSyncIfNeeded(controller: Player) {
        if (isApplyingRemoteSync) return
        val syncState = syncClient.state.value
        if (!syncState.connected || syncState.activeRoom == null) return
        val myDevice = syncState.activeRoom.devices.find { it.deviceId == repository.prefs.deviceId }
        if (myDevice?.isStandalone == true) return

        val track = _state.value.currentTrack ?: return
        val repeatStr = when (controller.repeatMode) {
            Player.REPEAT_MODE_ALL -> "all"
            Player.REPEAT_MODE_ONE -> "one"
            else -> "off"
        }
        val durSec = (controller.duration.takeIf { it > 0L } ?: track.durationMs) / 1000.0
        syncClient.pushPlaybackState(
            currentTrack = track,
            queue = _state.value.queue.ifEmpty { listOf(track) },
            queueIndex = controller.currentMediaItemIndex.coerceAtLeast(0),
            isPlaying = controller.isPlaying,
            positionSec = controller.currentPosition.coerceAtLeast(0L) / 1000.0,
            durationSec = durSec,
            shuffleEnabled = controller.shuffleModeEnabled,
            repeatMode = repeatStr
        )
    }

    private suspend fun applyRemoteSyncState(remote: SyncPlaybackState) {
        val syncState = syncClient.state.value
        val myDevice = syncState.activeRoom?.devices?.find { it.deviceId == repository.prefs.deviceId }
        if (myDevice == null || myDevice.isStandalone) return

        val controller = mediaController ?: return
        val remoteTrackId = remote.trackId ?: return

        isApplyingRemoteSync = true
        try {
            val currentTrackId = controller.currentMediaItem?.mediaId?.toIntOrNull()
            if (currentTrackId != remoteTrackId) {
                val track = repository.getTrackById(remoteTrackId) ?: return
                val queueTracks = if (remote.queueTrackIds.isNotEmpty()) {
                    remote.queueTrackIds.mapNotNull { repository.getTrackById(it) }.ifEmpty { listOf(track) }
                } else {
                    listOf(track)
                }
                val startIdx = queueTracks.indexOfFirst { it.id == remoteTrackId }.coerceAtLeast(0)
                val items = queueTracks.map { buildMediaItem(it) }
                queueTracks.forEach { trackMap[it.id] = it }
                _state.value = _state.value.copy(
                    queue = queueTracks,
                    currentTrack = track,
                    currentIndex = startIdx,
                    durationMs = track.durationMs
                )
                loadLyricsForTrack(track.id)
                controller.setMediaItems(items, startIdx, (remote.positionSec * 1000.0).toLong())
                controller.prepare()
            } else {
                val targetMs = (remote.positionSec * 1000.0).toLong()
                if (kotlin.math.abs(controller.currentPosition - targetMs) > 2500L) {
                    controller.seekTo(targetMs)
                }
            }
            if (myDevice.isAudioOutput) {
                if (remote.isPlaying && !controller.isPlaying) {
                    controller.play()
                } else if (!remote.isPlaying && controller.isPlaying) {
                    controller.pause()
                }
            } else {
                // Remote controller mode: mirror track/position in UI without playing local audio
                if (controller.isPlaying) controller.pause()
                _state.value = _state.value.copy(
                    isPlaying = remote.isPlaying,
                    positionMs = (remote.positionSec * 1000.0).toLong()
                )
            }
        } finally {
            delay(400)
            isApplyingRemoteSync = false
        }
    }
}
