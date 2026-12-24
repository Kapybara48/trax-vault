package cz.kapyhub.traxvault.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "albums")
data class AlbumEntity(
    @PrimaryKey val id: Int,
    val title: String,
    val artist: String,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val isSinglesContainer: Boolean = false
) {
    val isSingles: Boolean
        get() = isSinglesContainer || title.trim().equals("singles", ignoreCase = true)
}

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: Int,
    val albumId: Int,
    val discNumber: Int = 1,
    val trackNumber: Int = 1,
    val title: String,
    val artist: String? = null,
    val durationMs: Long = 0L,
    val format: String = "FLAC",
    val bitrateKbps: Int? = null,
    val sampleRate: Int? = null,
    val bitsPerSample: Int? = null,
    val qualityRating: String? = null,
    val censorship: String? = null,
    val lyricsStatus: String? = null,
    val albumTitle: String = "",
    val albumArtist: String = "",
    val albumCoverUrl: String? = null,
    val albumYear: Int? = null,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L
) {
    val displayArtist: String
        get() = artist?.takeIf { it.isNotBlank() } ?: albumArtist.ifBlank { "Unknown Artist" }

    val fidelityLabel: String
        get() {
            val parts = mutableListOf<String>()
            parts.add(format.uppercase())
            bitrateKbps?.takeIf { it > 0 }?.let { parts.add("$it kbps") }
            if (bitsPerSample != null && sampleRate != null && bitsPerSample > 0 && sampleRate > 0) {
                val khz = String.format("%.1f", sampleRate / 1000.0)
                parts.add("${bitsPerSample}-bit / ${khz} kHz")
            }
            return parts.joinToString(" • ")
        }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: Int,
    val name: String,
    val comment: String? = null,
    val isPublic: Boolean = false,
    val coverUrl: String? = null,
    val songCount: Int = 0,
    val durationMs: Long = 0L
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackOrder"]
)
data class PlaylistTrackEntity(
    val playlistId: Int,
    val trackId: Int,
    val trackOrder: Int
)

@Entity(tableName = "artists")
data class ArtistEntity(
    @PrimaryKey val name: String,
    val albumCount: Int = 0,
    val songCount: Int = 0,
    val coverUrl: String? = null,
    val avatarUrl: String? = null,
    val biography: String? = null,
    val disambiguation: String? = null
)

@Entity(tableName = "downloaded_tracks")
data class DownloadedTrackEntity(
    @PrimaryKey val trackId: Int,
    val albumId: Int,
    val localAudioPath: String,
    val localCoverPath: String? = null,
    val lyricsText: String? = null,
    val lyricsStatus: String? = null,
    val fileSizeBytes: Long = 0L,
    val quality: String = "original",
    val downloadedAt: Long = System.currentTimeMillis(),
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L
)

@Entity(tableName = "pending_listening_events")
data class PendingListeningEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Int,
    val listenedMs: Long,
    val countedPlay: Boolean = false,
    val completed: Boolean = false,
    val skipped: Boolean = false,
    val playedAtIso: String
)
