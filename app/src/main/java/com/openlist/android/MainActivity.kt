package com.openlist.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openlist.android.service.TransferForegroundService
import com.openlist.android.ui.navigation.OpenListNavGraph
import com.openlist.android.ui.theme.OpenListTheme

class MainActivity : ComponentActivity() {

    private var pendingSharedUris by mutableStateOf<List<Uri>>(emptyList())
    private var openTransfersTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as OpenListApp
        enableEdgeToEdge()
        consumeIncomingIntent(intent, app)

        setContent {
            val settings by app.container.settingsRepository.settingsFlow.collectAsStateWithLifecycle()

            val notificationPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
                onResult = {}
            )

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            OpenListTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor
            ) {
                OpenListNavGraph(
                    container = app.container,
                    pendingSharedUris = pendingSharedUris,
                    onConsumeSharedUris = { pendingSharedUris = emptyList() },
                    openTransfersTrigger = openTransfersTrigger
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIncomingIntent(intent, application as OpenListApp)
    }

    private fun consumeIncomingIntent(incoming: Intent?, app: OpenListApp) {
        if (incoming == null) return

        if (incoming.getBooleanExtra(TransferForegroundService.EXTRA_OPEN_UPLOAD_SHEET, false)) {
            app.container.transferManager.expandUploadPopup()
            incoming.removeExtra(TransferForegroundService.EXTRA_OPEN_UPLOAD_SHEET)
        }

        if (incoming.getBooleanExtra(TransferForegroundService.EXTRA_OPEN_TRANSFERS, false)) {
            openTransfersTrigger++
            incoming.removeExtra(TransferForegroundService.EXTRA_OPEN_TRANSFERS)
        }

        when (incoming.action) {
            Intent.ACTION_SEND -> {
                val uris = LinkedHashSet<Uri>()
                IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { uris.add(it) }
                incoming.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { uris.add(it) }
                    }
                }
                if (uris.isNotEmpty()) {
                    pendingSharedUris = uris.toList()
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = LinkedHashSet<Uri>()
                IntentCompat.getParcelableArrayListExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { uris.addAll(it) }
                incoming.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { uris.add(it) }
                    }
                }
                if (uris.isNotEmpty()) {
                    pendingSharedUris = uris.toList()
                }
            }
        }
    }
}
