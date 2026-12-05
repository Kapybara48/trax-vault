package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import cz.kapyhub.traxvault.data.remote.SyncSseClient
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun SyncScreen(
    syncClient: SyncSseClient,
    prefs: AppPreferences
) {
    val scope = rememberCoroutineScope()
    val state by syncClient.state.collectAsState()
    var joinCode by remember { mutableStateOf("") }
    var newRoomName by remember { mutableStateOf("") }
    var isPublicRoom by remember { mutableStateOf(true) }
    var guestsCanControl by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val myDevice = state.activeRoom?.devices?.find { it.deviceId == prefs.deviceId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Sync & Listen Together", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text(
                    if (state.connected) "Live SSE Connected • ${prefs.deviceName}"
                    else if (state.connecting) "Connecting to Sync..."
                    else "Sync Off (Standalone)",
                    color = if (state.connected) EmeraldBright else TextSecondary,
                    fontSize = 12.sp
                )
            }
            Button(
                onClick = {
                    if (state.connected || state.connecting) syncClient.disconnect()
                    else syncClient.connect()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.connected) ObsidianCard else EmeraldPrimary
                )
            ) {
                Icon(
                    Icons.Rounded.Sync,
                    null,
                    tint = if (state.connected) RoseError else ObsidianBg,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (state.connected) "Disconnect" else "Connect",
                    color = if (state.connected) RoseError else ObsidianBg,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }

        statusMsg?.let {
            Text(it, color = EmeraldBright, fontSize = 12.sp)
        }

        // Active Room Card
        state.activeRoom?.let { room ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(EmeraldDark.copy(alpha = 0.35f))
                    .border(1.dp, EmeraldPrimary.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            if (room.type == "shared") "Shared Room: ${room.name}" else "Personal Sync Room",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            "Room Code: #${room.code} • ${room.devices.size} device(s)",
                            color = EmeraldBright,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (room.type == "shared") {
                        OutlinedButton(onClick = {
                            scope.launch {
                                syncClient.leaveSharedRoom()
                                statusMsg = "Left shared room"
                            }
                        }) {
                            Text("Leave", color = RoseError, fontSize = 12.sp)
                        }
                    }
                }

                // Standalone toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Standalone Mode", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Play locally without syncing this phone to other devices", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = myDevice?.isStandalone == true,
                        onCheckedChange = { enabled ->
                            scope.launch { syncClient.setStandaloneMode(enabled) }
                        }
                    )
                }

                // Devices list in active room
                Text("Connected Devices", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                room.devices.forEach { dev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianCard)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (dev.isAudioOutput) Icons.Rounded.Speaker else Icons.Rounded.Devices,
                            null,
                            tint = if (dev.isAudioOutput) EmeraldBright else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${dev.deviceName}${if (dev.deviceId == prefs.deviceId) " (This Phone)" else ""}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                when {
                                    dev.isStandalone -> "Standalone"
                                    dev.isAudioOutput -> "Active Audio Output"
                                    else -> "Remote Controller"
                                },
                                color = if (dev.isAudioOutput) EmeraldBright else TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        if (!dev.isAudioOutput) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch { syncClient.setDeviceAudioOutput(dev.deviceId, true, exclusive = true) }
                                }
                            ) {
                                Text("Play Here", color = EmeraldBright, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Join Room by Code
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianCard)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Groups, null, tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Join Listen Together Room", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = { joinCode = it.uppercase() },
                    placeholder = { Text("Room code (e.g. A1B2C3)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (joinCode.isNotBlank()) {
                            syncClient.connect()
                            scope.launch {
                                val res = syncClient.joinSharedRoom(joinCode)
                                statusMsg = if (res.isSuccess) "Joined room #$joinCode" else "Failed: ${res.exceptionOrNull()?.message}"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                ) {
                    Text("Join", color = ObsidianBg, fontWeight = FontWeight.Bold)
                }
            }

            if (state.publicRooms.isNotEmpty()) {
                Text("Public Rooms", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                state.publicRooms.forEach { pub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBg)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pub.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Host: ${pub.hostUsername} • #${pub.code}", color = TextSecondary, fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = {
                            syncClient.connect()
                            scope.launch { syncClient.joinSharedRoom(pub.code) }
                        }) {
                            Text("Join", color = EmeraldBright, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Create Shared Room
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianCard)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Create Shared Room", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            OutlinedTextField(
                value = newRoomName,
                onValueChange = { newRoomName = it },
                placeholder = { Text("Room name (e.g. Chill Session)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Public Room", color = TextSecondary, fontSize = 13.sp)
                Switch(checked = isPublicRoom, onCheckedChange = { isPublicRoom = it })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Guests Can Control Playback", color = TextSecondary, fontSize = 13.sp)
                Switch(checked = guestsCanControl, onCheckedChange = { guestsCanControl = it })
            }
            Button(
                onClick = {
                    val roomName = newRoomName.ifBlank { "${prefs.username.value.ifBlank { "My" }}'s Room" }
                    syncClient.connect()
                    scope.launch {
                        val res = syncClient.createSharedRoom(roomName, isPublicRoom, guestsCanControl)
                        statusMsg = if (res.isSuccess) "Created room \"$roomName\"" else "Failed: ${res.exceptionOrNull()?.message}"
                        newRoomName = ""
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
            ) {
                Text("Create & Host Room", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
