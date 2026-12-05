package cz.kapyhub.traxvault.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kapyhub.traxvault.data.prefs.AppPreferences
import cz.kapyhub.traxvault.data.repository.TraxRepository
import cz.kapyhub.traxvault.ui.theme.EmeraldBright
import cz.kapyhub.traxvault.ui.theme.EmeraldDark
import cz.kapyhub.traxvault.ui.theme.EmeraldPrimary
import cz.kapyhub.traxvault.ui.theme.ObsidianBg
import cz.kapyhub.traxvault.ui.theme.ObsidianBorder
import cz.kapyhub.traxvault.ui.theme.ObsidianCard
import cz.kapyhub.traxvault.ui.theme.RoseError
import cz.kapyhub.traxvault.ui.theme.TextPrimary
import cz.kapyhub.traxvault.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun ConnectScreen(
    repository: TraxRepository,
    onConnected: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var serverUrl by remember { mutableStateOf(repository.prefs.serverUrl.value) }
    var username by remember { mutableStateOf(repository.prefs.username.value) }
    var password by remember { mutableStateOf("") }
    var requiresLogin by remember { mutableStateOf(false) }
    var serverChecked by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(EmeraldDark.copy(alpha = 0.35f), ObsidianBg, ObsidianBg)
                )
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(EmeraldDark)
                    .border(1.dp, EmeraldPrimary.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Album, null, tint = EmeraldBright, modifier = Modifier.size(40.dp))
            }

            Spacer(Modifier.height(16.dp))
            Text("Trax Vault", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Text(
                "Native Audiophile Music Player",
                color = TextSecondary,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(28.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = {
                        serverUrl = it
                        serverChecked = false
                        errorMessage = null
                    },
                    label = { Text("Server URL") },
                    placeholder = { Text("https://trax.example.com") },
                    leadingIcon = { Icon(Icons.Rounded.Public, null, tint = EmeraldPrimary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                if (requiresLogin) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; errorMessage = null },
                        label = { Text("Username") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null, tint = TextSecondary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; errorMessage = null },
                        label = { Text("Password") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = TextSecondary) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = RoseError,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Button(
                    onClick = {
                        if (serverUrl.isBlank()) {
                            errorMessage = "Please enter your Trax Vault server URL"
                            return@Button
                        }
                        scope.launch {
                            isLoading = true
                            errorMessage = null
                            val normalized = AppPreferences.normalizeUrl(serverUrl)

                            if (!serverChecked || !requiresLogin) {
                                val statusRes = repository.api.checkStatus(normalized)
                                statusRes.onSuccess { status ->
                                    serverChecked = true
                                    if (status.authDisabled) {
                                        repository.prefs.saveConnection(
                                            url = normalized,
                                            token = "",
                                            username = status.user?.username ?: "admin",
                                            authDisabled = true,
                                            serverVersion = status.serverVersion
                                        )
                                        repository.syncCatalog()
                                        onConnected()
                                    } else {
                                        requiresLogin = true
                                    }
                                }.onFailure { err ->
                                    errorMessage = "Could not reach server: ${err.message}"
                                }
                            } else {
                                if (username.isBlank() || password.isBlank()) {
                                    errorMessage = "Enter username and password"
                                    isLoading = false
                                    return@launch
                                }
                                val loginRes = repository.api.login(normalized, username.trim(), password)
                                loginRes.onSuccess { resp ->
                                    val token = resp.token.orEmpty()
                                    if (token.isBlank()) {
                                        errorMessage = "Server did not return a mobile token. Please update your Trax Vault server container to v1.8.0+."
                                    } else {
                                        repository.prefs.saveConnection(
                                            url = normalized,
                                            token = token,
                                            username = resp.user?.username ?: username.trim(),
                                            authDisabled = false,
                                            serverVersion = ""
                                        )
                                        repository.syncCatalog()
                                        onConnected()
                                    }
                                }.onFailure { err ->
                                    errorMessage = err.message ?: "Login failed"
                                }
                            }
                            isLoading = false
                        }
                    },
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = ObsidianBg,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = if (requiresLogin) "Sign In & Sync Library" else "Connect to Server",
                        color = ObsidianBg,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
