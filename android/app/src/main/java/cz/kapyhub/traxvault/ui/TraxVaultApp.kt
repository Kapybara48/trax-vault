package cz.kapyhub.traxvault.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cz.kapyhub.traxvault.TraxVaultApplication
import cz.kapyhub.traxvault.ui.components.DownloadProgressPill
import cz.kapyhub.traxvault.ui.components.DownloadsManagerSheet
import cz.kapyhub.traxvault.ui.components.MiniPlayerBar
import cz.kapyhub.traxvault.ui.screens.AlbumDetailScreen
import cz.kapyhub.traxvault.ui.screens.ArtistDetailScreen
import cz.kapyhub.traxvault.ui.screens.ConnectScreen
import cz.kapyhub.traxvault.ui.screens.LibraryScreen
import cz.kapyhub.traxvault.ui.screens.NowPlayingSheet
import cz.kapyhub.traxvault.ui.screens.PlaylistDetailScreen
import cz.kapyhub.traxvault.ui.screens.SearchScreen
import cz.kapyhub.traxvault.ui.screens.SettingsScreen
import cz.kapyhub.traxvault.ui.screens.StatsScreen
import cz.kapyhub.traxvault.ui.screens.SyncScreen
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianSurface
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TraxVaultTheme

@Composable
fun TraxVaultApp(app: TraxVaultApplication) {
    val themeSurface by app.prefs.themeSurface.collectAsState()
    val themeAccent by app.prefs.themeAccent.collectAsState()

    TraxVaultTheme(surfaceId = themeSurface, accentId = themeAccent) {
        var isConfigured by remember { mutableStateOf(app.prefs.isConfigured()) }
        var isOfflineMode by remember { mutableStateOf(false) }

        if (!isConfigured && !isOfflineMode) {
            ConnectScreen(
                repository = app.repository,
                onConnected = {
                    isOfflineMode = false
                    isConfigured = true
                },
                onEnterOfflineMode = {
                    isOfflineMode = true
                }
            )
            return@TraxVaultTheme
        }

        // Background catalog sync & automatic Live Sync connection on launch (only when signed in)
        LaunchedEffect(isConfigured) {
            if (isConfigured) {
                app.syncClient.connect()
                app.repository.syncCatalog()
            }
        }

        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: "library"

        val playerState by app.playerController.state.collectAsState()
        val downloadState by app.downloadManager.state.collectAsState()
        val downloadedTracks by app.repository.observeDownloadedTracks().collectAsState(initial = emptyList())
        val totalDownloadBytes by app.repository.observeTotalDownloadBytes().collectAsState(initial = 0L)

        var showNowPlaying by remember { mutableStateOf(false) }
        var showDownloadsSheet by remember { mutableStateOf(false) }
        var lastBackPressMs by remember { mutableLongStateOf(0L) }
        val context = LocalContext.current

        // Double-back on root Library screen to prevent accidental exit
        BackHandler(enabled = !showNowPlaying && !showDownloadsSheet && currentRoute == "library") {
            val now = System.currentTimeMillis()
            if (now - lastBackPressMs < 2000L) {
                (context as? android.app.Activity)?.finish()
            } else {
                lastBackPressMs = now
                Toast.makeText(context, "Press back again to exit", Toast.LENGTH_SHORT).show()
            }
        }

        val currentTrackCoverModel = remember(playerState.currentTrack, downloadedTracks) {
            val tr = playerState.currentTrack
            if (tr == null) null
            else {
                val localCover = downloadedTracks.firstOrNull { it.trackId == tr.id }?.localCoverPath
                app.repository.resolveAlbumCoverModel(tr.albumId, tr.albumCoverUrl, localCover)
            }
        }

        Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
            Scaffold(
                containerColor = ObsidianBg,
                bottomBar = {
                    Column(modifier = Modifier.background(ObsidianSurface)) {
                        DownloadProgressPill(
                            state = downloadState,
                            onClick = { showDownloadsSheet = true }
                        )
                        MiniPlayerBar(
                            state = playerState,
                            coverModel = currentTrackCoverModel,
                            onExpand = { showNowPlaying = true },
                            onTogglePlay = { app.playerController.togglePlayPause() },
                            onSkipNext = { app.playerController.skipNext() }
                        )
                        NavigationBar(containerColor = ObsidianSurface) {
                            val navItems = listOf(
                                Triple("library", "Library", Icons.Rounded.LibraryMusic),
                                Triple("search", "Search", Icons.Rounded.Search),
                                Triple("sync", "Sync", Icons.Rounded.Sync),
                                Triple("settings", "Settings", Icons.Rounded.Settings)
                            )
                            navItems.forEach { (route, label, icon) ->
                                val selected = currentRoute == route ||
                                    (route == "library" && (currentRoute.startsWith("album/") || currentRoute.startsWith("artist/") || currentRoute.startsWith("playlist/")))
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (currentRoute != route) {
                                            navController.navigate(route) {
                                                popUpTo("library") { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, fontSize = 11.sp) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = EmeraldBright,
                                        selectedTextColor = EmeraldBright,
                                        indicatorColor = EmeraldDark,
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = "library",
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(bottom = innerPadding.calculateBottomPadding())
                ) {
                    composable("library") {
                        LibraryScreen(
                            repository = app.repository,
                            downloadManager = app.downloadManager,
                            onOpenAlbum = { id -> navController.navigate("album/$id") },
                            onOpenArtist = { name -> navController.navigate("artist/${Uri.encode(name)}") },
                            onOpenPlaylist = { id -> navController.navigate("playlist/$id") },
                            onOpenStats = { navController.navigate("stats") },
                            initialOfflineOnly = !isConfigured
                        )
                    }
                    composable("stats") {
                        StatsScreen(
                            repository = app.repository,
                            playerController = app.playerController,
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { id -> navController.navigate("album/$id") },
                            onOpenArtist = { name -> navController.navigate("artist/${Uri.encode(name)}") }
                        )
                    }
                    composable("search") {
                        SearchScreen(
                            repository = app.repository,
                            playerController = app.playerController,
                            downloadManager = app.downloadManager,
                            onOpenAlbum = { id -> navController.navigate("album/$id") },
                            onOpenArtist = { name -> navController.navigate("artist/${Uri.encode(name)}") },
                            onOpenPlaylist = { id -> navController.navigate("playlist/$id") }
                        )
                    }
                    composable("sync") {
                        SyncScreen(
                            syncClient = app.syncClient,
                            prefs = app.prefs
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            repository = app.repository,
                            downloadManager = app.downloadManager,
                            playerController = app.playerController,
                            onOpenDownloadsManager = { showDownloadsSheet = true },
                            isOfflineMode = !isConfigured,
                            onSignOut = {
                                app.syncClient.disconnect()
                                isOfflineMode = false
                                isConfigured = false
                            }
                        )
                    }
                    composable(
                        route = "album/{albumId}",
                        arguments = listOf(navArgument("albumId") { type = NavType.IntType })
                    ) { entry ->
                        val albumId = entry.arguments?.getInt("albumId") ?: 0
                        AlbumDetailScreen(
                            albumId = albumId,
                            repository = app.repository,
                            playerController = app.playerController,
                            downloadManager = app.downloadManager,
                            onBack = { navController.popBackStack() },
                            onOpenArtist = { name -> navController.navigate("artist/${Uri.encode(name)}") }
                        )
                    }
                    composable(
                        route = "artist/{artistName}",
                        arguments = listOf(navArgument("artistName") { type = NavType.StringType })
                    ) { entry ->
                        val artistName = Uri.decode(entry.arguments?.getString("artistName") ?: "")
                        ArtistDetailScreen(
                            artistName = artistName,
                            repository = app.repository,
                            playerController = app.playerController,
                            downloadManager = app.downloadManager,
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { id -> navController.navigate("album/$id") }
                        )
                    }
                    composable(
                        route = "playlist/{playlistId}",
                        arguments = listOf(navArgument("playlistId") { type = NavType.IntType })
                    ) { entry ->
                        val playlistId = entry.arguments?.getInt("playlistId") ?: 0
                        PlaylistDetailScreen(
                            playlistId = playlistId,
                            repository = app.repository,
                            playerController = app.playerController,
                            downloadManager = app.downloadManager,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }

            // Full-Screen Now Playing Sheet Overlay
            AnimatedVisibility(
                visible = showNowPlaying && playerState.currentTrack != null,
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it })
            ) {
                NowPlayingSheet(
                    state = playerState,
                    coverModel = currentTrackCoverModel,
                    playerController = app.playerController,
                    onDismiss = { showNowPlaying = false },
                    onOpenAlbum = { albumId ->
                        showNowPlaying = false
                        if (albumId > 0) {
                            val currentAlbumId = backStackEntry?.arguments?.getInt("albumId")
                            if (!(currentRoute == "album/{albumId}" && currentAlbumId == albumId)) {
                                navController.navigate("album/$albumId") {
                                    launchSingleTop = true
                                }
                            }
                        }
                    },
                    onReportLyricsIssue = { trackId, reason, note ->
                        app.repository.reportLyricsIssue(trackId, reason, note)
                    }
                )
            }

            if (showDownloadsSheet) {
                DownloadsManagerSheet(
                    state = downloadState,
                    totalDownloadedCount = downloadedTracks.size,
                    totalDownloadedBytes = totalDownloadBytes,
                    onDismiss = { showDownloadsSheet = false },
                    onRetryFailed = { app.downloadManager.retryFailed() },
                    onCancelAll = { app.downloadManager.cancelAll() },
                    onClearAll = { app.downloadManager.deleteAllDownloads() }
                )
            }
        }
    }
}
