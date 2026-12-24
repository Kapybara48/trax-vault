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
    val totalInBatch: Int = 0,
    val isOptimizing: Boolean = false,
    val optimizingStatus: String? = null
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
    private val optimizeMutex = Mutex()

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
                if (result.isSuccess) {
                    enforceStorageBudget(protectTrackId = nextItem.track.id)
                }
            }
            notificationManager.cancel(NOTIFICATION_ID)
        }
    }

    fun optimizeStorageNow() {
        scope.launch {
            enforceStorageBudget(protectTrackId = null)
        }
    }

    private fun nextLowerQuality(currentQuality: String, minQuality: String): String? {
        val ladder = QUALITY_LADDER
        val curIdx = ladder.indexOf(currentQuality.lowercase()).takeIf { it >= 0 } ?: 0
        val minIdx = ladder.indexOf(minQuality.lowercase()).takeIf { it >= 0 } ?: ladder.indexOf("128")
        if (curIdx >= minIdx || curIdx + 1 >= ladder.size) return null
        return ladder[curIdx + 1]
    }

    private suspend fun enforceStorageBudget(protectTrackId: Int? = null) {
        if (!prefs.autoDowngradeEnabled.value) return
        val maxGb = prefs.maxDownloadStorageGb.value
        if (maxGb <= 0) return
        val budgetBytes = maxGb.toLong() * BYTES_PER_GB
        val minQuality = prefs.minDowngradeQuality.value

        optimizeMutex.withLock {
            var currentBytes = dao.getTotalDownloadBytesSync()
            if (currentBytes <= budgetBytes) return@withLock

            val skippedTrackIds = mutableSetOf<Int>()
            var consecutiveFailures = 0

            try {
                while (currentBytes > budgetBytes && consecutiveFailures < 3) {
                    val downloaded = dao.getAllDownloadedTracksSync()
                    val allTracksById = dao.getAllTracksSync().associateBy { it.id }

                    val candidates = downloaded.mapNotNull { dt ->
                        if (dt.trackId == protectTrackId || dt.trackId in skippedTrackIds) return@mapNotNull null
                        val nextQual = nextLowerQuality(dt.quality, minQuality) ?: return@mapNotNull null
                        val tr = allTracksById[dt.trackId]
                        val effectivePlays = maxOf(dt.playCount, tr?.playCount ?: 0)
                        val effectiveLastPlayed = maxOf(dt.lastPlayedAt, tr?.lastPlayedAt ?: 0L)
                        Triple(dt, nextQual, Triple(effectivePlays, effectiveLastPlayed, tr))
                    }.sortedWith(
                        compareBy<Triple<DownloadedTrackEntity, String, Triple<Int, Long, TrackEntity?>>>(
                            { it.third.first }, // Lowest play count first
                            { it.third.second }, // Oldest last played first
                            { -it.first.fileSizeBytes } // Largest file size first
                        )
                    )

                    val pick = candidates.firstOrNull() ?: break
                    val (dt, nextQual, meta) = pick
                    val trackTitle = meta.third?.title ?: "Track #${dt.trackId}"

                    _state.value = _state.value.copy(
                        isOptimizing = true,
                        optimizingStatus = "Optimizing storage: $trackTitle → ${nextQual}k"
                    )

                    val downgradeResult = downgradeDownloadedTrack(dt, nextQual)
                    if (downgradeResult.isSuccess) {
                        consecutiveFailures = 0
                        val savedBytes = downgradeResult.getOrDefault(0L)
                        if (savedBytes <= 0L) {
                            skippedTrackIds.add(dt.trackId)
                        }
                    } else {
                        consecutiveFailures++
                        skippedTrackIds.add(dt.trackId)
                    }

                    currentBytes = dao.getTotalDownloadBytesSync()
                }
            } finally {
                _state.value = _state.value.copy(
                    isOptimizing = false,
                    optimizingStatus = null
                )
            }
        }
    }

    private suspend fun downgradeDownloadedTrack(existing: DownloadedTrackEntity, targetQuality: String): Result<Long> {
        return runCatching {
            val newAudioFile = File(audioDir, "track_${existing.trackId}.mp3")
            val tempFile = File(audioDir, "track_${existing.trackId}_${targetQuality}.mp3.part")

            val audioUrl = api.buildAudioStreamUrl(existing.trackId, targetQuality, download = true)
            val req = Request.Builder().url(audioUrl).get().build()

            api.okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty audio response")
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }

            val newSize = tempFile.length()
            if (newSize <= 0L) {
                tempFile.delete()
                throw IllegalStateException("Empty transcoded file")
            }

            val oldFile = File(existing.localAudioPath)
            val oldSize = existing.fileSizeBytes.takeIf { it > 0L } ?: oldFile.length()

            if (newAudioFile.exists()) newAudioFile.delete()
            if (!tempFile.renameTo(newAudioFile)) {
                tempFile.copyTo(newAudioFile, overwrite = true)
                tempFile.delete()
            }
            if (oldFile.absolutePath != newAudioFile.absolutePath && oldFile.exists()) {
                runCatching { oldFile.delete() }
            }

            dao.upsertDownloadedTrack(
                existing.copy(
                    localAudioPath = newAudioFile.absolutePath,
                    fileSizeBytes = newAudioFile.length(),
                    quality = targetQuality
                )
            )
            (oldSize - newAudioFile.length()).coerceAtLeast(0L)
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

            val existingDl = dao.getDownloadedTrack(track.id)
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
                    downloadedAt = System.currentTimeMillis(),
                    playCount = maxOf(existingDl?.playCount ?: 0, track.playCount),
                    lastPlayedAt = maxOf(existingDl?.lastPlayedAt ?: 0L, track.lastPlayedAt)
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
        private const val BYTES_PER_GB = 1024L * 1024L * 1024L
        private val QUALITY_LADDER = listOf("original", "320", "192", "128", "96")
    }
}
