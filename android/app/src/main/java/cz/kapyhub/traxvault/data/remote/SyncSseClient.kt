package cz.kapyhub.traxvault.data.remote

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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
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
                handleEventPayload(data)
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

    private fun handleEventPayload(rawJson: String) {
        try {
            val root = api.json.parseToJsonElement(rawJson).jsonObject
            val snapshotObj = (root["snapshot"] as? JsonObject) ?: root

            val activeRoom = (snapshotObj["activeRoom"] as? JsonObject)?.let { parseRoom(it) }
            val myDevices = (snapshotObj["myDevices"] as? JsonArray)?.mapNotNull {
                (it as? JsonObject)?.let { d -> parseDevice(d) }
            } ?: emptyList()
            val publicRooms = (snapshotObj["publicRooms"] as? JsonArray)?.mapNotNull {
                (it as? JsonObject)?.let { r -> parseRoom(r) }
            } ?: emptyList()

            _state.value = _state.value.copy(
                connected = true,
                connecting = false,
                activeRoom = activeRoom,
                myDevices = myDevices,
                publicRooms = publicRooms,
                error = null
            )

            val remotePlayback = activeRoom?.state
            if (remotePlayback != null && remotePlayback.trackId != null) {
                onRemoteStateReceived?.invoke(remotePlayback)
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
            isOnline = obj["isOnline"]?.jsonPrimitive?.booleanOrNull ?: true
        )
    }

    private fun parseRoom(obj: JsonObject): SyncRoomInfo {
        val devices = (obj["devices"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.let { d -> parseDevice(d) }
        } ?: emptyList()

        val stateObj = obj["state"] as? JsonObject
        val playbackState = stateObj?.let { s ->
            val queueIds = (s["queueTrackIds"] as? JsonArray)?.mapNotNull {
                it.jsonPrimitive.intOrNull
            } ?: emptyList()
            SyncPlaybackState(
                trackId = s["trackId"]?.jsonPrimitive?.intOrNull,
                isPlaying = s["isPlaying"]?.jsonPrimitive?.booleanOrNull ?: false,
                positionSec = s["positionSec"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                updatedAtMs = s["updatedAtMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                queueTrackIds = queueIds,
                queueIndex = s["queueIndex"]?.jsonPrimitive?.intOrNull ?: 0
            )
        }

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

    fun pushPlaybackState(
        trackId: Int?,
        isPlaying: Boolean,
        positionSec: Double,
        queueTrackIds: List<Int>,
        queueIndex: Int
    ) {
        if (!_state.value.connected) return
        scope.launch {
            val payload = buildJsonObject {
                put("action", "update_state")
                put("deviceId", prefs.deviceId)
                put("deviceName", prefs.deviceName)
                put("state", buildJsonObject {
                    if (trackId != null) put("trackId", trackId)
                    put("isPlaying", isPlaying)
                    put("positionSec", positionSec)
                    put("queueTrackIds", buildJsonArray { queueTrackIds.forEach { add(JsonPrimitive(it)) } })
                    put("queueIndex", queueIndex)
                })
            }
            api.sendSyncAction(payload)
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
