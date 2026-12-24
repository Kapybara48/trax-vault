package cz.kapyhub.traxvault.data.prefs

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("TraxVaultPrefs", Context.MODE_PRIVATE)

    private val _serverUrl = MutableStateFlow(prefs.getString(KEY_SERVER_URL, "") ?: "")
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _authToken = MutableStateFlow(prefs.getString(KEY_AUTH_TOKEN, "") ?: "")
    val authToken: StateFlow<String> = _authToken.asStateFlow()

    private val _username = MutableStateFlow(prefs.getString(KEY_USERNAME, "") ?: "")
    val username: StateFlow<String> = _username.asStateFlow()

    private val _authDisabled = MutableStateFlow(prefs.getBoolean(KEY_AUTH_DISABLED, false))
    val authDisabled: StateFlow<Boolean> = _authDisabled.asStateFlow()

    private val _serverVersion = MutableStateFlow(prefs.getString(KEY_SERVER_VERSION, "") ?: "")
    val serverVersion: StateFlow<String> = _serverVersion.asStateFlow()

    private val _streamingQuality = MutableStateFlow(prefs.getString(KEY_STREAMING_QUALITY, "original") ?: "original")
    val streamingQuality: StateFlow<String> = _streamingQuality.asStateFlow()

    private val _mobileStreamingQuality = MutableStateFlow(prefs.getString(KEY_MOBILE_STREAMING_QUALITY, "192") ?: "192")
    val mobileStreamingQuality: StateFlow<String> = _mobileStreamingQuality.asStateFlow()

    private val _downloadQuality = MutableStateFlow(prefs.getString(KEY_DOWNLOAD_QUALITY, "original") ?: "original")
    val downloadQuality: StateFlow<String> = _downloadQuality.asStateFlow()

    // 0 = Unlimited; > 0 = max offline download storage budget in GB (e.g. 30)
    private val _maxDownloadStorageGb = MutableStateFlow(prefs.getInt(KEY_MAX_DOWNLOAD_STORAGE_GB, 0).coerceAtLeast(0))
    val maxDownloadStorageGb: StateFlow<Int> = _maxDownloadStorageGb.asStateFlow()

    private val _autoDowngradeEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_DOWNGRADE_ENABLED, true))
    val autoDowngradeEnabled: StateFlow<Boolean> = _autoDowngradeEnabled.asStateFlow()

    private val _minDowngradeQuality = MutableStateFlow(prefs.getString(KEY_MIN_DOWNGRADE_QUALITY, "128") ?: "128")
    val minDowngradeQuality: StateFlow<String> = _minDowngradeQuality.asStateFlow()

    private val _albumGridColumns = MutableStateFlow(prefs.getInt(KEY_ALBUM_GRID_COLUMNS, 2).coerceIn(2, 4))
    val albumGridColumns: StateFlow<Int> = _albumGridColumns.asStateFlow()

    private val _themeSurface = MutableStateFlow(prefs.getString(KEY_THEME_SURFACE, "obsidian") ?: "obsidian")
    val themeSurface: StateFlow<String> = _themeSurface.asStateFlow()

    private val _themeAccent = MutableStateFlow(prefs.getString(KEY_THEME_ACCENT, "emerald") ?: "emerald")
    val themeAccent: StateFlow<String> = _themeAccent.asStateFlow()

    private val _shuffleEnabled = MutableStateFlow(prefs.getBoolean(KEY_SHUFFLE_ENABLED, false))
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(prefs.getInt(KEY_REPEAT_MODE, 0).coerceIn(0, 2))
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _pauseOnMute = MutableStateFlow(prefs.getBoolean(KEY_PAUSE_ON_MUTE, true))
    val pauseOnMute: StateFlow<Boolean> = _pauseOnMute.asStateFlow()

    private val _lastSyncedAt = MutableStateFlow(prefs.getLong(KEY_LAST_SYNCED_AT, 0L))
    val lastSyncedAt: StateFlow<Long> = _lastSyncedAt.asStateFlow()

    val deviceId: String
        get() {
            var id = prefs.getString(KEY_DEVICE_ID, null)
            if (id.isNullOrBlank()) {
                id = "android-${UUID.randomUUID().toString().take(8)}"
                prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            }
            return id
        }

    val deviceName: String
        get() {
            val saved = prefs.getString(KEY_DEVICE_NAME, null)
            if (!saved.isNullOrBlank()) return saved
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            return if (model.isNotBlank()) model else "Trax Vault Android"
        }

    fun isConfigured(): Boolean {
        val url = _serverUrl.value.trim()
        if (url.isBlank()) return false
        return _authDisabled.value || _authToken.value.isNotBlank()
    }

    fun saveConnection(url: String, token: String, username: String, authDisabled: Boolean, serverVersion: String) {
        val normalized = normalizeUrl(url)
        prefs.edit()
            .putString(KEY_SERVER_URL, normalized)
            .putString(KEY_AUTH_TOKEN, token)
            .putString(KEY_USERNAME, username)
            .putBoolean(KEY_AUTH_DISABLED, authDisabled)
            .putString(KEY_SERVER_VERSION, serverVersion)
            .apply()
        _serverUrl.value = normalized
        _authToken.value = token
        _username.value = username
        _authDisabled.value = authDisabled
        _serverVersion.value = serverVersion
    }

    fun updateServerVersion(version: String) {
        if (version.isBlank()) return
        prefs.edit().putString(KEY_SERVER_VERSION, version).apply()
        _serverVersion.value = version
    }

    fun updateLastSyncedAt(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_SYNCED_AT, timestamp).apply()
        _lastSyncedAt.value = timestamp
    }

    fun setStreamingQuality(quality: String) {
        prefs.edit().putString(KEY_STREAMING_QUALITY, quality).apply()
        _streamingQuality.value = quality
    }

    fun setMobileStreamingQuality(quality: String) {
        prefs.edit().putString(KEY_MOBILE_STREAMING_QUALITY, quality).apply()
        _mobileStreamingQuality.value = quality
    }

    fun setDownloadQuality(quality: String) {
        prefs.edit().putString(KEY_DOWNLOAD_QUALITY, quality).apply()
        _downloadQuality.value = quality
    }

    fun setMaxDownloadStorageGb(gb: Int) {
        val clamped = gb.coerceIn(0, 1000)
        prefs.edit().putInt(KEY_MAX_DOWNLOAD_STORAGE_GB, clamped).apply()
        _maxDownloadStorageGb.value = clamped
    }

    fun setAutoDowngradeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNGRADE_ENABLED, enabled).apply()
        _autoDowngradeEnabled.value = enabled
    }

    fun setMinDowngradeQuality(quality: String) {
        prefs.edit().putString(KEY_MIN_DOWNGRADE_QUALITY, quality).apply()
        _minDowngradeQuality.value = quality
    }

    fun setAlbumGridColumns(columns: Int) {
        val clamped = columns.coerceIn(2, 4)
        prefs.edit().putInt(KEY_ALBUM_GRID_COLUMNS, clamped).apply()
        _albumGridColumns.value = clamped
    }

    fun setThemeSurface(surface: String) {
        prefs.edit().putString(KEY_THEME_SURFACE, surface).apply()
        _themeSurface.value = surface
    }

    fun setThemeAccent(accent: String) {
        prefs.edit().putString(KEY_THEME_ACCENT, accent).apply()
        _themeAccent.value = accent
    }

    fun applyThemePreset(surface: String, accent: String) {
        prefs.edit()
            .putString(KEY_THEME_SURFACE, surface)
            .putString(KEY_THEME_ACCENT, accent)
            .apply()
        _themeSurface.value = surface
        _themeAccent.value = accent
    }

    fun resetTheme() {
        applyThemePreset("obsidian", "emerald")
    }

    fun setShuffleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHUFFLE_ENABLED, enabled).apply()
        _shuffleEnabled.value = enabled
    }

    fun setRepeatMode(mode: Int) {
        val clamped = mode.coerceIn(0, 2)
        prefs.edit().putInt(KEY_REPEAT_MODE, clamped).apply()
        _repeatMode.value = clamped
    }

    fun setPauseOnMute(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_ON_MUTE, enabled).apply()
        _pauseOnMute.value = enabled
    }

    fun setDeviceName(name: String) {
        prefs.edit().putString(KEY_DEVICE_NAME, name.trim()).apply()
    }

    fun clearAuth() {
        prefs.edit()
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_USERNAME)
            .putBoolean(KEY_AUTH_DISABLED, false)
            .apply()
        _authToken.value = ""
        _username.value = ""
        _authDisabled.value = false
    }

    fun clearAll() {
        prefs.edit()
            .remove(KEY_SERVER_URL)
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_USERNAME)
            .remove(KEY_AUTH_DISABLED)
            .remove(KEY_SERVER_VERSION)
            .remove(KEY_LAST_SYNCED_AT)
            .apply()
        _serverUrl.value = ""
        _authToken.value = ""
        _username.value = ""
        _authDisabled.value = false
        _serverVersion.value = ""
        _lastSyncedAt.value = 0L
    }

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_USERNAME = "username"
        private const val KEY_AUTH_DISABLED = "auth_disabled"
        private const val KEY_SERVER_VERSION = "server_version"
        private const val KEY_STREAMING_QUALITY = "streaming_quality"
        private const val KEY_MOBILE_STREAMING_QUALITY = "mobile_streaming_quality"
        private const val KEY_DOWNLOAD_QUALITY = "download_quality"
        private const val KEY_MAX_DOWNLOAD_STORAGE_GB = "max_download_storage_gb"
        private const val KEY_AUTO_DOWNGRADE_ENABLED = "auto_downgrade_enabled"
        private const val KEY_MIN_DOWNGRADE_QUALITY = "min_downgrade_quality"
        private const val KEY_ALBUM_GRID_COLUMNS = "album_grid_columns"
        private const val KEY_THEME_SURFACE = "theme_surface"
        private const val KEY_THEME_ACCENT = "theme_accent"
        private const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
        private const val KEY_REPEAT_MODE = "repeat_mode"
        private const val KEY_PAUSE_ON_MUTE = "pause_on_mute"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"

        fun normalizeUrl(raw: String): String {
            var url = raw.trim()
            if (url.isEmpty()) return ""
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                url = "https://$url"
            }
            url = url.removeSuffix("/")
            if (url.endsWith("/player")) {
                url = url.removeSuffix("/player")
            }
            return url
        }
    }
}
