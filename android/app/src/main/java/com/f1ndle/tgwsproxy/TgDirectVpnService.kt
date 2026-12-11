package com.f1ndle.tgwsproxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Per-app Android VpnService scoped STRICTLY to installed Telegram client apps.
 *
 * Lets the user turn OFF the local MTProto/SOCKS5 proxy inside Telegram completely
 * while keeping Telegram's whitelist bypass (VLESS + XHTTP) active directly.
 * All non-Telegram apps (browsers, banks, YouTube, system services) bypass this VPN.
 */
class TgDirectVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var debounceJob: Job? = null
    private var lastChannel: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopDirectVpn()
                return START_NOT_STICKY
            }
            ACTION_REFRESH -> {
                reevaluateNetworkAndRoute()
                return START_STICKY
            }
            else -> {
                val localPort = intent?.getIntExtra(EXTRA_LOCAL_PORT, 0) ?: 0
                startDirectVpn(localPort)
                return START_STICKY
            }
        }
    }

    private fun startDirectVpn(localPort: Int) {
        ensureChannel()
        if (isRunning && NativeProxy.nativeIsTunRunning()) {
            reevaluateNetworkAndRoute()
            return
        }

        val installedClients = TelegramClientHelper.findInstalledClients(this)
        if (installedClients.isEmpty()) {
            ProxyBridge.reportError("На устройстве не найден клиент Telegram для прямого обхода")
            stopSelf()
            return
        }

        val builder = Builder()
            .setSession("TG WS Proxy — Direct TG")
            .setMtu(1500)
            .addAddress("10.214.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("77.88.8.8")
            .addDnsServer("1.1.1.1")

        // Sink IPv6 traffic from Telegram inside the TUN so dual-stack mobile carriers
        // cannot bypass/stall Telegram outside the IPv4 whitelist tunnel.
        runCatching {
            builder.addAddress("fd00:214::1", 126)
            builder.addRoute("::", 0)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        var addedCount = 0
        for (client in installedClients) {
            try {
                builder.addAllowedApplication(client.packageName)
                addedCount++
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: Throwable) {
            }
        }

        if (addedCount == 0) {
            ProxyBridge.reportError("Не удалось привязать клиент Telegram к прямому туннелю")
            stopSelf()
            return
        }

        // Apply active VLESS channel (paid whitelist on mobile, or free Direct VLESS) into Rust RAM
        WhitelistManager.applyToNative(this)
        val channelNow = WhitelistManager.currentActiveChannel()
        lastChannel = channelNow

        // Mark active BEFORE establish() so ProxyService's NetworkCallback never mistakes
        // our own per-app Telegram VPN for an external system VPN and pauses itself.
        isEstablishing = true
        val pfd = try {
            builder.establish()
        } catch (e: Throwable) {
            isEstablishing = false
            ProxyBridge.reportError("Ошибка создания прямого туннеля: ${e.message}")
            stopSelf()
            return
        }
        if (pfd == null) {
            isEstablishing = false
            ProxyBridge.reportError("Нет разрешения VPN для прямого обхода Telegram")
            stopSelf()
            return
        }

        goForeground(buildStatusText(channelNow))
        val fd = pfd.detachFd()
        // Rust now owns `fd` (closes it on stop); clear our reference.
        vpnInterface = null

        val err = NativeProxy.nativeStartTun(fd, localPort)
        if (err != null) {
            isEstablishing = false
            ProxyBridge.reportError("Не удалось запустить прямой туннель: $err")
            stopDirectVpn()
            return
        }

        _running.value = true
        isEstablishing = false
        WhitelistManager.notifyChanged()
        ProxyBridge.onLog(
            "[direct-tg] Прямой обход Telegram запущен ($addedCount прил., " + when (channelNow) {
                WhitelistManager.CHANNEL_PAID -> "белые списки · моб. сеть)"
                WhitelistManager.CHANNEL_FREE -> "бесплатный VLESS Direct)"
                else -> "Wi-Fi · без XHTTP)"
            },
        )
        TrafficHistoryManager.recordEvent(this, "start", "Прямой обход Telegram включён")
        registerNetworkMonitor()
    }

    private fun stopDirectVpn() {
        unregisterNetworkMonitor()
        NativeProxy.nativeStopTun()
        try {
            vpnInterface?.close()
        } catch (_: Throwable) {
        }
        vpnInterface = null
        _running.value = false
        lastChannel = null
        WhitelistManager.notifyChanged()
        ProxyBridge.onLog("[direct-tg] Прямой обход Telegram остановлен")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun registerNetworkMonitor() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scheduleReevaluate()
            }

            override fun onLost(network: Network) {
                scheduleReevaluate()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    scheduleReevaluate()
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Throwable) {
        }
    }

    private fun unregisterNetworkMonitor() {
        debounceJob?.cancel()
        debounceJob = null
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Throwable) {
        }
    }

    private fun scheduleReevaluate() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(450L)
            reevaluateNetworkAndRoute()
        }
    }

    private fun reevaluateNetworkAndRoute() {
        if (!_running.value) return
        WhitelistManager.applyToNative(this)
        val nowChannel = WhitelistManager.currentActiveChannel()
        val prev = lastChannel
        lastChannel = nowChannel
        WhitelistManager.notifyChanged()
        if (prev != null && prev != nowChannel) {
            NativeProxy.nativeResetTunConnections()
            val msg = when (nowChannel) {
                WhitelistManager.CHANNEL_PAID -> "[direct-tg] Мобильная сеть — включён обход белых списков (XHTTP)"
                WhitelistManager.CHANNEL_FREE -> "[direct-tg] Переключено на бесплатный VLESS (Direct)"
                else -> "[direct-tg] Wi-Fi — обход белых списков на паузе"
            }
            ProxyBridge.onLog(msg)
            goForeground(buildStatusText(nowChannel))
        }
    }

    private fun buildStatusText(channel: String): String =
        when (channel) {
            WhitelistManager.CHANNEL_PAID -> "Прямой обход Telegram (белые списки · моб. сеть)"
            WhitelistManager.CHANNEL_FREE -> "Прямой обход Telegram (бесплатный VLESS)"
            else -> "Прямой обход Telegram (Wi-Fi · XHTTP на паузе)"
        }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Прямой обход Telegram",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun goForeground(statusText: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TgDirectVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("TG WS Proxy")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Остановить", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onRevoke() {
        stopDirectVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterNetworkMonitor()
        NativeProxy.nativeStopTun()
        _running.value = false
        WhitelistManager.notifyChanged()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "tgws_direct_vpn"
        private const val NOTIF_ID = 4202
        const val ACTION_START = "com.f1ndle.tgwsproxy.DIRECT_VPN_START"
        const val ACTION_STOP = "com.f1ndle.tgwsproxy.DIRECT_VPN_STOP"
        const val ACTION_REFRESH = "com.f1ndle.tgwsproxy.DIRECT_VPN_REFRESH"
        const val EXTRA_LOCAL_PORT = "local_port"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
        @Volatile
        private var isEstablishing: Boolean = false
        val isRunning: Boolean
            get() = _running.value
        val isActiveOrStarting: Boolean
            get() = isEstablishing || _running.value

        fun start(context: Context, localSocksPort: Int) {
            val intent = Intent(context, TgDirectVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LOCAL_PORT, localSocksPort)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!_running.value && !NativeProxy.nativeIsTunRunning()) return
            val intent = Intent(context, TgDirectVpnService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Throwable) {
                NativeProxy.nativeStopTun()
                _running.value = false
                WhitelistManager.notifyChanged()
            }
        }

        fun refresh(context: Context) {
            if (!_running.value) return
            val intent = Intent(context, TgDirectVpnService::class.java).apply {
                action = ACTION_REFRESH
            }
            try {
                context.startService(intent)
            } catch (_: Throwable) {
            }
        }
    }
}
