package cz.kapyhub.traxvault.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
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

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val trackMap = mutableMapOf<Int, TrackEntity>()
    private val offlineFlags = mutableMapOf<Int, Boolean>()
    private var lastLoadedLyricsTrackId: Int? = null
    private var isApplyingRemoteSync = false

    init {
        connectController()
        startPositionTicker()
        syncClient.onRemoteStateReceived = { remote ->
            scope.launch { applyRemoteSyncState(remote) }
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
                syncFromPlayer(it)
                broadcastSyncIfNeeded(it)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            mediaController?.let { syncFromPlayer(it) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaController?.let {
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

    private fun startPositionTicker() {
        scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null && (controller.isPlaying || controller.playbackState == Player.STATE_BUFFERING)) {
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
        val pos = controller.currentPosition.coerceAtLeast(0L)
        val dur = controller.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L
        val isOfflineFile = mediaId?.let { offlineFlags[it] } ?: false

        _state.value = _state.value.copy(
            currentTrack = currentTrack,
            currentIndex = currentIdx,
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

    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        scope.launch {
            val controller = mediaController ?: return@launch
            val items = tracks.map { track -> buildMediaItem(track) }
            tracks.forEach { trackMap[it.id] = it }
            _state.value = _state.value.copy(queue = tracks)

            controller.shuffleModeEnabled = shuffle
            val safeIndex = startIndex.coerceIn(0, items.lastIndex)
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
            val insertIdx = (controller.currentMediaItemIndex + 1).coerceAtMost(controller.mediaItemCount)
            controller.addMediaItem(insertIdx, item)
            val newQueue = _state.value.queue.toMutableList()
            newQueue.add(insertIdx.coerceAtMost(newQueue.size), track)
            _state.value = _state.value.copy(queue = newQueue)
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
            controller.addMediaItem(item)
            _state.value = _state.value.copy(queue = _state.value.queue + track)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            controller.seekToDefaultPosition(index)
            controller.play()
        }
    }

    fun removeFromQueue(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            controller.removeMediaItem(index)
            val updated = _state.value.queue.toMutableList()
            if (index in updated.indices) {
                updated.removeAt(index)
                _state.value = _state.value.copy(queue = updated)
            }
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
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
        mediaController?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3000L) {
            controller.seekTo(0L)
        } else {
            controller.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        controller.seekTo(clamped)
        _state.value = _state.value.copy(
            positionMs = clamped,
            activeLyricIndex = LrcParser.findActiveLineIndex(_state.value.lyrics, clamped)
        )
        broadcastSyncIfNeeded(controller)
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        controller.repeatMode = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun stopAndClear() {
        val controller = mediaController ?: return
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
                _state.value = _state.value.copy(queue = queueTracks, currentTrack = track, currentIndex = startIdx)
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
