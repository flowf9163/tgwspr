package com.f1ndle.tgwsproxy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.f1ndle.tgwsproxy.ui.ProxyScreen
import com.f1ndle.tgwsproxy.ui.TgWsTheme
import com.f1ndle.tgwsproxy.ui.UpdateDialogs

class MainActivity : ComponentActivity() {
    private val viewModel: ProxyViewModel by viewModels()
    private val updateViewModel: UpdateViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            val config by viewModel.config.collectAsStateWithLifecycle()

            LaunchedEffect(config.hideFromRecents) {
                if (config.hideFromRecents) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            TgWsTheme(themeMode = config.themeMode) {
                ProxyScreen(viewModel, updateViewModel)
                UpdateDialogs(updateViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        intent.dataString?.let { viewModel.handleDeepLink(it) }
        when (intent.getStringExtra(EXTRA_SHORTCUT_ACTION)) {
            SHORTCUT_TOGGLE -> viewModel.toggleRunning()
            SHORTCUT_RECONNECT -> {
                if (ProxyBridge.running.value || NativeProxy.nativeIsRunning()) {
                    viewModel.reconnect()
                } else {
                    viewModel.start()
                }
            }
            SHORTCUT_OPEN_TG -> viewModel.openLink()
            SHORTCUT_DIAGNOSTICS -> viewModel.openDiagnosticsAndRun()
        }
    }

    override fun onResume() {
        super.onResume()
        ProxyBridge.syncFromNative()
        updateViewModel.onResume()
        viewModel.refreshKeepAliveStatus()
        viewModel.refreshLanIp()
        viewModel.refreshBatteryStatus()
        viewModel.refreshHistory()
    }

    companion object {
        const val EXTRA_SHORTCUT_ACTION = "shortcut_action"
        const val SHORTCUT_TOGGLE = "toggle"
        const val SHORTCUT_RECONNECT = "reconnect"
        const val SHORTCUT_OPEN_TG = "open_tg"
        const val SHORTCUT_DIAGNOSTICS = "diagnostics"
    }
}
