package cz.kapyhub.traxvault.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import cz.kapyhub.traxvault.data.remote.SyncSseClient
import cz.kapyhub.traxvault.ui.theme.AmberAccent
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.EmeraldSurfaceTint
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.ObsidianSurface
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.TextMuted
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
private fun visibleSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = EmeraldPrimary,
    checkedBorderColor = EmeraldPrimary,
    uncheckedThumbColor = Color(0xFFE4E4E7),
    uncheckedTrackColor = Color(0xFF52525B),
    uncheckedBorderColor = Color(0xFF71717A)
)

@Composable
fun SyncScreen(
    syncClient: SyncSseClient,
    prefs: AppPreferences
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by syncClient.state.collectAsState()

    // Ensure Live Sync is connected automatically (matching Web behavior)
    LaunchedEffect(Unit) {
        syncClient.connect()
        syncClient.refreshSnapshot()
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = My Devices, 1 = Listen Together
    var joinCode by remember { mutableStateOf("") }
    var newRoomName by remember { mutableStateOf("") }
    var isPublicRoom by remember { mutableStateOf(true) }
    var guestsCanControl by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf(prefs.deviceName) }

    val activeRoom = state.activeRoom
    val connectedDevices = activeRoom?.devices ?: state.myDevices
    val myDevice = connectedDevices.find { it.deviceId == prefs.deviceId }
    val isMyStandalone = myDevice?.isStandalone == true
    val isMyAudioOutput = myDevice?.isAudioOutput ?: true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header (Matches Web SyncRoomModal: Live Sync status badge + non-wrapping action)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Sync & Listen Together",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (state.connected) EmeraldDark else ObsidianCard)
                            .border(
                                1.dp,
                                if (state.connected) EmeraldPrimary else AmberAccent,
                                CircleShape
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (state.connected) EmeraldBright else AmberAccent)
                        )
                        Text(
                            text = if (state.connected) "Live Sync" else "Reconnecting",
                            color = if (state.connected) EmeraldBright else AmberAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (activeRoom?.type == "shared") {
                        "In Shared Room ${activeRoom.name} (#${activeRoom.code}) • ${connectedDevices.size} listener(s)"
                    } else {
                        "Synced across your personal devices (${connectedDevices.size} connected)"
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    syncClient.connect()
                    scope.launch { syncClient.refreshSnapshot() }
                }
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Sync", tint = EmeraldBright)
            }
        }

        // 2-Tab Switcher (Matches Web: My Devices vs Listen Together)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                leadingIcon = { Icon(Icons.Rounded.Devices, null, modifier = Modifier.size(16.dp)) },
                label = {
                    Text(
                        "My Devices (${connectedDevices.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = EmeraldPrimary,
                    selectedLabelColor = ObsidianBg,
                    selectedLeadingIconColor = ObsidianBg,
                    containerColor = ObsidianCard,
                    labelColor = TextSecondary
                )
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = {
                    selectedTab = 1
                    scope.launch { syncClient.refreshSnapshot() }
                },
                leadingIcon = { Icon(Icons.Rounded.Groups, null, modifier = Modifier.size(16.dp)) },
                label = {
                    Text(
                        if (activeRoom?.type == "shared") "Rooms (#${activeRoom.code})"
                        else "Listen Together",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = EmeraldPrimary,
                    selectedLabelColor = ObsidianBg,
                    selectedLeadingIconColor = ObsidianBg,
                    containerColor = ObsidianCard,
                    labelColor = TextSecondary
                )
            )
        }

        statusMsg?.let {
            Text(it, color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }

        if (selectedTab == 0) {
            // TAB 1: THIS PHONE AUDIO MODE & CONNECTED DEVICES (Matches Web 1-to-1!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("This Phone", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(prefs.deviceName, color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    OutlinedButton(onClick = {
                        renameInput = prefs.deviceName
                        showRenameDialog = true
                    }) {
                        Icon(Icons.Rounded.Edit, null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rename", color = TextPrimary, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }

                // This Phone Audio Output Mode (Matches Web: Play Audio Here vs Remote Control / Companion Only!)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Audio Output Mode", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !isMyStandalone && isMyAudioOutput,
                            onClick = {
                                scope.launch {
                                    if (isMyStandalone) syncClient.setStandaloneMode(false)
                                    syncClient.setDeviceAudioOutput(prefs.deviceId, isAudioOutput = true, exclusive = false)
                                    statusMsg = "Playing synced audio on this phone"
                                }
                            },
                            leadingIcon = { Icon(Icons.Rounded.VolumeUp, null, modifier = Modifier.size(15.dp)) },
                            label = { Text("Play Audio Here", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldDark,
                                selectedLabelColor = EmeraldBright,
                                selectedLeadingIconColor = EmeraldBright,
                                containerColor = ObsidianBg,
                                labelColor = TextSecondary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = !isMyStandalone && !isMyAudioOutput,
                            onClick = {
                                scope.launch {
                                    if (isMyStandalone) syncClient.setStandaloneMode(false)
                                    syncClient.setDeviceAudioOutput(prefs.deviceId, isAudioOutput = false, exclusive = false)
                                    statusMsg = "Remote Control Only (connected without playing sound)"
                                }
                            },
                            leadingIcon = { Icon(Icons.Rounded.VolumeOff, null, modifier = Modifier.size(15.dp)) },
                            label = { Text("Remote Only", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldDark,
                                selectedLabelColor = EmeraldBright,
                                selectedLeadingIconColor = EmeraldBright,
                                containerColor = ObsidianBg,
                                labelColor = TextSecondary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = if (!isMyStandalone && !isMyAudioOutput) {
                            "Connected as a Remote / Companion: controls playback and shows live synced lyrics without playing sound on this phone."
                        } else if (!isMyStandalone) {
                            "Audio plays on this phone in sync with your room."
                        } else {
                            "Standalone mode is active — this phone plays independently."
                        },
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }

                // Standalone Mode Toggle with high-contrast light grey unchecked colors
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Standalone Mode", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Play locally without syncing with your other devices",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = isMyStandalone,
                        onCheckedChange = { enabled ->
                            scope.launch { syncClient.setStandaloneMode(enabled) }
                        },
                        colors = visibleSwitchColors()
                    )
                }
            }

            // Connected Devices List (with Audio Toggle, Exclusive Play Only Here, and Sync With Device)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Connected Devices (${connectedDevices.size})",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                if (connectedDevices.isEmpty()) {
                    Text(
                        "Open Trax Vault on another device (desktop or phone) to see it here automatically.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                } else {
                    connectedDevices.forEach { dev ->
                        val isThisPhone = dev.deviceId == prefs.deviceId
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBg)
                                .border(
                                    1.dp,
                                    if (dev.isAudioOutput && !dev.isStandalone) EmeraldPrimary else ObsidianBorder,
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    if (dev.isAudioOutput && !dev.isStandalone) Icons.Rounded.Speaker else Icons.Rounded.Devices,
                                    null,
                                    tint = if (dev.isAudioOutput && !dev.isStandalone) EmeraldBright else TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${dev.deviceName}${if (isThisPhone) " (This Phone)" else ""}",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            dev.isStandalone -> "Standalone"
                                            dev.isAudioOutput -> "Playing Audio (Synced)"
                                            else -> "Remote / Companion (Muted)"
                                        },
                                        color = if (dev.isAudioOutput && !dev.isStandalone) EmeraldBright else TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!dev.isStandalone) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                syncClient.setDeviceAudioOutput(dev.deviceId, !dev.isAudioOutput, exclusive = false)
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            if (dev.isAudioOutput) "Mute Device" else "Enable Sound",
                                            color = if (dev.isAudioOutput) TextSecondary else EmeraldBright,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                syncClient.setDeviceAudioOutput(dev.deviceId, true, exclusive = true)
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            "Play Only Here",
                                            color = EmeraldBright,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                } else if (!isThisPhone) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                syncClient.syncWithDevice(dev.deviceId, audioOutputOnCaller = false)
                                                statusMsg = "Synced with ${dev.deviceName}"
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Sync With This Device", color = EmeraldBright, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }
                                }
                            }

                            // Remote Volume Slider for your own connected devices
                            val canControlVol = isThisPhone || (myDevice != null && dev.userId == myDevice.userId) || activeRoom?.type == "personal"
                            if (canControlVol) {
                                var sliderVol by remember(dev.deviceId, dev.volume) { mutableStateOf(dev.volume) }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            val next = if (sliderVol > 0f) 0f else 0.7f
                                            sliderVol = next
                                            syncClient.setDeviceVolume(dev.deviceId, next)
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            if (sliderVol <= 0.01f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                            contentDescription = "Mute/Unmute",
                                            tint = if (sliderVol <= 0.01f) RoseError else EmeraldBright,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Slider(
                                        value = sliderVol,
                                        onValueChange = { v -> sliderVol = v },
                                        onValueChangeFinished = {
                                            syncClient.setDeviceVolume(dev.deviceId, sliderVol)
                                        },
                                        valueRange = 0f..1f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = EmeraldBright,
                                            activeTrackColor = EmeraldPrimary,
                                            inactiveTrackColor = ObsidianBorder
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${(sliderVol * 100).toInt()}%",
                                        color = TextSecondary,
                                        fontSize = 11.sp,
                                        modifier = Modifier.width(34.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // TAB 2: LISTEN TOGETHER (SHARED ROOMS) — Matches Web Tab 2
            if (activeRoom?.type == "shared") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(EmeraldSurfaceTint)
                        .border(1.dp, EmeraldPrimary, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(activeRoom.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                "Room Code: #${activeRoom.code} • ${activeRoom.devices.size} listener(s)",
                                color = EmeraldBright,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Room Code", activeRoom.code))
                            statusMsg = "Copied room code ${activeRoom.code}"
                        }) {
                            Icon(Icons.Rounded.ContentCopy, "Copy Code", tint = EmeraldBright)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                syncClient.leaveSharedRoom()
                                statusMsg = "Returned to your Personal Sync Room"
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseError)
                    ) {
                        Text("Leave Shared Room", maxLines = 1, softWrap = false)
                    }
                }
            }

            // Join by Code
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Join Room by Code", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { joinCode = it.uppercase().take(6) },
                        placeholder = { Text("6-char code") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (joinCode.isNotBlank()) {
                                scope.launch {
                                    val res = syncClient.joinSharedRoom(joinCode)
                                    statusMsg = if (res.isSuccess) "Joined room #$joinCode"
                                    else "Failed: ${res.exceptionOrNull()?.message}"
                                    if (res.isSuccess) joinCode = ""
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                    ) {
                        Text("Join", color = ObsidianBg, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }

                if (state.publicRooms.isNotEmpty()) {
                    Text("Public Listening Rooms", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    state.publicRooms.forEach { pub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBg)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pub.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Host: ${pub.hostUsername} • #${pub.code}", color = TextSecondary, fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    syncClient.joinSharedRoom(pub.code)
                                    statusMsg = "Joined ${pub.name}"
                                }
                            }) {
                                Text("Join", color = EmeraldBright, fontSize = 11.sp, maxLines = 1, softWrap = false)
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
                    Switch(checked = isPublicRoom, onCheckedChange = { isPublicRoom = it }, colors = visibleSwitchColors())
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Guests Can Control Playback", color = TextSecondary, fontSize = 13.sp)
                    Switch(checked = guestsCanControl, onCheckedChange = { guestsCanControl = it }, colors = visibleSwitchColors())
                }
                Button(
                    onClick = {
                        val roomName = newRoomName.ifBlank { "${prefs.username.value.ifBlank { "My" }}'s Room" }
                        scope.launch {
                            val res = syncClient.createSharedRoom(roomName, isPublicRoom, guestsCanControl)
                            statusMsg = if (res.isSuccess) "Created room \"$roomName\""
                            else "Failed: ${res.exceptionOrNull()?.message}"
                            if (res.isSuccess) newRoomName = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                ) {
                    Text("Create & Host Room", color = ObsidianBg, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("Rename This Device", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("Device Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRenameDialog = false
                        scope.launch {
                            syncClient.renameDevice(renameInput)
                            statusMsg = "Device renamed to ${renameInput.trim()}"
                        }
                    },
                    enabled = renameInput.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
