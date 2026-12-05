package cz.kapyhub.traxvault.data.repository

import cz.kapyhub.traxvault.data.local.AlbumEntity
import cz.kapyhub.traxvault.data.local.ArtistEntity
import cz.kapyhub.traxvault.data.local.DownloadedTrackEntity
import cz.kapyhub.traxvault.data.local.PlaylistEntity
import cz.kapyhub.traxvault.data.local.PlaylistTrackEntity
import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.data.local.TraxDao
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import cz.kapyhub.traxvault.data.remote.LyricsResponse
import cz.kapyhub.traxvault.data.remote.TraxApiClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class TraxRepository(
    private val dao: TraxDao,
    val api: TraxApiClient,
    val prefs: AppPreferences
) {
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncError = MutableStateFlow<String?>(null)
    val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    // Reactive Room streams (instantaneous, 100% offline-first)
    fun observeAlbums(): Flow<List<AlbumEntity>> = dao.observeAlbums()
    fun observeAlbum(albumId: Int): Flow<AlbumEntity?> = dao.observeAlbum(albumId)
    fun observeAlbumsByArtist(artistName: String): Flow<List<AlbumEntity>> = dao.observeAlbumsByArtist(artistName)
    fun observeTracksForAlbum(albumId: Int): Flow<List<TrackEntity>> = dao.observeTracksForAlbum(albumId)
    fun observeTracksForArtist(artistName: String): Flow<List<TrackEntity>> = dao.observeTracksForArtist(artistName)
    fun observeAllTracks(): Flow<List<TrackEntity>> = dao.observeAllTracks()
    fun observePlaylists(): Flow<List<PlaylistEntity>> = dao.observePlaylists()
    fun observePlaylist(playlistId: Int): Flow<PlaylistEntity?> = dao.observePlaylist(playlistId)
    fun observeTracksForPlaylist(playlistId: Int): Flow<List<TrackEntity>> = dao.observeTracksForPlaylist(playlistId)
    fun observeArtists(): Flow<List<ArtistEntity>> = dao.observeArtists()
    fun observeArtist(name: String): Flow<ArtistEntity?> = dao.observeArtist(name)
    fun observeDownloadedTracks(): Flow<List<DownloadedTrackEntity>> = dao.observeDownloadedTracks()
    fun observeDownloadedTrackIds(): Flow<List<Int>> = dao.observeDownloadedTrackIds()
    fun observeTotalDownloadBytes(): Flow<Long> = dao.observeTotalDownloadBytes()

    fun searchAlbums(q: String): Flow<List<AlbumEntity>> = dao.searchAlbums(q)
    fun searchTracks(q: String): Flow<List<TrackEntity>> = dao.searchTracks(q)
    fun searchArtists(q: String): Flow<List<ArtistEntity>> = dao.searchArtists(q)
    fun searchPlaylists(q: String): Flow<List<PlaylistEntity>> = dao.searchPlaylists(q)

    suspend fun getTrackById(id: Int): TrackEntity? = dao.getTrackById(id)
    suspend fun getAllTracksSync(): List<TrackEntity> = dao.getAllTracksSync()
    suspend fun getTracksForAlbumSync(albumId: Int): List<TrackEntity> = dao.getTracksForAlbumSync(albumId)
    suspend fun getTracksForPlaylistSync(playlistId: Int): List<TrackEntity> = dao.getTracksForPlaylistSync(playlistId)
    suspend fun getTracksForArtistSync(artistName: String): List<TrackEntity> = dao.getTracksForArtistSync(artistName)
    suspend fun getDownloadedTrack(trackId: Int): DownloadedTrackEntity? = dao.getDownloadedTrack(trackId)

    suspend fun syncCatalog(): Result<Unit> {
        if (!prefs.isConfigured()) return Result.failure(IllegalStateException("Not configured"))
        if (_isSyncing.value) return Result.success(Unit)
        _isSyncing.value = true
        _lastSyncError.value = null
        return try {
            val result = api.fetchCatalog()
            result.onSuccess { catalog ->
                val albumEntities = catalog.albums.map {
                    AlbumEntity(
                        id = it.id,
                        title = it.title,
                        artist = it.artist,
                        releaseYear = it.releaseYear,
                        genre = it.genre,
                        coverUrl = it.coverUrl,
                        trackCount = it.trackCount
                    )
                }
                val trackEntities = catalog.tracks.map {
                    TrackEntity(
                        id = it.id,
                        albumId = it.albumId,
                        discNumber = it.discNumber ?: 1,
                        trackNumber = it.trackNumber ?: 1,
                        title = it.title,
                        artist = it.artist,
                        durationMs = it.durationMs ?: 0L,
                        format = it.format ?: "FLAC",
                        bitrateKbps = it.bitrateKbps,
                        sampleRate = it.sampleRate,
                        bitsPerSample = it.bitsPerSample,
                        qualityRating = it.qualityRating,
                        censorship = it.censorship,
                        lyricsStatus = it.lyrics,
                        albumTitle = it.albumTitle ?: "",
                        albumArtist = it.albumArtist ?: "",
                        albumCoverUrl = it.albumCoverUrl,
                        albumYear = it.albumYear
                    )
                }
                val playlistEntities = catalog.playlists.map {
                    PlaylistEntity(
                        id = it.id,
                        name = it.name,
                        comment = it.comment,
                        isPublic = it.isPublic,
                        coverUrl = it.coverUrl,
                        songCount = it.songCount,
                        durationMs = it.durationMs
                    )
                }
                val playlistTrackEntities = catalog.playlists.flatMap { pl ->
                    pl.trackIds.mapIndexed { idx, trackId ->
                        PlaylistTrackEntity(
                            playlistId = pl.id,
                            trackId = trackId,
                            trackOrder = idx
                        )
                    }
                }
                val artistEntities = catalog.artists.map {
                    ArtistEntity(
                        name = it.name,
                        albumCount = it.albumCount,
                        songCount = it.songCount,
                        coverUrl = it.coverUrl,
                        avatarUrl = it.avatarUrl,
                        biography = it.biography,
                        disambiguation = it.disambiguation
                    )
                }

                dao.replaceCatalog(
                    albums = albumEntities,
                    tracks = trackEntities,
                    playlists = playlistEntities,
                    playlistTracks = playlistTrackEntities,
                    artists = artistEntities
                )
                prefs.updateServerVersion(catalog.serverVersion)
                prefs.updateLastSyncedAt(System.currentTimeMillis())
            }.onFailure { err ->
                _lastSyncError.value = err.message ?: "Offline"
            }
            result.map { Unit }
        } finally {
            _isSyncing.value = false
        }
    }

    suspend fun getLyrics(trackId: Int): Pair<String, String?> {
        // 1. Check offline downloaded lyrics first (instant & works without internet)
        val offline = dao.getDownloadedTrack(trackId)
        if (offline != null && (!offline.lyricsText.isNullOrBlank() || offline.lyricsStatus == "instrumental")) {
            return (offline.lyricsText ?: "") to offline.lyricsStatus
        }
        // 2. Fallback to network API
        val remote = api.fetchTrackLyrics(trackId).getOrNull()
        if (remote != null) {
            return remote.lyricsText to (remote.lyricsStatus ?: remote.status)
        }
        return "" to null
    }

    suspend fun resolveAudioUri(track: TrackEntity): Pair<String, Boolean> {
        val downloaded = dao.getDownloadedTrack(track.id)
        if (downloaded != null) {
            val file = File(downloaded.localAudioPath)
            if (file.exists() && file.length() > 0) {
                return file.toURI().toString() to true
            }
        }
        val streamUrl = api.buildAudioStreamUrl(track.id, prefs.streamingQuality.value, download = false)
        return streamUrl to false
    }

    fun resolveCoverModel(coverUrl: String?, localCoverPath: String? = null): Any? {
        if (!localCoverPath.isNullOrBlank()) {
            val file = File(localCoverPath)
            if (file.exists() && file.length() > 0) return file
        }
        return api.resolveFullUrl(coverUrl)
    }

    // Playlist mutations (mutate on server then refresh catalog)
    suspend fun createPlaylist(name: String, comment: String?, trackIds: List<Int> = emptyList()): Result<Int> {
        return api.createPlaylist(name, comment, trackIds).also {
            if (it.isSuccess) syncCatalog()
        }
    }

    suspend fun updatePlaylistInfo(playlistId: Int, name: String, comment: String?): Result<Unit> {
        return api.updatePlaylistInfo(playlistId, name, comment).also {
            if (it.isSuccess) syncCatalog()
        }
    }

    suspend fun deletePlaylist(playlistId: Int): Result<Unit> {
        return api.deletePlaylist(playlistId).also {
            if (it.isSuccess) {
                dao.clearPlaylistTracksForPlaylist(playlistId)
                dao.deletePlaylistById(playlistId)
                syncCatalog()
            }
        }
    }

    suspend fun addTrackToPlaylist(playlistId: Int, trackId: Int): Result<Unit> {
        return api.addTracksToPlaylist(playlistId, listOf(trackId)).also {
            if (it.isSuccess) syncCatalog()
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: Int, trackIndex: Int): Result<Unit> {
        return api.removeTrackFromPlaylist(playlistId, trackIndex).also {
            if (it.isSuccess) syncCatalog()
        }
    }

    suspend fun reorderPlaylistTracks(playlistId: Int, trackIds: List<Int>): Result<Unit> {
        return api.reorderPlaylistTracks(playlistId, trackIds).also {
            if (it.isSuccess) syncCatalog()
        }
    }
}
