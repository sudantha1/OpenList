package dev.openlist.android.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.openlist.android.data.cache.CacheStats
import dev.openlist.android.data.cache.SmartCacheManager
import dev.openlist.android.data.model.User
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.data.prefs.*
import dev.openlist.android.ui.theme.AppThemeMode
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandEmerald
import dev.openlist.android.ui.theme.BrandIndigo
import dev.openlist.android.ui.theme.BrandRose
import dev.openlist.android.util.FormatUtils
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class SettingsTab(val title: String) {
    PLAYER("NextPlayer"),
    GESTURES("Gestures"),
    SUBTITLES("Audio & Subs"),
    CACHE("Smart Cache"),
    APPEARANCE("Appearance"),
    ACCOUNT("Account"),
}

@Composable
fun SettingsScreen(
    apiClient: OpenListApiClient,
    currentUser: User?,
    serverName: String,
    appPrefs: AppPreferences,
    prefsRepo: AppPreferencesRepository,
    cacheManager: SmartCacheManager,
    onSwitchServer: () -> Unit,
    onLogout: () -> Unit,
    onSnackbar: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(SettingsTab.PLAYER) }
    var cacheStats by remember { mutableStateOf(CacheStats()) }

    fun refreshStats() {
        scope.launch { cacheStats = cacheManager.getCacheStats() }
    }

    LaunchedEffect(activeTab) {
        if (activeTab == SettingsTab.CACHE) refreshStats()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(SettingsTab.entries) { tab ->
                    FilterChip(selected = activeTab == tab, onClick = { activeTab = tab }, label = { Text(tab.title) })
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                when (activeTab) {
                    SettingsTab.PLAYER -> {
                        val p = appPrefs.player
                        item { SectionHeader("NextPlayer Core Engine & Decoder") }
                        item {
                            OptionChipCard(
                                title = "Default Video Decoder",
                                subtitle = "AUTO, Hardware MediaCodec, HW+ (FFmpeg extractor), or FFmpeg Software",
                                options = VideoDecoderMode.entries.map { it.name.replace('_', '+') },
                                selectedIndex = VideoDecoderMode.entries.indexOf(p.defaultVideoDecoder),
                                onSelect = { idx ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(defaultVideoDecoder = VideoDecoderMode.entries[idx]) }
                                    }
                                },
                            )
                        }
                        item {
                            OptionChipCard(
                                title = "Default Audio Decoder",
                                subtitle = "FFmpeg decodes AC3, EAC3, DTS, TrueHD, FLAC natively",
                                options = AudioDecoderMode.entries.map { it.name },
                                selectedIndex = AudioDecoderMode.entries.indexOf(p.defaultAudioDecoder),
                                onSelect = { idx ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(defaultAudioDecoder = AudioDecoderMode.entries[idx]) }
                                    }
                                },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "HDR Playback",
                                subtitle = "Disable to SDR tone-map HDR video on Android 12+",
                                checked = p.enableHdrPlayback,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(enableHdrPlayback = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Resume Playback",
                                subtitle = "Remember last video position locally and sync with OpenList",
                                checked = p.resume == ResumeMode.YES,
                                onCheckedChange = { v ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(resume = if (v) ResumeMode.YES else ResumeMode.NO) }
                                    }
                                },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Autoplay Next Video",
                                subtitle = "Automatically play next video in folder queue",
                                checked = p.autoplay,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(autoplay = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Auto Picture-in-Picture (PiP)",
                                subtitle = "Enter PiP automatically when leaving player while playing",
                                checked = p.autoPip,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(autoPip = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Auto Background Play",
                                subtitle = "Keep audio playing in background if PiP is disabled",
                                checked = p.autoBackgroundPlay,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(autoBackgroundPlay = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Remember Track Selections",
                                subtitle = "Persist chosen audio & subtitle track per video",
                                checked = p.rememberSelections,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(rememberSelections = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Remember Player Brightness",
                                subtitle = "Restore your custom brightness level across videos",
                                checked = p.rememberBrightness,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(rememberBrightness = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Tunneled Playback",
                                subtitle = "Use hardware video tunneling for smoother 4K HDR on supported SoCs",
                                checked = p.enableTunneledPlayback,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(enableTunneledPlayback = v) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Default Playback Speed",
                                valueLabel = "${"%.2f".format(p.defaultPlaybackSpeed)}x",
                                value = p.defaultPlaybackSpeed,
                                range = 0.5f..2.5f,
                                onValueChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(defaultPlaybackSpeed = (v * 20).roundToInt() / 20f) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Controls Auto-Hide Timeout",
                                valueLabel = if (p.controllerAutoHideTimeoutSec == 0) "Off" else "${p.controllerAutoHideTimeoutSec}s",
                                value = p.controllerAutoHideTimeoutSec.toFloat(),
                                range = 0f..15f,
                                onValueChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(controllerAutoHideTimeoutSec = v.roundToInt()) } } },
                            )
                        }
                        item {
                            OptionChipCard(
                                title = "Default Screen Orientation",
                                subtitle = "Orientation when opening video player",
                                options = ScreenOrientationMode.entries.map { it.name.replace('_', ' ') },
                                selectedIndex = ScreenOrientationMode.entries.indexOf(p.screenOrientation),
                                onSelect = { idx ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(screenOrientation = ScreenOrientationMode.entries[idx]) }
                                    }
                                },
                            )
                        }
                        item {
                            OptionChipCard(
                                title = "Default Aspect Ratio",
                                subtitle = "Video scaling mode",
                                options = VideoContentScaleMode.entries.map { it.name.replace('_', ' ') },
                                selectedIndex = VideoContentScaleMode.entries.indexOf(p.videoContentScale),
                                onSelect = { idx ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(videoContentScale = VideoContentScaleMode.entries[idx]) }
                                    }
                                },
                            )
                        }
                    }

                    SettingsTab.GESTURES -> {
                        val p = appPrefs.player
                        item { SectionHeader("NextPlayer Touch Gestures") }
                        item {
                            ToggleSettingCard(
                                title = "Horizontal Swipe to Seek",
                                subtitle = "Scrub video smoothly by swiping left/right",
                                checked = p.useSeekControls,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(useSeekControls = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Left Vertical Swipe Brightness",
                                subtitle = "Adjust screen brightness smoothly on left side",
                                checked = p.enableBrightnessSwipeGesture,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(enableBrightnessSwipeGesture = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Right Vertical Swipe Volume",
                                subtitle = "Adjust volume & boost up to 200% on right side",
                                checked = p.enableVolumeSwipeGesture,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(enableVolumeSwipeGesture = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Pinch to Zoom & Pan",
                                subtitle = "Zoom video up to 400% with two fingers",
                                checked = p.useZoomControls,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(useZoomControls = v, enablePanGesture = v) } } },
                            )
                        }
                        item {
                            OptionChipCard(
                                title = "Double-Tap Gesture",
                                subtitle = "Action on double-tapping screen zones",
                                options = DoubleTapGestureMode.entries.map { it.name.replace('_', ' ') },
                                selectedIndex = DoubleTapGestureMode.entries.indexOf(p.doubleTapGesture),
                                onSelect = { idx ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(doubleTapGesture = DoubleTapGestureMode.entries[idx]) }
                                    }
                                },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Seek Increment",
                                valueLabel = "${p.seekIncrementSec} sec",
                                value = p.seekIncrementSec.toFloat(),
                                range = 5f..60f,
                                onValueChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(seekIncrementSec = v.roundToInt()) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Long-Press Speed Boost",
                                subtitle = "Hold screen to temporarily play faster",
                                checked = p.useLongPressControls,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(useLongPressControls = v) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Long-Press Speed",
                                valueLabel = "${"%.1f".format(p.longPressControlsSpeed)}x",
                                value = p.longPressControlsSpeed,
                                range = 1.25f..4.0f,
                                onValueChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(longPressControlsSpeed = (v * 4).roundToInt() / 4f) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Seek Gesture Sensitivity",
                                valueLabel = "${(p.seekSensitivity * 100).roundToInt()}%",
                                value = p.seekSensitivity,
                                range = 0.1f..2.0f,
                                onValueChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(seekSensitivity = v) } } },
                            )
                        }
                    }

                    SettingsTab.SUBTITLES -> {
                        val p = appPrefs.player
                        item { SectionHeader("Audio Engine") }
                        item {
                            ToggleSettingCard(
                                title = "Volume Boost (LoudnessEnhancer)",
                                subtitle = "Boost quiet movies up to 200% (+20 dB)",
                                checked = p.enableVolumeBoost,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(enableVolumeBoost = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Pause on Headset Disconnect",
                                subtitle = "Pause immediately when headphones unplug",
                                checked = p.pauseOnHeadsetDisconnect,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(pauseOnHeadsetDisconnect = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Require Audio Focus",
                                subtitle = "Pause when another app plays audio",
                                checked = p.requireAudioFocus,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(requireAudioFocus = v) } } },
                            )
                        }
                        item { SectionHeader("Subtitles (NextLib FFmpeg + Charset Auto-Detect)") }
                        item {
                            ToggleSettingCard(
                                title = "Auto-Load Sibling Subtitles",
                                subtitle = "Automatically attach matching .srt/.ass/.vtt files from same OpenList folder",
                                checked = p.autoLoadSiblingSubtitles,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(autoLoadSiblingSubtitles = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Use System Caption Style",
                                subtitle = "Use Android accessibility caption appearance",
                                checked = p.useSystemCaptionStyle,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(useSystemCaptionStyle = v) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Subtitle Text Size",
                                valueLabel = "${p.subtitleTextSizeSp} sp",
                                value = p.subtitleTextSizeSp.toFloat(),
                                range = 12f..48f,
                                onValueChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(subtitleTextSizeSp = v.roundToInt()) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Bold Subtitles",
                                subtitle = "Render crisp bold subtitle text",
                                checked = p.subtitleTextBold,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(subtitleTextBold = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Subtitle Background Box",
                                subtitle = "Show dark translucent backdrop behind captions",
                                checked = p.subtitleBackground,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(subtitleBackground = v) } } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Apply Embedded SSA/ASS Styles",
                                subtitle = "Preserve styled anime/movie subtitle typography",
                                checked = p.applyEmbeddedStyles,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updatePlayerPreferences { it.copy(applyEmbeddedStyles = v) } } },
                            )
                        }
                        item {
                            OptionChipCard(
                                title = "Subtitle Font",
                                subtitle = "Typeface for plain text subtitles",
                                options = SubtitleFontMode.entries.map { it.name.replace('_', ' ') },
                                selectedIndex = SubtitleFontMode.entries.indexOf(p.subtitleFont),
                                onSelect = { idx ->
                                    scope.launch {
                                        prefsRepo.updatePlayerPreferences { it.copy(subtitleFont = SubtitleFontMode.entries[idx]) }
                                    }
                                },
                            )
                        }
                    }

                    SettingsTab.CACHE -> {
                        val c = appPrefs.cache
                        item { SectionHeader("Smart Multi-Tier Cache (Auto-Expiring Anti-Lag)") }
                        item {
                            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Total Cache Usage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${FormatUtils.formatBytes(cacheStats.totalBytes)} / ${c.totalCacheLimitMb} MB",
                                            color = BrandCyan,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    val ratio = (cacheStats.totalBytes.toFloat() / (c.totalCacheLimitMb.coerceAtLeast(64) * 1024f * 1024f)).coerceIn(0f, 1f)
                                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth(), color = BrandCyan)
                                    CacheTierRow("Directory & API Cache (${cacheStats.apiEntryCount} items)", cacheStats.apiCacheBytes) {
                                        scope.launch { cacheManager.clearApiCache(); refreshStats(); onSnackbar("API cache cleared") }
                                    }
                                    CacheTierRow("Thumbnails & Photos Cache", cacheStats.imageCacheBytes) {
                                        scope.launch { cacheManager.clearImageCache(); refreshStats(); onSnackbar("Image cache cleared") }
                                    }
                                    CacheTierRow("Video/Audio Stream Cache", cacheStats.mediaStreamCacheBytes) {
                                        scope.launch { cacheManager.clearMediaStreamCache(); refreshStats(); onSnackbar("Media stream cache cleared") }
                                    }
                                    CacheTierRow("Cached Offline Files (${cacheStats.downloadedFilesCount})", cacheStats.downloadedFilesBytes) {
                                        scope.launch { cacheManager.clearDownloadedFilesCache(); refreshStats(); onSnackbar("File cache cleared") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                                        FilledTonalButton(onClick = {
                                            scope.launch {
                                                cacheManager.runMaintenance()
                                                refreshStats()
                                                onSnackbar("Expired cache entries cleaned")
                                            }
                                        }) { Text("Clean Expired Now") }
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                cacheManager.clearAllCaches()
                                                refreshStats()
                                                onSnackbar("All caches cleared")
                                            }
                                        }) { Text("Clear All", color = BrandRose) }
                                    }
                                }
                            }
                        }
                        item {
                            ToggleSettingCard(
                                title = "Enable Smart Caching",
                                subtitle = "Avoid re-downloading listings, thumbnails, and video chunks",
                                checked = c.enabled,
                                onCheckedChange = { v -> scope.launch { prefsRepo.updateCachePreferences { it.copy(enabled = v) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Folder Listing Expiry (TTL)",
                                valueLabel = "${c.apiTtlMinutes} min",
                                value = c.apiTtlMinutes.toFloat(),
                                range = 2f..120f,
                                onValueChange = { v -> scope.launch { prefsRepo.updateCachePreferences { it.copy(apiTtlMinutes = v.roundToInt()) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Image & File Auto-Expire Time",
                                valueLabel = "${c.downloadedFileTtlHours} hours",
                                value = c.downloadedFileTtlHours.toFloat(),
                                range = 6f..168f,
                                onValueChange = { v -> scope.launch { prefsRepo.updateCachePreferences { it.copy(downloadedFileTtlHours = v.roundToInt()) } } },
                            )
                        }
                        item {
                            SliderSettingCard(
                                title = "Max Total Cache Size (LRU Auto-Trim)",
                                valueLabel = "${c.totalCacheLimitMb} MB",
                                value = c.totalCacheLimitMb.toFloat(),
                                range = 256f..4096f,
                                onValueChange = { v ->
                                    val mb = (v / 128f).roundToInt() * 128
                                    scope.launch {
                                        prefsRepo.updateCachePreferences {
                                            it.copy(
                                                totalCacheLimitMb = mb,
                                                mediaStreamCacheMaxMb = (mb * 0.5).toInt(),
                                                imageCacheMaxMb = (mb * 0.25).toInt(),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }

                    SettingsTab.APPEARANCE -> {
                        item { SectionHeader("Theme & Visual Smoothness") }
                        item {
                            OptionChipCard(
                                title = "App Theme",
                                subtitle = "Choose Midnight Dark, Crisp Light, or System",
                                options = AppThemeMode.entries.map { it.name },
                                selectedIndex = AppThemeMode.entries.indexOf(appPrefs.themeMode),
                                onSelect = { idx ->
                                    scope.launch { prefsRepo.setThemeMode(AppThemeMode.entries[idx]) }
                                },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Pure Black AMOLED Dark",
                                subtitle = "True #000000 background for OLED screens",
                                checked = appPrefs.amoledDark,
                                onCheckedChange = { v -> scope.launch { prefsRepo.setAmoledDark(v) } },
                            )
                        }
                        item {
                            ToggleSettingCard(
                                title = "Material You Dynamic Color",
                                subtitle = "Match wallpaper accent colors (Android 12+)",
                                checked = appPrefs.dynamicColor,
                                onCheckedChange = { v -> scope.launch { prefsRepo.setDynamicColor(v) } },
                            )
                        }
                    }

                    SettingsTab.ACCOUNT -> {
                        item { SectionHeader("Connected OpenList Server") }
                        item {
                            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(serverName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text(apiClient.baseUrl, style = MaterialTheme.typography.bodySmall, color = BrandCyan)
                                    Text(
                                        "User: ${currentUser?.username ?: "Guest"} • Role: ${if (currentUser?.isAdmin == true) "Admin" else if (currentUser?.isGuest == true) "Guest" else "User"}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(onClick = onSwitchServer) {
                                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Switch Server")
                                        }
                                        OutlinedButton(onClick = onLogout) {
                                            Icon(Icons.Rounded.Logout, contentDescription = null, tint = BrandRose, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Sign Out", color = BrandRose)
                                        }
                                    }
                                }
                            }
                        }
                        if (currentUser != null && !currentUser.isGuest) {
                            item {
                                AccountSecurityCard(apiClient = apiClient, user = currentUser, onSnackbar = onSnackbar)
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }
}

@Composable
private fun AccountSecurityCard(apiClient: OpenListApiClient, user: User, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var newPassword by remember { mutableStateOf("") }
    var twoFaSecret by remember { mutableStateOf<String?>(null) }
    var twoFaCode by remember { mutableStateOf("") }

    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Account & 2FA Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = newPassword,
                onValueChange = { newPassword = it },
                label = { Text("New Password") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    scope.launch {
                        runCatching { apiClient.updateMe(user.username, newPassword) }
                            .onSuccess { newPassword = ""; onSnackbar("Password updated") }
                            .onFailure { onSnackbar("Error: ${it.message}") }
                    }
                },
                enabled = newPassword.length >= 4,
            ) { Text("Update Password") }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("2FA Status: ${if (user.otp) "Enabled" else "Not configured"}", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(onClick = {
                    scope.launch {
                        runCatching { apiClient.generate2FA() }
                            .onSuccess { twoFaSecret = it.secret }
                            .onFailure { onSnackbar("2FA error: ${it.message}") }
                    }
                }) { Text("Setup 2FA") }
            }
            twoFaSecret?.let { secret ->
                Text("TOTP Secret: $secret", style = MaterialTheme.typography.labelMedium, color = BrandEmerald)
                OutlinedTextField(value = twoFaCode, onValueChange = { twoFaCode = it }, label = { Text("Enter 6-digit code") }, singleLine = true)
                Button(onClick = {
                    scope.launch {
                        runCatching { apiClient.verify2FA(twoFaCode.trim(), secret) }
                            .onSuccess { twoFaSecret = null; twoFaCode = ""; onSnackbar("2FA Enabled!") }
                            .onFailure { onSnackbar("Invalid code: ${it.message}") }
                    }
                }) { Text("Verify & Enable 2FA") }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = BrandCyan,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun ToggleSettingCard(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SliderSettingCard(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = BrandCyan)
            }
            Slider(value = value.coerceIn(range), onValueChange = onValueChange, valueRange = range)
        }
    }
}

@Composable
private fun OptionChipCard(
    title: String,
    subtitle: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(options.size) { idx ->
                    FilterChip(
                        selected = idx == selectedIndex,
                        onClick = { onSelect(idx) },
                        label = { Text(options[idx]) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CacheTierRow(label: String, bytes: Long, onClear: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(FormatUtils.formatBytes(bytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onClear) { Text("Clear") }
    }
}
