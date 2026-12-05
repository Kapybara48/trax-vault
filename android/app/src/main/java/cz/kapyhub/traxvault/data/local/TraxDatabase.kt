package cz.kapyhub.traxvault.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AlbumEntity::class,
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        ArtistEntity::class,
        DownloadedTrackEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class TraxDatabase : RoomDatabase() {
    abstract fun traxDao(): TraxDao

    companion object {
        @Volatile
        private var INSTANCE: TraxDatabase? = null

        fun getInstance(context: Context): TraxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TraxDatabase::class.java,
                    "traxvault_native.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
