package cz.kapyhub.traxvault.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AuthStatusResponse(
    val authDisabled: Boolean = false,
    val authenticated: Boolean = false,
    val user: ApiUser? = null,
    val serverVersion: String = ""
)

@Serializable
data class ApiUser(
    val id: Int = 1,
    val username: String = "admin",
    val role: String = "user"
)

@Serializable
data class LoginResponse(
    val success: Boolean = false,
    val error: String? = null,
    val token: String? = null,
    val user: ApiUser? = null
)

@Serializable
data class MobileCatalogResponse(
    val serverVersion: String = "",
    val syncedAt: Long = 0L,
    val albums: List<ApiAlbum> = emptyList(),
    val tracks: List<ApiTrack> = emptyList(),
    val playlists: List<ApiPlaylist> = emptyList(),
    val artists: List<ApiArtist> = emptyList()
)

@Serializable
data class ApiAlbum(
    val id: Int,
    val title: String,
    val artist: String = "Unknown Artist",
    @SerialName("release_year") val releaseYear: Int? = null,
    val genre: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("is_singles_container") val isSinglesContainer: Boolean = false
)

@Serializable
data class ApiTrack(
    val id: Int,
    @SerialName("album_id") val albumId: Int,
    @SerialName("disc_number") val discNumber: Int? = 1,
    @SerialName("track_number") val trackNumber: Int? = 1,
    val title: String,
    val artist: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = 0L,
    val format: String? = "FLAC",
    @SerialName("bitrate_kbps") val bitrateKbps: Int? = null,
    @SerialName("sample_rate") val sampleRate: Int? = null,
    @SerialName("bits_per_sample") val bitsPerSample: Int? = null,
    @SerialName("quality_rating") val qualityRating: String? = null,
    val censorship: String? = null,
    val lyrics: String? = null,
    @SerialName("album_title") val albumTitle: String? = "",
    @SerialName("album_artist") val albumArtist: String? = "",
    @SerialName("album_cover_url") val albumCoverUrl: String? = null,
    @SerialName("album_year") val albumYear: Int? = null,
    @SerialName("play_count") val playCount: Int = 0,
    @SerialName("last_played_at") val lastPlayedAt: String? = null
)

@Serializable
data class ApiPlaylist(
    val id: Int,
    val name: String,
    val comment: String? = null,
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("song_count") val songCount: Int = 0,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("track_ids") val trackIds: List<Int> = emptyList()
)

@Serializable
data class ApiArtist(
    val name: String,
    @SerialName("album_count") val albumCount: Int = 0,
    @SerialName("song_count") val songCount: Int = 0,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val biography: String? = null,
    val disambiguation: String? = null
)

@Serializable
data class LyricsResponse(
    val success: Boolean = false,
    @SerialName("lyrics_text") val lyricsText: String = "",
    @SerialName("lyrics_status") val lyricsStatus: String? = null,
    val status: String? = null
)

@Serializable
data class SyncDevice(
    val deviceId: String = "",
    val deviceName: String = "",
    val userId: Int = 0,
    val username: String = "",
    val isAudioOutput: Boolean = false,
    val isStandalone: Boolean = false,
    val volume: Float = 1f,
    val isOnline: Boolean = true
)

@Serializable
data class SyncPlaybackState(
    val trackId: Int? = null,
    val isPlaying: Boolean = false,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val updatedAtMs: Long = 0L,
    val updatedByDeviceId: String? = null,
    val queueTrackIds: List<Int> = emptyList(),
    val queueIndex: Int = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: String = "off"
)

@Serializable
data class SyncRoomInfo(
    val code: String = "",
    val name: String = "",
    val type: String = "personal",
    val hostUserId: Int = 0,
    val hostUsername: String = "",
    val isPublic: Boolean = false,
    val guestsCanControl: Boolean = false,
    val devices: List<SyncDevice> = emptyList(),
    val state: SyncPlaybackState? = null
)

@Serializable
data class SyncSnapshot(
    val serverNowMs: Long = 0L,
    val activeRoom: SyncRoomInfo? = null,
    val myDevices: List<SyncDevice> = emptyList(),
    val publicRooms: List<SyncRoomInfo> = emptyList()
)

@Serializable
data class StatsOverview(
    val totalListenedMs: Long = 0L,
    val totalPlays: Int = 0,
    val completedPlays: Int = 0,
    val skippedPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val uniqueAlbums: Int = 0,
    val uniqueArtists: Int = 0,
    val activeDays: Int = 0,
    val dailyAvgMs: Long = 0L,
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val completionRate: Int = 0,
    val skipRate: Int = 0,
    val listenerPersona: String = "Ready to Listen",
    val peakHour: Int = 0
)

@Serializable
data class StatsFidelity(
    val hiResMs: Long = 0L,
    val losslessMs: Long = 0L,
    val lossyMs: Long = 0L
)

@Serializable
data class StatsTopSong(
    val trackId: Int = 0,
    val albumId: Int = 0,
    val title: String = "",
    val artist: String = "",
    val albumTitle: String = "",
    val coverUrl: String? = null,
    val format: String = "FLAC",
    val durationMs: Long? = null,
    val listenedMs: Long = 0L,
    val playCount: Int = 0
)

@Serializable
data class StatsTopArtist(
    val artist: String = "",
    val listenedMs: Long = 0L,
    val playCount: Int = 0,
    val uniqueTracks: Int = 0,
    val avatarUrl: String? = null,
    val fallbackCoverUrl: String? = null
)

@Serializable
data class StatsTopAlbum(
    val albumId: Int = 0,
    val title: String = "",
    val artist: String = "",
    val coverUrl: String? = null,
    val listenedMs: Long = 0L,
    val playCount: Int = 0
)

@Serializable
data class StatsTopGenre(
    val genre: String = "",
    val listenedMs: Long = 0L,
    val playCount: Int = 0
)

@Serializable
data class StatsRecentPlay(
    val eventId: Long = 0L,
    val trackId: Int = 0,
    val albumId: Int = 0,
    val title: String = "",
    val artist: String = "",
    val albumTitle: String = "",
    val coverUrl: String? = null,
    val listenedMs: Long = 0L,
    val source: String = "web",
    val playedAt: String = ""
)

@Serializable
data class UserStatsResponse(
    val range: String = "30d",
    val scope: String = "me",
    val overview: StatsOverview = StatsOverview(),
    val fidelity: StatsFidelity = StatsFidelity(),
    val topSongs: List<StatsTopSong> = emptyList(),
    val topArtists: List<StatsTopArtist> = emptyList(),
    val topAlbums: List<StatsTopAlbum> = emptyList(),
    val topGenres: List<StatsTopGenre> = emptyList(),
    val recentPlays: List<StatsRecentPlay> = emptyList()
)
