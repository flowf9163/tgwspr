package com.f1ndle.tgwsproxy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Public Broadcast Intent API for external automation apps
 * (Tasker, MacroDroid, Samsung Modes & Routines, Xiaomi Automation, etc.).
 *
 * Actions:
 *  - com.f1ndle.tgwsproxy.ACTION_START
 *  - com.f1ndle.tgwsproxy.ACTION_STOP
 *  - com.f1ndle.tgwsproxy.ACTION_TOGGLE
 *  - com.f1ndle.tgwsproxy.ACTION_RECONNECT
 *  - com.f1ndle.tgwsproxy.ACTION_SWITCH_PROFILE (extra "profile": profile name or mobile/wifi/hard_dpi)
 */
class ProxyAutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NativeProxy.load()
        ProxyBridge.syncFromNative()
        when (intent.action) {
            ACTION_START -> {
                if (!NativeProxy.nativeIsRunning()) {
                    val args = ProxySettingsRepository.getSavedArgs(context)
                    ProxyService.start(context, args)
                    TrafficHistoryManager.recordEvent(context, "auto", "Запуск через автоматизацию")
                }
            }

            ACTION_STOP -> {
                if (NativeProxy.nativeIsRunning() || ProxyBridge.running.value) {
                    ProxyService.stop(context)
                    TrafficHistoryManager.recordEvent(context, "auto", "Остановка через автоматизацию")
                }
            }

            ACTION_TOGGLE -> {
                val running = ProxyBridge.running.value || NativeProxy.nativeIsRunning()
                if (running) {
                    ProxyService.stop(context)
                    TrafficHistoryManager.recordEvent(context, "auto", "Остановка (toggle)")
                } else {
                    val args = ProxySettingsRepository.getSavedArgs(context)
                    ProxyService.start(context, args)
                    TrafficHistoryManager.recordEvent(context, "auto", "Запуск (toggle)")
                }
            }

            ACTION_RECONNECT -> {
                if (NativeProxy.nativeIsRunning()) {
                    ProxyService.reconnect(context)
                }
            }

            ACTION_SWITCH_PROFILE -> {
                val requested = intent.getStringExtra(EXTRA_PROFILE)?.trim().orEmpty()
                if (requested.isEmpty()) return
                val repo = ProxySettingsRepository(context)
                val matchedPreset = when (requested.lowercase()) {
                    "mobile", "мобильный" -> ProxyPreset.MOBILE
                    "wifi", "wi-fi" -> ProxyPreset.WIFI
                    "hard_dpi", "dpi", "жёсткий dpi" -> ProxyPreset.HARD_DPI
                    else -> null
                }
                val appliedLabel: String? = if (matchedPreset != null) {
                    repo.applyPreset(matchedPreset)
                    matchedPreset.id
                } else {
                    val custom = ProfilesManager.findByName(context, requested)
                    if (custom != null) {
                        repo.applyProfile(custom)
                        custom.name
                    } else {
                        null
                    }
                }
                if (appliedLabel != null) {
                    ProxyBridge.notifyConfigChanged()
                    TrafficHistoryManager.recordEvent(context, "profile", "Профиль (Intent) → $appliedLabel")
                    if (NativeProxy.nativeIsRunning()) {
                        val args = repo.config.value.buildCliArgs()
                        ProxyService.restart(context, args)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_START = "com.f1ndle.tgwsproxy.ACTION_START"
        const val ACTION_STOP = "com.f1ndle.tgwsproxy.ACTION_STOP"
        const val ACTION_TOGGLE = "com.f1ndle.tgwsproxy.ACTION_TOGGLE"
        const val ACTION_RECONNECT = "com.f1ndle.tgwsproxy.ACTION_RECONNECT"
        const val ACTION_SWITCH_PROFILE = "com.f1ndle.tgwsproxy.ACTION_SWITCH_PROFILE"
        const val EXTRA_PROFILE = "profile"
    }
}
