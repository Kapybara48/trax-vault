package cz.kapyhub.traxvault.data.remote

import cz.kapyhub.traxvault.data.local.TrackEntity
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.net.URLEncoder

data class SyncUiState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val activeRoom: SyncRoomInfo? = null,
    val myDevices: List<SyncDevice> = emptyList(),
    val publicRooms: List<SyncRoomInfo> = emptyList(),
    val error: String? = null
)

class SyncSseClient(
    private val prefs: AppPreferences,
    private val api: TraxApiClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var eventSource: EventSource? = null
    private var shouldRun = false

    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    var onRemoteStateReceived: ((SyncPlaybackState) -> Unit)? = null
    var onRemoteVolumeChanged: ((Float) -> Unit)? = null
    var onConnectedReportVolume: (() -> Float)? = null

    fun connect() {
        if (!prefs.isConfigured()) return
        if (shouldRun && eventSource != null) return
        shouldRun = true
        openEventSource()
    }

    fun disconnect() {
        shouldRun = false
        eventSource?.cancel()
        eventSource = null
        _state.value = _state.value.copy(connected = false, connecting = false)
    }

    private fun openEventSource() {
        val baseUrl = AppPreferences.normalizeUrl(prefs.serverUrl.value)
        if (baseUrl.isBlank()) return

        _state.value = _state.value.copy(connecting = true, error = null)
        val encodedName = URLEncoder.encode(prefs.deviceName, "UTF-8")
        val url = "$baseUrl/api/sync/stream?deviceId=${prefs.deviceId}&deviceName=$encodedName"

        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .build()

        val factory = EventSources.createFactory(api.sseOkHttpClient)
        eventSource = factory.newEventSource(request, object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                _state.value = _state.value.copy(connected = true, connecting = false, error = null)
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                if (data.isBlank() || data == "ping" || type == "ping") return
                handleEventPayload(data, type)
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                _state.value = _state.value.copy(
                    connected = false,
                    connecting = false,
                    error = t?.message ?: "Disconnected"
                )
                this@SyncSseClient.eventSource = null
                if (shouldRun) {
                    scope.launch {
                        delay(5000)
                        if (shouldRun) openEventSource()
                    }
                }
            }

            override fun onClosed(eventSource: EventSource) {
                _state.value = _state.value.copy(connected = false, connecting = false)
                this@SyncSseClient.eventSource = null
            }
        })
    }

    private fun handleEventPayload(rawJson: String, eventType: String? = null) {
        try {
            val root = api.json.parseToJsonElement(rawJson).jsonObject
            val snapshotObj = (root["snapshot"] as? JsonObject) ?: root
            val serverNowMs = snapshotObj["serverNowMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()

            val prev = _state.value

            // Server sends top-level `devices`, `room`, `state`, `publicRooms`
            val parsedDevices = (snapshotObj["devices"] as? JsonArray)?.mapNotNull {
                (it as? JsonObject)?.let { d -> parseDevice(d) }
            } ?: (snapshotObj["myDevices"] as? JsonArray)?.mapNotNull {
                (it as? JsonObject)?.let { d -> parseDevice(d) }
            } ?: prev.myDevices

            val parsedPlayback = (snapshotObj["state"] as? JsonObject)?.let {
                parsePlaybackState(it, serverNowMs)
            }

            val roomObj = (snapshotObj["room"] as? JsonObject) ?: (snapshotObj["activeRoom"] as? JsonObject)
            val parsedRoom = if (roomObj != null) {
                parseRoom(roomObj, parsedDevices, parsedPlayback ?: prev.activeRoom?.state)
            } else {
                prev.activeRoom?.copy(
                    devices = parsedDevices,
                    state = parsedPlayback ?: prev.activeRoom.state
                )
            }

            val parsedPublicRooms = (snapshotObj["publicRooms"] as? JsonArray)?.mapNotNull {
                (it as? JsonObject)?.let { r -> parseRoom(r, emptyList(), null) }
            } ?: prev.publicRooms

            _state.value = prev.copy(
                connected = true,
                connecting = false,
                activeRoom = parsedRoom,
                myDevices = parsedDevices,
                publicRooms = parsedPublicRooms,
                error = null
            )

            // Report our real phone volume right after server sends welcome (avoids stale 100% default)
            if (eventType == "welcome") {
                onConnectedReportVolume?.invoke()?.let { vol ->
                    setDeviceVolume(prefs.deviceId, vol, applyLocally = false)
                }
            }

            // Apply remote volume change if targeting this phone from another device
            if (eventType == "device_volume") {
                val targetId = snapshotObj["targetDeviceId"]?.jsonPrimitive?.contentOrNull
                val updatedBy = snapshotObj["updatedByDeviceId"]?.jsonPrimitive?.contentOrNull
                val vol = snapshotObj["volume"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                if (targetId == prefs.deviceId && updatedBy != prefs.deviceId && vol != null) {
                    onRemoteVolumeChanged?.invoke(vol.coerceIn(0f, 1f))
                }
            }

            // Apply remote state if it came from another device (ignore our own echo!)
            if (parsedPlayback != null && parsedPlayback.trackId != null) {
                if (parsedPlayback.updatedByDeviceId != prefs.deviceId) {
                    onRemoteStateReceived?.invoke(parsedPlayback)
                }
            }
        } catch (_: Exception) {
            // Ignore malformed keepalive or non-snapshot frames
        }
    }

    private fun parseDevice(obj: JsonObject): SyncDevice {
        return SyncDevice(
            deviceId = obj["deviceId"]?.jsonPrimitive?.contentOrNull ?: "",
            deviceName = obj["deviceName"]?.jsonPrimitive?.contentOrNull ?: "Device",
            userId = obj["userId"]?.jsonPrimitive?.intOrNull ?: 0,
            username = obj["username"]?.jsonPrimitive?.contentOrNull ?: "",
            isAudioOutput = obj["isAudioOutput"]?.jsonPrimitive?.booleanOrNull ?: false,
            isStandalone = obj["isStandalone"]?.jsonPrimitive?.booleanOrNull ?: false,
            volume = obj["volume"]?.jsonPrimitive?.doubleOrNull?.toFloat()?.coerceIn(0f, 1f) ?: 1f,
            isOnline = true
        )
    }

    private fun parsePlaybackState(obj: JsonObject, serverNowMs: Long): SyncPlaybackState {
        val currentTrackObj = obj["currentTrack"] as? JsonObject
        val trackId = currentTrackObj?.get("id")?.jsonPrimitive?.intOrNull
            ?: obj["trackId"]?.jsonPrimitive?.intOrNull

        val queueIds = (obj["activeQueue"] as? JsonArray)?.mapNotNull { item ->
            (item as? JsonObject)?.get("id")?.jsonPrimitive?.intOrNull
        } ?: (obj["queueTrackIds"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.intOrNull
        } ?: emptyList()

        val isPlaying = obj["isPlaying"]?.jsonPrimitive?.booleanOrNull ?: false
        val rawPos = obj["positionSec"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val dur = obj["durationSec"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val updatedAtMs = obj["updatedAtServerMs"]?.jsonPrimitive?.longOrNull
            ?: obj["updatedAtMs"]?.jsonPrimitive?.longOrNull
            ?: serverNowMs

        val effectivePos = if (isPlaying && serverNowMs > updatedAtMs) {
            val elapsed = (serverNowMs - updatedAtMs) / 1000.0
            val p = rawPos + elapsed
            if (dur > 0.0) p.coerceAtMost(dur) else p
        } else {
            rawPos
        }

        return SyncPlaybackState(
            trackId = trackId,
            isPlaying = isPlaying,
            positionSec = effectivePos.coerceAtLeast(0.0),
            durationSec = dur,
            updatedAtMs = updatedAtMs,
            updatedByDeviceId = obj["updatedByDeviceId"]?.jsonPrimitive?.contentOrNull,
            queueTrackIds = queueIds,
            queueIndex = obj["queueIndex"]?.jsonPrimitive?.intOrNull ?: 0,
            shuffleEnabled = obj["shuffleEnabled"]?.jsonPrimitive?.booleanOrNull ?: false,
            repeatMode = obj["repeatMode"]?.jsonPrimitive?.contentOrNull ?: "off"
        )
    }

    private fun parseRoom(
        obj: JsonObject,
        fallbackDevices: List<SyncDevice>,
        fallbackState: SyncPlaybackState?
    ): SyncRoomInfo {
        val devices = (obj["devices"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.let { d -> parseDevice(d) }
        } ?: fallbackDevices

        val stateObj = obj["state"] as? JsonObject
        val playbackState = stateObj?.let { parsePlaybackState(it, System.currentTimeMillis()) } ?: fallbackState

        return SyncRoomInfo(
            code = obj["code"]?.jsonPrimitive?.contentOrNull ?: "",
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Room",
            type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "personal",
            hostUserId = obj["hostUserId"]?.jsonPrimitive?.intOrNull ?: 0,
            hostUsername = obj["hostUsername"]?.jsonPrimitive?.contentOrNull ?: "",
            isPublic = obj["isPublic"]?.jsonPrimitive?.booleanOrNull ?: false,
            guestsCanControl = obj["allowGuestControl"]?.jsonPrimitive?.booleanOrNull
                ?: obj["guestsCanControl"]?.jsonPrimitive?.booleanOrNull
                ?: false,
            devices = devices,
            state = playbackState
        )
    }

    private fun trackToSyncJson(track: TrackEntity): JsonObject = buildJsonObject {
        put("id", track.id)
        put("album_id", track.albumId)
        put("disc_number", track.discNumber)
        put("track_number", track.trackNumber)
        put("title", track.title)
        put("artist", track.displayArtist)
        put("duration_ms", track.durationMs)
        put("format", track.format)
        track.bitrateKbps?.let { put("bitrate_kbps", it) }
        track.sampleRate?.let { put("sample_rate", it) }
        track.bitsPerSample?.let { put("bits_per_sample", it) }
        put("album_title", track.albumTitle)
        put("album_artist", track.albumArtist)
        track.albumCoverUrl?.let { put("album_cover_url", it) }
        track.albumYear?.let { put("album_year", it) }
    }

    fun pushPlaybackState(
        currentTrack: TrackEntity?,
        queue: List<TrackEntity>,
        queueIndex: Int,
        isPlaying: Boolean,
        positionSec: Double,
        durationSec: Double,
        shuffleEnabled: Boolean,
        repeatMode: String
    ) {
        if (!_state.value.connected || currentTrack == null) return
        scope.launch {
            val payload = buildJsonObject {
                put("action", "update_state")
                put("deviceId", prefs.deviceId)
                put("deviceName", prefs.deviceName)
                put("activateLocalAudioIfNone", true)
                put("state", buildJsonObject {
                    put("currentTrack", trackToSyncJson(currentTrack))
                    put("currentAlbum", buildJsonObject {
                        put("id", currentTrack.albumId)
                        put("title", currentTrack.albumTitle)
                        put("artist", currentTrack.albumArtist.ifBlank { currentTrack.displayArtist })
                        if (currentTrack.albumCoverUrl != null) {
                            put("cover_url", currentTrack.albumCoverUrl)
                        }
                    })
                    put("activeQueue", buildJsonArray {
                        queue.take(100).forEach { add(trackToSyncJson(it)) }
                    })
                    put("queueIndex", queueIndex.coerceAtLeast(0))
                    put("isPlaying", isPlaying)
                    put("positionSec", positionSec)
                    put("durationSec", durationSec)
                    put("shuffleEnabled", shuffleEnabled)
                    put("repeatMode", repeatMode)
                })
            }
            api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }
        }
    }

    suspend fun createSharedRoom(name: String, isPublic: Boolean, guestsCanControl: Boolean): Result<Unit> {
        val payload = buildJsonObject {
            put("action", "create_room")
            put("deviceId", prefs.deviceId)
            put("deviceName", prefs.deviceName)
            put("roomName", name)
            put("isPublic", isPublic)
            put("allowGuestControl", guestsCanControl)
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    suspend fun joinSharedRoom(roomCode: String): Result<Unit> {
        val payload = buildJsonObject {
            put("action", "join_room")
            put("deviceId", prefs.deviceId)
            put("deviceName", prefs.deviceName)
            put("roomCode", roomCode.trim().uppercase())
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    suspend fun leaveSharedRoom(): Result<Unit> {
        val payload = buildJsonObject {
            put("action", "leave_room")
            put("deviceId", prefs.deviceId)
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    fun setDeviceVolume(targetDeviceId: String, volume: Float, applyLocally: Boolean = true) {
        val clamped = volume.coerceIn(0f, 1f)
        if (applyLocally && targetDeviceId == prefs.deviceId) {
            onRemoteVolumeChanged?.invoke(clamped)
        }
        // Optimistically update local state so sliders feel instantaneous
        val prev = _state.value
        val updatedDevices = prev.myDevices.map {
            if (it.deviceId == targetDeviceId) it.copy(volume = clamped) else it
        }
        _state.value = prev.copy(
            myDevices = updatedDevices,
            activeRoom = prev.activeRoom?.copy(
                devices = prev.activeRoom.devices.map {
                    if (it.deviceId == targetDeviceId) it.copy(volume = clamped) else it
                }
            )
        )
        scope.launch {
            val payload = buildJsonObject {
                put("action", "set_device_volume")
                put("deviceId", prefs.deviceId)
                put("targetDeviceId", targetDeviceId)
                put("volume", clamped.toDouble())
            }
            api.sendSyncAction(payload)
        }
    }

    suspend fun setDeviceAudioOutput(targetDeviceId: String, isAudioOutput: Boolean, exclusive: Boolean = true): Result<Unit> {
        val payload = buildJsonObject {
            put("action", "set_device_audio")
            put("deviceId", prefs.deviceId)
            put("targetDeviceId", targetDeviceId)
            put("isAudioOutput", isAudioOutput)
            put("exclusive", exclusive)
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    suspend fun syncWithDevice(targetDeviceId: String, audioOutputOnCaller: Boolean = false): Result<Unit> {
        val payload = buildJsonObject {
            put("action", "sync_with_device")
            put("deviceId", prefs.deviceId)
            put("targetDeviceId", targetDeviceId)
            put("audioOutputOnCaller", audioOutputOnCaller)
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    suspend fun renameDevice(newName: String): Result<Unit> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Empty name"))
        prefs.setDeviceName(trimmed)
        val payload = buildJsonObject {
            put("action", "rename_device")
            put("deviceId", prefs.deviceId)
            put("deviceName", trimmed)
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    suspend fun refreshSnapshot(): Result<Unit> {
        return api.fetchSyncSnapshot(prefs.deviceId).onSuccess { handleEventPayload(it) }.map { Unit }
    }

    suspend fun setStandaloneMode(standalone: Boolean): Result<Unit> {
        val payload = buildJsonObject {
            put("action", "set_device_standalone")
            put("deviceId", prefs.deviceId)
            put("isStandalone", standalone)
        }
        return api.sendSyncAction(payload).onSuccess { handleEventPayload(it) }.map { Unit }
    }
}
