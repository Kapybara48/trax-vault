package cz.kapyhub.traxvault.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.BuildConfig
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.download.OfflineDownloadManager
import cz.kapyhub.traxvault.playback.PlayerController
import cz.kapyhub.traxvault.ui.components.ConfirmDeleteDialog
import cz.kapyhub.traxvault.ui.components.formatBytes
import cz.kapyhub.traxvault.ui.theme.AmberAccent
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.THEME_ACCENTS
import cz.kapyhub.traxvault.ui.theme.THEME_BUNDLES
import cz.kapyhub.traxvault.ui.theme.THEME_SURFACES
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    repository: TraxRepository,
    downloadManager: OfflineDownloadManager,
    playerController: PlayerController,
    onOpenDownloadsManager: () -> Unit,
    onSignOut: () -> Unit,
    isOfflineMode: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serverUrl by repository.prefs.serverUrl.collectAsState()
    val username by repository.prefs.username.collectAsState()
    val serverVersion by repository.prefs.serverVersion.collectAsState()
    val streamingQuality by repository.prefs.streamingQuality.collectAsState()
    val mobileStreamingQuality by repository.prefs.mobileStreamingQuality.collectAsState()
    val downloadQuality by repository.prefs.downloadQuality.collectAsState()
    val maxDownloadStorageGb by repository.prefs.maxDownloadStorageGb.collectAsState()
    val autoDowngradeEnabled by repository.prefs.autoDowngradeEnabled.collectAsState()
    val minDowngradeQuality by repository.prefs.minDowngradeQuality.collectAsState()
    val dlState by downloadManager.state.collectAsState()
    val albumGridColumns by repository.prefs.albumGridColumns.collectAsState()
    val themeSurface by repository.prefs.themeSurface.collectAsState()
    val themeAccent by repository.prefs.themeAccent.collectAsState()
    val pauseOnMute by repository.prefs.pauseOnMute.collectAsState()
    val isSyncing by repository.isSyncing.collectAsState()
    val downloadedTracks by repository.observeDownloadedTracks().collectAsState(initial = emptyList())
    val totalDownloadBytes by repository.observeTotalDownloadBytes().collectAsState(initial = 0L)
    val (activeNetLabel, activeQualValue) = remember(streamingQuality, mobileStreamingQuality) {
        repository.getActiveStreamingQuality()
    }

    val qualityOptions = listOf(
        "original" to "Original",
        "320" to "320k",
        "192" to "192k",
        "128" to "128k"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)

        // Connection & Versions Card
        SettingsCard(title = "Server & App Info") {
            InfoRow("Server URL", serverUrl.ifBlank { "Not configured" })
            InfoRow("Account", username.ifBlank { "Guest / Auth Disabled" })
            InfoRow("Native App Version", "v${BuildConfig.VERSION_NAME} (Native Compose + Media3)")
            InfoRow("Server Version", if (serverVersion.isNotBlank()) "v$serverVersion" else "Unknown")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { scope.launch { repository.syncCatalog() } },
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = ObsidianBg)
                    Spacer(Modifier.width(4.dp))
                    Text(if (isSyncing) "Syncing..." else "Sync Library", color = ObsidianBg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        if (serverUrl.isNotBlank()) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(serverUrl)))
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, null, tint = EmeraldBright)
                    Spacer(Modifier.width(4.dp))
                    Text("Web Admin", color = TextPrimary, fontSize = 12.sp)
                }
            }
        }

        // Appearance & Theme Card (matching Web App presets)
        SettingsCard(title = "Appearance & Theme") {
            Text(
                "Pick a full theme preset or mix any background surface with any accent color.",
                color = TextSecondary,
                fontSize = 11.sp
            )

            Spacer(Modifier.height(2.dp))
            Text("Theme Presets", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                THEME_BUNDLES.forEach { bundle ->
                    val isSelected = themeSurface == bundle.surfaceId && themeAccent == bundle.accentId
                    val surfaceColor = THEME_SURFACES.firstOrNull { it.id == bundle.surfaceId }?.surface ?: ObsidianCard
                    val accentColor = THEME_ACCENTS.firstOrNull { it.id == bundle.accentId }?.primary ?: EmeraldPrimary
                    FilterChip(
                        selected = isSelected,
                        onClick = { repository.prefs.applyThemePreset(bundle.surfaceId, bundle.accentId) },
                        leadingIcon = {
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(surfaceColor)
                                        .border(1.dp, ObsidianBorder, CircleShape)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(accentColor)
                                )
                            }
                        },
                        label = { Text(bundle.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            Spacer(Modifier.height(2.dp))
            Text("Accent Color", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                THEME_ACCENTS.forEach { accent ->
                    FilterChip(
                        selected = themeAccent == accent.id,
                        onClick = { repository.prefs.setThemeAccent(accent.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(accent.primary)
                            )
                        },
                        label = { Text(accent.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            Spacer(Modifier.height(2.dp))
            Text("Background Surface", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                THEME_SURFACES.forEach { surface ->
                    FilterChip(
                        selected = themeSurface == surface.id,
                        onClick = { repository.prefs.setThemeSurface(surface.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(surface.surface)
                                    .border(1.dp, ObsidianBorder, CircleShape)
                            )
                        },
                        label = { Text(surface.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            if (themeSurface != "obsidian" || themeAccent != "emerald") {
                OutlinedButton(
                    onClick = { repository.prefs.resetTheme() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reset to Default Theme", color = TextSecondary, fontSize = 11.sp)
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                "Album Grid Columns",
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(2, 3, 4).forEach { cols ->
                    FilterChip(
                        selected = albumGridColumns == cols,
                        onClick = { repository.prefs.setAlbumGridColumns(cols) },
                        label = { Text("$cols Columns", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }
        }

        // Playback Behavior Card
        SettingsCard(title = "Playback") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "Pause on Mute",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Pause when phone volume hits 0 and resume when turned back up (skipped during Live Sync).",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = pauseOnMute,
                    onCheckedChange = { repository.prefs.setPauseOnMute(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianBg,
                        checkedTrackColor = EmeraldPrimary,
                        uncheckedThumbColor = Color(0xFFD4D4D8),
                        uncheckedTrackColor = Color(0xFF3F3F46),
                        uncheckedBorderColor = Color(0xFF71717A)
                    )
                )
            }
        }

        // Streaming Quality Card (Wi-Fi vs Mobile Data)
        SettingsCard(title = "Streaming Audio Quality") {
            val activeLabel = qualityOptions.firstOrNull { it.first == activeQualValue }?.second ?: activeQualValue
            Text(
                "Choose separate bitrates for Wi-Fi and Mobile Data. Active now: $activeNetLabel ($activeLabel)",
                color = TextSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(4.dp))
            Text("Wi-Fi Quality", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                qualityOptions.forEach { (value, label) ->
                    FilterChip(
                        selected = streamingQuality == value,
                        onClick = { repository.prefs.setStreamingQuality(value) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Mobile Data Quality", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                qualityOptions.forEach { (value, label) ->
                    FilterChip(
                        selected = mobileStreamingQuality == value,
                        onClick = { repository.prefs.setMobileStreamingQuality(value) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }
        }

        // Download Quality Card
        SettingsCard(title = "Offline Download Quality") {
            Text(
                "Format used when downloading albums or playlists to your phone.",
                color = TextSecondary,
                fontSize = 11.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                qualityOptions.forEach { (value, label) ->
                    FilterChip(
                        selected = downloadQuality == value,
                        onClick = { repository.prefs.setDownloadQuality(value) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark,
                            selectedLabelColor = EmeraldBright,
                            containerColor = ObsidianBg,
                            labelColor = TextSecondary
                        )
                    )
                }
            }
        }

        // Offline Storage & Smart Budget Card
        SettingsCard(title = "Offline Storage & Smart Budget") {
            val budgetBytes = maxDownloadStorageGb.toLong() * 1024L * 1024L * 1024L
            val overBudget = maxDownloadStorageGb > 0 && totalDownloadBytes > budgetBytes
            val qualitySummary = remember(downloadedTracks) {
                downloadedTracks
                    .groupingBy { it.quality.lowercase() }
                    .eachCount()
                    .entries
                    .sortedBy {
                        when (it.key) {
                            "original" -> 0
                            "320" -> 1
                            "192" -> 2
                            "128" -> 3
                            "96" -> 4
                            else -> 5
                        }
                    }
                    .joinToString(" • ") { (q, cnt) ->
                        val label = if (q == "original") "Original" else "${q}k"
                        "$cnt $label"
                    }
            }

            InfoRow("Downloaded Tracks", "${downloadedTracks.size} tracks")
            InfoRow(
                "Storage Used",
                if (maxDownloadStorageGb > 0) "${formatBytes(totalDownloadBytes)} / $maxDownloadStorageGb GB"
                else formatBytes(totalDownloadBytes)
            )
            if (qualitySummary.isNotBlank()) {
                Text(qualitySummary, color = TextMuted, fontSize = 11.sp)
            }

            if (maxDownloadStorageGb > 0 && budgetBytes > 0L) {
                val ratio = (totalDownloadBytes.toFloat() / budgetBytes.toFloat()).coerceIn(0f, 1f)
                val barColor = when {
                    overBudget -> RoseError
                    ratio >= 0.85f -> AmberAccent
                    else -> EmeraldPrimary
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = barColor,
                    trackColor = ObsidianBg
                )
            }

            Spacer(Modifier.height(4.dp))
            Text("Max Offline Storage Limit", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            var customGbInput by remember {
                mutableStateOf(if (maxDownloadStorageGb > 0) maxDownloadStorageGb.toString() else "30")
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = maxDownloadStorageGb == 0,
                    onClick = { repository.prefs.setMaxDownloadStorageGb(0) },
                    label = { Text("Unlimited", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldDark,
                        selectedLabelColor = EmeraldBright,
                        containerColor = ObsidianBg,
                        labelColor = TextSecondary
                    )
                )
                FilterChip(
                    selected = maxDownloadStorageGb > 0,
                    onClick = {
                        if (maxDownloadStorageGb == 0) {
                            val parsed = customGbInput.toIntOrNull()?.coerceIn(1, 1000) ?: 30
                            customGbInput = parsed.toString()
                            repository.prefs.setMaxDownloadStorageGb(parsed)
                        }
                    },
                    label = { Text("Custom Limit", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldDark,
                        selectedLabelColor = EmeraldBright,
                        containerColor = ObsidianBg,
                        labelColor = TextSecondary
                    )
                )
            }

            if (maxDownloadStorageGb > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customGbInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(4)
                            customGbInput = digits
                            val parsed = digits.toIntOrNull()
                            if (parsed != null && parsed in 1..1000) {
                                repository.prefs.setMaxDownloadStorageGb(parsed)
                            }
                        },
                        label = { Text("Max Size (GB)", fontSize = 11.sp) },
                        suffix = { Text("GB", color = TextSecondary, fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            "Auto-Downgrade Least Played",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "When storage exceeds $maxDownloadStorageGb GB, least-listened songs step down in quality (Original → 320k → 192k → 128k) to make room.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = autoDowngradeEnabled,
                        onCheckedChange = { repository.prefs.setAutoDowngradeEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBg,
                            checkedTrackColor = EmeraldPrimary,
                            uncheckedThumbColor = Color(0xFFD4D4D8),
                            uncheckedTrackColor = Color(0xFF3F3F46),
                            uncheckedBorderColor = Color(0xFF71717A)
                        )
                    )
                }

                if (autoDowngradeEnabled) {
                    Text("Lowest Quality Floor", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("192" to "192k", "128" to "128k", "96" to "96k").forEach { (valKey, label) ->
                            FilterChip(
                                selected = minDowngradeQuality == valKey,
                                onClick = { repository.prefs.setMinDowngradeQuality(valKey) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldDark,
                                    selectedLabelColor = EmeraldBright,
                                    containerColor = ObsidianBg,
                                    labelColor = TextSecondary
                                )
                            )
                        }
                    }

                    if (dlState.isOptimizing) {
                        Text(
                            dlState.optimizingStatus ?: "Optimizing offline storage...",
                            color = EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    } else if (overBudget) {
                        Button(
                            onClick = { downloadManager.optimizeStorageNow() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                        ) {
                            Text("Optimize Storage Now", color = ObsidianBg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenDownloadsManager,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Manage Queue", color = EmeraldBright, fontSize = 12.sp)
                }
                var showConfirmClearAll by remember { mutableStateOf(false) }
                OutlinedButton(
                    onClick = { showConfirmClearAll = true },
                    enabled = downloadedTracks.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseError)
                ) {
                    Text("Clear All", fontSize = 12.sp)
                }
                if (showConfirmClearAll) {
                    ConfirmDeleteDialog(
                        title = "Delete All Offline Music?",
                        message = "Do you really want to delete all ${downloadedTracks.size} downloaded tracks (${formatBytes(totalDownloadBytes)}) from this device?",
                        onDismiss = { showConfirmClearAll = false },
                        onConfirm = {
                            showConfirmClearAll = false
                            downloadManager.deleteAllDownloads()
                        }
                    )
                }
            }
        }

        // Sign Out / Switch Server (or Connect when in Offline Mode)
        if (isOfflineMode) {
            Button(
                onClick = { onSignOut() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
            ) {
                Text("Connect / Sign In to Server", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        } else {
            OutlinedButton(
                onClick = {
                    playerController.stopAndClear()
                    repository.prefs.clearAll()
                    onSignOut()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseError)
            ) {
                Text("Switch Server / Sign Out", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextMuted, fontSize = 12.sp)
        Text(value, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
