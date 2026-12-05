package cz.kapyhub.traxvault.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import cz.kapyhub.traxvault.data.local.DownloadedTrackEntity
import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.data.local.TraxDao
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import cz.kapyhub.traxvault.data.remote.TraxApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class DownloadItem(
    val track: TrackEntity,
    val error: String? = null
)

data class DownloadQueueState(
    val isDownloading: Boolean = false,
    val activeItem: DownloadItem? = null,
    val activeProgress: Float = 0f,
    val pending: List<DownloadItem> = emptyList(),
    val failed: List<DownloadItem> = emptyList(),
    val completedInBatch: Int = 0,
    val totalInBatch: Int = 0
) {
    val queuedTrackIds: Set<Int>
        get() = buildSet {
            activeItem?.let { add(it.track.id) }
            pending.forEach { add(it.track.id) }
        }
}

class OfflineDownloadManager(
    private val context: Context,
    private val dao: TraxDao,
    private val api: TraxApiClient,
    private val prefs: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(DownloadQueueState())
    val state: StateFlow<DownloadQueueState> = _state.asStateFlow()

    private val audioDir: File by lazy {
        File(context.filesDir, "offline_audio").apply { mkdirs() }
    }
    private val coverDir: File by lazy {
        File(context.filesDir, "offline_covers").apply { mkdirs() }
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        ensureNotificationChannel()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while downloading music for offline playback"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun enqueueTracks(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        scope.launch {
            val alreadyDownloaded = dao.getAllDownloadedTracksSync().map { it.trackId }.toSet()
            var shouldStartWorker = false

            mutex.withLock {
                val current = _state.value
                val existingQueued = current.queuedTrackIds
                val newItems = tracks
                    .filter { it.id !in alreadyDownloaded && it.id !in existingQueued }
                    .distinctBy { it.id }
                    .map { DownloadItem(it) }

                if (newItems.isEmpty()) return@withLock

                val newPending = current.pending + newItems
                val newTotal = if (current.isDownloading) {
                    current.totalInBatch + newItems.size
                } else {
                    newItems.size
                }
                val newCompleted = if (current.isDownloading) current.completedInBatch else 0

                _state.value = current.copy(
                    pending = newPending,
                    totalInBatch = newTotal,
                    completedInBatch = newCompleted
                )

                if (!current.isDownloading) {
                    shouldStartWorker = true
                }
            }

            if (shouldStartWorker) {
                runWorker()
            }
        }
    }

    fun enqueueAlbum(albumId: Int) {
        scope.launch {
            val tracks = dao.getTracksForAlbumSync(albumId)
            enqueueTracks(tracks)
        }
    }

    fun enqueuePlaylist(playlistId: Int) {
        scope.launch {
            val tracks = dao.getTracksForPlaylistSync(playlistId)
            enqueueTracks(tracks)
        }
    }

    fun enqueueArtist(artistName: String) {
        scope.launch {
            val tracks = dao.getTracksForArtistSync(artistName)
            enqueueTracks(tracks)
        }
    }

    fun enqueueAllLibrary() {
        scope.launch {
            val tracks = dao.getAllTracksSync()
            enqueueTracks(tracks)
        }
    }

    fun retryFailed() {
        scope.launch {
            val failedTracks = mutex.withLock {
                val list = _state.value.failed.map { it.track }
                _state.value = _state.value.copy(failed = emptyList())
                list
            }
            if (failedTracks.isNotEmpty()) {
                enqueueTracks(failedTracks)
            }
        }
    }

    fun cancelAll() {
        scope.launch {
            mutex.withLock {
                _state.value = _state.value.copy(
                    pending = emptyList(),
                    totalInBatch = _state.value.completedInBatch + if (_state.value.activeItem != null) 1 else 0
                )
            }
        }
    }

    fun deleteTrackDownload(trackId: Int) {
        scope.launch {
            val existing = dao.getDownloadedTrack(trackId)
            if (existing != null) {
                runCatching { File(existing.localAudioPath).delete() }
                dao.deleteDownloadedTrack(trackId)
            }
        }
    }

    fun deleteAlbumDownloads(albumId: Int) {
        scope.launch {
            val list = dao.getDownloadedTracksForAlbum(albumId)
            list.forEach {
                runCatching { File(it.localAudioPath).delete() }
            }
            dao.deleteDownloadedTracksForAlbum(albumId)
            runCatching { File(coverDir, "album_$albumId.jpg").delete() }
        }
    }

    fun deleteAllDownloads() {
        scope.launch {
            dao.clearAllDownloadedTracks()
            audioDir.listFiles()?.forEach { runCatching { it.delete() } }
            coverDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun runWorker() {
        scope.launch {
            while (true) {
                val nextItem = mutex.withLock {
                    val current = _state.value
                    val next = current.pending.firstOrNull()
                    if (next == null) {
                        _state.value = current.copy(
                            isDownloading = false,
                            activeItem = null,
                            activeProgress = 0f
                        )
                        null
                    } else {
                        _state.value = current.copy(
                            isDownloading = true,
                            activeItem = next,
                            activeProgress = 0f,
                            pending = current.pending.drop(1)
                        )
                        next
                    }
                } ?: break

                val result = downloadSingleTrack(nextItem.track)
                mutex.withLock {
                    val current = _state.value
                    if (result.isSuccess) {
                        _state.value = current.copy(
                            completedInBatch = current.completedInBatch + 1,
                            activeProgress = 1f
                        )
                    } else {
                        _state.value = current.copy(
                            completedInBatch = current.completedInBatch + 1,
                            failed = current.failed + nextItem.copy(error = result.exceptionOrNull()?.message ?: "Download failed")
                        )
                    }
                }
            }
            notificationManager.cancel(NOTIFICATION_ID)
        }
    }

    private suspend fun downloadSingleTrack(track: TrackEntity): Result<Unit> {
        return runCatching {
            val quality = prefs.downloadQuality.value
            val ext = if (quality == "original") {
                track.format.lowercase().takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "flac"
            } else {
                "mp3"
            }
            val audioFile = File(audioDir, "track_${track.id}.$ext")
            val tempFile = File(audioDir, "track_${track.id}.$ext.part")

            val audioUrl = api.buildAudioStreamUrl(track.id, quality, download = true)
            val req = Request.Builder().url(audioUrl).get().build()

            api.okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty audio response")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        var lastEmit = 0L
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 200L) {
                                lastEmit = now
                                val progress = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
                                _state.value = _state.value.copy(activeProgress = progress)
                                updateProgressNotification(track.title, progress)
                            }
                        }
                    }
                }
            }

            if (audioFile.exists()) audioFile.delete()
            if (!tempFile.renameTo(audioFile)) {
                tempFile.copyTo(audioFile, overwrite = true)
                tempFile.delete()
            }

            // Download cover art once per album
            var localCoverPath: String? = null
            val coverUrl = api.resolveFullUrl(track.albumCoverUrl)
            if (!coverUrl.isNullOrBlank()) {
                val coverFile = File(coverDir, "album_${track.albumId}.jpg")
                if (coverFile.exists() && coverFile.length() > 100) {
                    localCoverPath = coverFile.absolutePath
                } else {
                    runCatching {
                        val coverReq = Request.Builder().url(coverUrl).get().build()
                        api.okHttpClient.newCall(coverReq).execute().use { coverResp ->
                            if (coverResp.isSuccessful) {
                                coverResp.body?.byteStream()?.use { inp ->
                                    FileOutputStream(coverFile).use { out -> inp.copyTo(out) }
                                }
                                if (coverFile.length() > 100) {
                                    localCoverPath = coverFile.absolutePath
                                }
                            }
                        }
                    }
                }
            }

            // Fetch companion lyrics for offline synced karaoke
            val lyricsResp = api.fetchTrackLyrics(track.id).getOrNull()

            dao.upsertDownloadedTrack(
                DownloadedTrackEntity(
                    trackId = track.id,
                    albumId = track.albumId,
                    localAudioPath = audioFile.absolutePath,
                    localCoverPath = localCoverPath,
                    lyricsText = lyricsResp?.lyricsText?.takeIf { it.isNotBlank() },
                    lyricsStatus = lyricsResp?.lyricsStatus ?: lyricsResp?.status ?: track.lyricsStatus,
                    fileSizeBytes = audioFile.length(),
                    quality = quality,
                    downloadedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private fun updateProgressNotification(trackTitle: String, progress: Float) {
        runCatching {
            val st = _state.value
            val pct = (progress * 100).toInt()
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Downloading Offline Music (${st.completedInBatch + 1}/${st.totalInBatch.coerceAtLeast(1)})")
                .setContentText(trackTitle)
                .setProgress(100, pct, progress <= 0f)
                .setOngoing(true)
                .setSilent(true)
                .build()
            notificationManager.notify(NOTIFICATION_ID, notif)
        }
    }

    companion object {
        private const val CHANNEL_ID = "traxvault_downloads"
        private const val NOTIFICATION_ID = 4202
    }
}
