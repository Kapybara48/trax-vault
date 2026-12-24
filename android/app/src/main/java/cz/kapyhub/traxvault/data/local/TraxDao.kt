package cz.kapyhub.traxvault.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TraxDao {
    // --- Albums ---
    @Query("SELECT * FROM albums ORDER BY artist COLLATE NOCASE ASC, releaseYear ASC, title COLLATE NOCASE ASC")
    fun observeAlbums(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE id = :albumId LIMIT 1")
    fun observeAlbum(albumId: Int): Flow<AlbumEntity?>

    @Query("SELECT * FROM albums WHERE id = :albumId LIMIT 1")
    suspend fun getAlbumById(albumId: Int): AlbumEntity?

    @Query("SELECT * FROM albums WHERE LOWER(artist) = LOWER(:artistName) ORDER BY releaseYear ASC, title COLLATE NOCASE ASC")
    fun observeAlbumsByArtist(artistName: String): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' ORDER BY title COLLATE NOCASE ASC LIMIT 40")
    fun searchAlbums(query: String): Flow<List<AlbumEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbums(albums: List<AlbumEntity>)

    @Query("DELETE FROM albums")
    suspend fun clearAlbums()

    // --- Tracks ---
    @Query("SELECT * FROM tracks ORDER BY albumArtist COLLATE NOCASE ASC, albumYear ASC, albumTitle COLLATE NOCASE ASC, discNumber ASC, trackNumber ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSync(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE albumId = :albumId ORDER BY discNumber ASC, trackNumber ASC")
    fun observeTracksForAlbum(albumId: Int): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE albumId = :albumId ORDER BY discNumber ASC, trackNumber ASC")
    suspend fun getTracksForAlbumSync(albumId: Int): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE LOWER(albumArtist) = LOWER(:artistName) OR LOWER(artist) = LOWER(:artistName) ORDER BY albumYear ASC, albumTitle COLLATE NOCASE ASC, discNumber ASC, trackNumber ASC")
    fun observeTracksForArtist(artistName: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE LOWER(albumArtist) = LOWER(:artistName) OR LOWER(artist) = LOWER(:artistName) ORDER BY albumYear ASC, albumTitle COLLATE NOCASE ASC, discNumber ASC, trackNumber ASC")
    suspend fun getTracksForArtistSync(artistName: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: Int): TrackEntity?

    @Query("SELECT * FROM tracks WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR albumTitle LIKE '%' || :query || '%' OR albumArtist LIKE '%' || :query || '%' ORDER BY title COLLATE NOCASE ASC LIMIT 60")
    fun searchTracks(query: String): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<TrackEntity>)

    @Query("DELETE FROM tracks")
    suspend fun clearTracks()

    // --- Playlists ---
    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE ASC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: Int): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON pt.trackId = t.id
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.trackOrder ASC
        """
    )
    fun observeTracksForPlaylist(playlistId: Int): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON pt.trackId = t.id
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.trackOrder ASC
        """
    )
    suspend fun getTracksForPlaylistSync(playlistId: Int): List<TrackEntity>

    @Query("SELECT * FROM playlists WHERE name LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE ASC LIMIT 30")
    fun searchPlaylists(query: String): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylists(playlists: List<PlaylistEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracks(items: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlists")
    suspend fun clearPlaylists()

    @Query("DELETE FROM playlist_tracks")
    suspend fun clearPlaylistTracks()

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracksForPlaylist(playlistId: Int)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylistById(playlistId: Int)

    // --- Artists ---
    @Query("SELECT * FROM artists ORDER BY name COLLATE NOCASE ASC")
    fun observeArtists(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    fun observeArtist(name: String): Flow<ArtistEntity?>

    @Query("SELECT * FROM artists WHERE name LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE ASC LIMIT 30")
    fun searchArtists(query: String): Flow<List<ArtistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArtists(artists: List<ArtistEntity>)

    @Query("DELETE FROM artists")
    suspend fun clearArtists()

    // --- Atomic Catalog Replace ---
    @Transaction
    suspend fun replaceCatalog(
        albums: List<AlbumEntity>,
        tracks: List<TrackEntity>,
        playlists: List<PlaylistEntity>,
        playlistTracks: List<PlaylistTrackEntity>,
        artists: List<ArtistEntity>
    ) {
        clearPlaylistTracks()
        clearPlaylists()
        clearTracks()
        clearAlbums()
        clearArtists()
        insertAlbums(albums)
        insertTracks(tracks)
        insertPlaylists(playlists)
        insertPlaylistTracks(playlistTracks)
        insertArtists(artists)
    }

    // --- Offline Downloads (Preserved across catalog refreshes!) ---
    @Query("SELECT * FROM downloaded_tracks")
    fun observeDownloadedTracks(): Flow<List<DownloadedTrackEntity>>

    @Query("SELECT trackId FROM downloaded_tracks")
    fun observeDownloadedTrackIds(): Flow<List<Int>>

    @Query("SELECT * FROM downloaded_tracks WHERE trackId = :trackId LIMIT 1")
    suspend fun getDownloadedTrack(trackId: Int): DownloadedTrackEntity?

    @Query("SELECT * FROM downloaded_tracks WHERE albumId = :albumId")
    suspend fun getDownloadedTracksForAlbum(albumId: Int): List<DownloadedTrackEntity>

    @Query("SELECT * FROM downloaded_tracks")
    suspend fun getAllDownloadedTracksSync(): List<DownloadedTrackEntity>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM downloaded_tracks")
    fun observeTotalDownloadBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM downloaded_tracks")
    suspend fun getTotalDownloadBytesSync(): Long

    @Query("UPDATE downloaded_tracks SET playCount = playCount + 1, lastPlayedAt = :playedAt WHERE trackId = :trackId")
    suspend fun recordDownloadedTrackPlay(trackId: Int, playedAt: Long)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :playedAt WHERE id = :trackId")
    suspend fun recordTrackPlay(trackId: Int, playedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadedTrack(entity: DownloadedTrackEntity)

    @Query("DELETE FROM downloaded_tracks WHERE trackId = :trackId")
    suspend fun deleteDownloadedTrack(trackId: Int)

    @Query("DELETE FROM downloaded_tracks WHERE albumId = :albumId")
    suspend fun deleteDownloadedTracksForAlbum(albumId: Int)

    @Query("DELETE FROM downloaded_tracks")
    suspend fun clearAllDownloadedTracks()

    // --- Offline Listening Stats Queue ---
    @Insert
    suspend fun insertPendingListeningEvent(event: PendingListeningEventEntity)

    @Query("SELECT * FROM pending_listening_events ORDER BY id ASC LIMIT 150")
    suspend fun getPendingListeningEvents(): List<PendingListeningEventEntity>

    @Query("DELETE FROM pending_listening_events WHERE id IN (:ids)")
    suspend fun deletePendingListeningEvents(ids: List<Long>)
}
