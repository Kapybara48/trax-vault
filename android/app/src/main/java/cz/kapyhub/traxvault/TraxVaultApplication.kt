package cz.kapyhub.traxvault

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import cz.kapyhub.traxvault.data.local.TraxDatabase
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import cz.kapyhub.traxvault.data.remote.SyncSseClient
import cz.kapyhub.traxvault.data.remote.TraxApiClient
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.download.OfflineDownloadManager
import cz.kapyhub.traxvault.playback.PlayerController

class TraxVaultApplication : Application(), ImageLoaderFactory {

    lateinit var prefs: AppPreferences
        private set
    lateinit var database: TraxDatabase
        private set
    lateinit var apiClient: TraxApiClient
        private set
    lateinit var repository: TraxRepository
        private set
    lateinit var downloadManager: OfflineDownloadManager
        private set
    lateinit var syncClient: SyncSseClient
        private set
    lateinit var playerController: PlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = AppPreferences(this)
        database = TraxDatabase.getInstance(this)
        apiClient = TraxApiClient(prefs)
        repository = TraxRepository(this, database.traxDao(), apiClient, prefs)
        downloadManager = OfflineDownloadManager(this, database.traxDao(), apiClient, prefs)
        syncClient = SyncSseClient(prefs, apiClient)
        playerController = PlayerController(this, repository, syncClient)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { apiClient.okHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_artwork_cache"))
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
