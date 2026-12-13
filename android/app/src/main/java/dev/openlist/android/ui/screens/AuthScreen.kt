package dev.openlist.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.openlist.android.data.cache.ServerProfileEntity
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandEmerald
import dev.openlist.android.ui.theme.BrandIndigo
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun AuthScreen(
    apiClient: OpenListApiClient,
    savedServers: List<ServerProfileEntity>,
    onConnectSuccess: (ServerProfileEntity) -> Unit,
    onDeleteServer: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var serverName by remember { mutableStateOf("My OpenList") }
    var serverUrl by remember { mutableStateOf("http://") }
    var username by remember { mutableStateOf("admin") }
    var password by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var useLdap by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var showOtpField by remember { mutableStateOf(false) }

    var isLoading by remember { mutableStateOf(false) }
    var pingStatus by remember { mutableStateOf<Boolean?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var needsInitSetup by remember { mutableStateOf(false) }
    var siteTitle by remember { mutableStateOf("OpenList") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        Color(0xFF0E1838),
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))

            // Brand emblem
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(BrandIndigo, BrandCyan))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.CloudQueue,
                    contentDescription = "OpenList",
                    tint = Color.White,
                    modifier = Modifier.size(42.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "OpenList",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Self-Hosted Cloud Drive & NextPlayer Media Hub",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))

            // Saved Servers Quick Switcher
            if (savedServers.isNotEmpty()) {
                Text(
                    "Saved Servers",
                    style = MaterialTheme.typography.titleSmall,
                    color = BrandCyan,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
                savedServers.forEach { profile ->
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clickable { onConnectSuccess(profile) },
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(BrandIndigo.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Dns, contentDescription = null, tint = BrandCyan)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(profile.name.ifBlank { profile.baseUrl }, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${profile.baseUrl} • ${if (profile.isGuest) "Guest" else profile.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDeleteServer(profile.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // Connection Form Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 4.dp,
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        if (needsInitSetup) "Initial Server Setup" else "Connect Server",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )

                    OutlinedTextField(
                        value = serverName,
                        onValueChange = { serverName = it },
                        label = { Text("Server Label") },
                        leadingIcon = { Icon(Icons.Rounded.Label, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )

                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = {
                            serverUrl = it
                            pingStatus = null
                        },
                        label = { Text("Server URL (e.g. https://pan.example.com)") },
                        leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        isLoading = true
                                        errorMsg = null
                                        val ok = apiClient.ping(serverUrl)
                                        pingStatus = ok
                                        if (ok) {
                                            runCatching {
                                                val status = apiClient.getInitStatus(serverUrl)
                                                needsInitSetup = !status.initialized
                                            }
                                        } else {
                                            errorMsg = "Cannot reach server (/ping failed). Check URL, port, and network."
                                        }
                                        isLoading = false
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = when (pingStatus) {
                                        true -> Icons.Rounded.CheckCircle
                                        false -> Icons.Rounded.Error
                                        null -> Icons.Rounded.NetworkCheck
                                    },
                                    contentDescription = "Test Connection",
                                    tint = when (pingStatus) {
                                        true -> BrandEmerald
                                        false -> MaterialTheme.colorScheme.error
                                        null -> BrandCyan
                                    },
                                )
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )

                    if (needsInitSetup) {
                        OutlinedTextField(
                            value = siteTitle,
                            onValueChange = { siteTitle = it },
                            label = { Text("Site Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        )
                    }

                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Toggle password",
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )

                    AnimatedVisibility(visible = showOtpField, enter = fadeIn() + slideInVertically()) {
                        OutlinedTextField(
                            value = otpCode,
                            onValueChange = { otpCode = it },
                            label = { Text("2FA / OTP Code") },
                            leadingIcon = { Icon(Icons.Rounded.Pin, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        )
                    }

                    if (!needsInitSetup) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = useLdap, onCheckedChange = { useLdap = it })
                                Text("LDAP Login", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { showOtpField = !showOtpField }) {
                                Text(if (showOtpField) "Hide 2FA" else "Have 2FA Code?")
                            }
                        }
                    }

                    if (errorMsg != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = errorMsg.orEmpty(),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                isLoading = true
                                errorMsg = null
                                runCatching {
                                    val normalized = OpenListApiClient.normalizeBaseUrl(serverUrl)
                                    if (needsInitSetup) {
                                        apiClient.initSetup(normalized, username.trim(), password, siteTitle.ifBlank { "OpenList" })
                                        needsInitSetup = false
                                    }
                                    val token = apiClient.login(
                                        targetBaseUrl = normalized,
                                        username = username.trim(),
                                        password = password,
                                        otpCode = otpCode.trim(),
                                        useLdap = useLdap,
                                    )
                                    val profile = ServerProfileEntity(
                                        id = UUID.randomUUID().toString(),
                                        name = serverName.ifBlank { normalized },
                                        baseUrl = normalized,
                                        username = username.trim(),
                                        token = token,
                                        isGuest = false,
                                        lastUsedAt = System.currentTimeMillis(),
                                    )
                                    onConnectSuccess(profile)
                                }.onFailure { err ->
                                    val msg = err.message ?: "Login failed"
                                    if (msg.contains("otp", ignoreCase = true) || msg.contains("2fa", ignoreCase = true) || msg.contains("402")) {
                                        showOtpField = true
                                    }
                                    errorMsg = msg
                                }
                                isLoading = false
                            }
                        },
                        enabled = !isLoading && serverUrl.isNotBlank() && username.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Color.White)
                        } else {
                            Icon(Icons.Rounded.Login, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (needsInitSetup) "Initialize & Sign In" else "Sign In", fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isLoading = true
                                errorMsg = null
                                runCatching {
                                    val normalized = OpenListApiClient.normalizeBaseUrl(serverUrl)
                                    val profile = ServerProfileEntity(
                                        id = UUID.randomUUID().toString(),
                                        name = "${serverName.ifBlank { normalized }} (Guest)",
                                        baseUrl = normalized,
                                        username = "guest",
                                        token = "",
                                        isGuest = true,
                                        lastUsedAt = System.currentTimeMillis(),
                                    )
                                    onConnectSuccess(profile)
                                }.onFailure { errorMsg = it.message }
                                isLoading = false
                            }
                        },
                        enabled = !isLoading && serverUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Rounded.PersonOutline, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Continue as Guest")
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
