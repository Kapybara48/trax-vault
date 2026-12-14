package cz.kapyhub.traxvault.data.remote

import cz.kapyhub.traxvault.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class TraxApiClient(private val prefs: AppPreferences) {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val token = prefs.authToken.value
            val builder = chain.request().newBuilder()
                .header("User-Agent", "TraxVaultAndroid-Native/1.8.0")
            if (token.isNotBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            chain.proceed(builder.build())
        }
        .build()

    val sseOkHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun baseUrl(overrideUrl: String? = null): String {
        val raw = overrideUrl ?: prefs.serverUrl.value
        return AppPreferences.normalizeUrl(raw)
    }

    suspend fun checkStatus(serverUrl: String): Result<AuthStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl(serverUrl)}/api/auth/status"
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("Server returned HTTP ${resp.code}")
                }
                json.decodeFromString<AuthStatusResponse>(body)
            }
        }
    }

    suspend fun login(serverUrl: String, username: String, password: String): Result<LoginResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl(serverUrl)}/api/auth/login"
                val payload = buildJsonObject {
                    put("username", username)
                    put("password", password)
                }.toString()
                val req = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val parsed = runCatching { json.decodeFromString<LoginResponse>(body) }.getOrNull()
                    if (!resp.isSuccessful) {
                        throw IOException(parsed?.error ?: "Login failed (HTTP ${resp.code})")
                    }
                    parsed ?: throw IOException("Invalid login response")
                }
            }
        }

    suspend fun fetchCatalog(): Result<MobileCatalogResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl()}/api/mobile/catalog"
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("Catalog sync failed (HTTP ${resp.code})")
                }
                json.decodeFromString<MobileCatalogResponse>(body)
            }
        }
    }

    suspend fun fetchTrackLyrics(trackId: Int): Result<LyricsResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl()}/api/tracks/$trackId/lyrics"
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("Lyrics fetch failed (HTTP ${resp.code})")
                }
                json.decodeFromString<LyricsResponse>(body)
            }
        }
    }

    suspend fun createPlaylist(name: String, comment: String? = null, trackIds: List<Int> = emptyList()): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl()}/api/playlists"
                val payload = buildJsonObject {
                    put("name", name)
                    if (!comment.isNullOrBlank()) put("comment", comment)
                    put("trackIds", buildJsonArray { trackIds.forEach { add(JsonPrimitive(it)) } })
                }.toString()
                val req = Request.Builder().url(url).post(payload.toRequestBody(jsonMediaType)).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IOException("Create playlist failed (HTTP ${resp.code})")
                    val obj = json.parseToJsonElement(body) as? JsonObject
                    (obj?.get("playlistId") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                }
            }
        }

    suspend fun updatePlaylistInfo(playlistId: Int, name: String, comment: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl()}/api/playlists/$playlistId"
                val payload = buildJsonObject {
                    put("name", name)
                    put("comment", comment ?: "")
                }.toString()
                val req = Request.Builder().url(url).patch(payload.toRequestBody(jsonMediaType)).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Update playlist failed (HTTP ${resp.code})")
                }
            }
        }

    suspend fun deletePlaylist(playlistId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl()}/api/playlists/$playlistId"
            val req = Request.Builder().url(url).delete().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Delete playlist failed (HTTP ${resp.code})")
            }
        }
    }

    suspend fun addTracksToPlaylist(playlistId: Int, trackIds: List<Int>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl()}/api/playlists/$playlistId/tracks"
                val payload = buildJsonObject {
                    put("trackIds", buildJsonArray { trackIds.forEach { add(JsonPrimitive(it)) } })
                }.toString()
                val req = Request.Builder().url(url).post(payload.toRequestBody(jsonMediaType)).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Add tracks failed (HTTP ${resp.code})")
                }
            }
        }

    suspend fun removeTrackFromPlaylist(playlistId: Int, trackIndex: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl()}/api/playlists/$playlistId/tracks?trackIndex=$trackIndex"
                val req = Request.Builder().url(url).delete().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Remove track failed (HTTP ${resp.code})")
                }
            }
        }

    suspend fun reorderPlaylistTracks(playlistId: Int, trackIds: List<Int>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl()}/api/playlists/$playlistId/tracks"
                val payload = buildJsonObject {
                    put("trackIds", buildJsonArray { trackIds.forEach { add(JsonPrimitive(it)) } })
                }.toString()
                val req = Request.Builder().url(url).put(payload.toRequestBody(jsonMediaType)).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Reorder tracks failed (HTTP ${resp.code})")
                }
            }
        }

    suspend fun sendSyncAction(payload: JsonObject): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl()}/api/sync"
            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Sync action failed (HTTP ${resp.code})")
                body
            }
        }
    }

    suspend fun fetchSyncSnapshot(deviceId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl()}/api/sync?deviceId=$deviceId"
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Sync snapshot failed (HTTP ${resp.code})")
                body
            }
        }
    }

    suspend fun reportLyricsIssue(trackId: Int, reason: String, note: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl()}/api/tracks/$trackId/report-lyrics"
                val payload = buildJsonObject {
                    put("reason", reason)
                    if (!note.isNullOrBlank()) put("note", note.trim())
                }.toString()
                val req = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Report lyrics failed (HTTP ${resp.code})")
                }
            }
        }

    suspend fun postListeningEvents(events: List<JsonObject>): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl()}/api/stats/listening"
            val payload = buildJsonObject {
                put("events", buildJsonArray { events.forEach { add(it) } })
            }.toString()
            val req = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Stats post failed (HTTP ${resp.code})")
            }
        }
    }

    suspend fun fetchUserStats(range: String = "30d", songQuery: String? = null): Result<UserStatsResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encodedRange = java.net.URLEncoder.encode(range, "UTF-8")
                val qParam = songQuery?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    "&q=${java.net.URLEncoder.encode(it, "UTF-8")}"
                } ?: ""
                val url = "${baseUrl()}/api/stats/me?range=$encodedRange$qParam"
                val req = Request.Builder().url(url).get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IOException("Fetch stats failed (HTTP ${resp.code})")
                    json.decodeFromString<UserStatsResponse>(body)
                }
            }
        }

    fun buildAudioStreamUrl(trackId: Int, quality: String, download: Boolean = false): String {
        val base = "${baseUrl()}/api/tracks/$trackId/audio"
        val params = mutableListOf<String>()
        if (download) params.add("download=true")
        if (quality != "original" && quality.toIntOrNull() != null) {
            params.add("bitrate=$quality")
            params.add("format=mp3")
        }
        return if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
    }

    fun resolveFullUrl(relativeOrAbsolute: String?): String? {
        if (relativeOrAbsolute.isNullOrBlank()) return null
        if (relativeOrAbsolute.startsWith("http://") || relativeOrAbsolute.startsWith("https://")) {
            return relativeOrAbsolute
        }
        val clean = if (relativeOrAbsolute.startsWith("/")) relativeOrAbsolute else "/$relativeOrAbsolute"
        return "${baseUrl()}$clean"
    }
}
