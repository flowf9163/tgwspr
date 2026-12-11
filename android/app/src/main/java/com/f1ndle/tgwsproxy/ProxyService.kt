package com.f1ndle.tgwsproxy

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class ProxyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * True while this service is the one that started the proxy.  The native
     * worker reports startup failures asynchronously via [NativeProxy.onNativeError];
     * when `running` flips to false underneath us, tear down the foreground
     * notification and stop instead of leaving "Running" up with no listener.
     */
    private var proxyStarted = false
    private var pausedByVpn = false
    private var pausedArgs: String? = null
    private var statsJob: Job? = null
    private var lastNotificationText: String = ""
    private var lastTrackedUp: Long = 0L
    private var lastTrackedDown: Long = 0L
    private var lastTrackedWatchdog: Long = 0L
    private var statsPollCount: Int = 0

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetworkHandle: Long? = null
    private var lastTransportSignature: Int? = null
    private var pendingReconnectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        scope.launch {
            ProxyBridge.running.collect { isRunning ->
                ProxyTileService.requestUpdate(this@ProxyService)
                ProxyWidgetProvider.requestUpdate(this@ProxyService)
                if (proxyStarted && !isRunning && !pausedByVpn) {
                    proxyStarted = false
                    stopStatsPoller()
                    unregisterNetworkMonitor()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (NativeProxy.nativeIsRunning()) {
                    ProxyBridge.setRunning(true)
                    proxyStarted = true
                    goForeground(getString(R.string.status_running))
                    startStatsPoller()
                    registerNetworkMonitor()
                } else {
                    val args = intent.getStringExtra(EXTRA_ARGS) ?: ProxySettingsRepository.getSavedArgs(this)
                    startProxy(args)
                }
            }
            ACTION_RECONNECT -> reconnectProxy(reason = getString(R.string.reconnect_manual_reason))
            ACTION_RESTART -> {
                val newArgs = intent.getStringExtra(EXTRA_ARGS) ?: ProxySettingsRepository.getSavedArgs(this)
                scope.launch {
                    proxyStarted = false
                    stopStatsPoller()
                    unregisterNetworkMonitor()
                    withContext(Dispatchers.IO) {
                        if (NativeProxy.nativeIsRunning()) {
                            NativeProxy.nativeStop()
                        }
                    }
                    delay(180L)
                    startProxy(newArgs)
                }
            }
            ACTION_STOP -> stopProxy()
            else -> {
                if (NativeProxy.nativeIsRunning()) {
                    ProxyBridge.setRunning(true)
                    proxyStarted = true
                    goForeground(getString(R.string.status_running))
                    startStatsPoller()
                    registerNetworkMonitor()
                } else {
                    val args = prefs().getString(PREF_ARGS, null) ?: ProxySettingsRepository.getSavedArgs(this)
                    startProxy(args)
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (proxyStarted || NativeProxy.nativeIsRunning()) {
            goForeground(lastNotificationText.ifBlank { getString(R.string.status_running) })
            scheduleRevivalAlarm()
        }
    }

    override fun onDestroy() {
        val unexpectedKill = proxyStarted
        if (unexpectedKill) {
            scheduleRevivalAlarm()
        }
        stopStatsPoller()
        unregisterNetworkMonitor()
        scope.cancel()
        stopNative()
        ProxyTileService.requestUpdate(this)
        ProxyWidgetProvider.requestUpdate(this)
        super.onDestroy()
    }

    private fun scheduleRevivalAlarm() {
        try {
            val restartIntent = Intent(applicationContext, ProxyService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ARGS, prefs().getString(PREF_ARGS, null) ?: ProxySettingsRepository.getSavedArgs(this@ProxyService))
            }
            val pendingIntent = PendingIntent.getService(
                applicationContext,
                REVIVAL_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val triggerTime = SystemClock.elapsedRealtime() + 1000
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerTime,
                    pendingIntent,
                )
            } else {
                alarmManager.setExact(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerTime,
                    pendingIntent,
                )
            }
        } catch (e: Throwable) {
            android.util.Log.e("ProxyService", "Failed to schedule revival alarm", e)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        NativeProxy.nativeTrimMemory()
    }

    private fun startProxy(args: String) {
        pausedByVpn = false
        ProxyBridge.setPausedByVpn(false)
        prefs().edit { putString(PREF_ARGS, args) }
        ProxyBridge.clearError()
        goForeground(getString(R.string.status_starting))
        proxyStarted = true
        WhitelistManager.applyToNative(this)
        val error = NativeProxy.nativeStart(args)
        if (error != null) {
            proxyStarted = false
            ProxyBridge.reportError(error)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else if (ProxyBridge.error.value != null) {
            proxyStarted = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            ProxyBridge.setRunning(true)
            if (NativeProxy.nativeIsRunning()) {
                lastTrackedUp = 0L
                lastTrackedDown = 0L
                lastTrackedWatchdog = 0L
                statsPollCount = 0
                TrafficHistoryManager.recordEvent(this, "start", "Прокси запущен")
                goForeground(getString(R.string.status_running))
                startStatsPoller()
                registerNetworkMonitor()
                scope.launch(Dispatchers.IO) {
                    val repo = ProxySettingsRepository(this@ProxyService)
                    val config = repo.config.value
                    if (config.keepAliveEnabled) {
                        try {
                            com.f1ndle.tgwsproxy.keepalive.KeepAliveManager.applyKeepAlive(this@ProxyService, config)
                        } catch (e: Throwable) {
                            android.util.Log.e("ProxyService", "Failed to apply keep-alive", e)
                        }
                    }
                }
            } else {
                proxyStarted = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun reconnectProxy(reason: String) {
        if (!NativeProxy.nativeIsRunning()) return
        scope.launch(Dispatchers.IO) {
            try {
                NativeProxy.nativeResetConnections()
                ProxyBridge.onLog("[service] $reason")
                TrafficHistoryManager.recordEvent(this@ProxyService, "net", reason)
            } catch (e: Throwable) {
                android.util.Log.e("ProxyService", "Reconnect reset failed", e)
            }
        }
        updateNotificationText(getString(R.string.status_reconnecting))
    }

    private fun startStatsPoller() {
        if (statsJob?.isActive == true) return
        statsJob = scope.launch {
            while (isActive && proxyStarted) {
                if (NativeProxy.nativeIsRunning()) {
                    val raw = withContext(Dispatchers.Default) {
                        try {
                            NativeProxy.nativeGetStats().orEmpty()
                        } catch (_: Throwable) {
                            ""
                        }
                    }
                    if (raw.isNotEmpty()) {
                        ProxyBridge.updateStatsFromNative(raw)
                        val stats = ProxyBridge.stats.value
                        val deltaUp = if (stats.bytesUp >= lastTrackedUp) stats.bytesUp - lastTrackedUp else stats.bytesUp
                        val deltaDown = if (stats.bytesDown >= lastTrackedDown) stats.bytesDown - lastTrackedDown else stats.bytesDown
                        lastTrackedUp = stats.bytesUp
                        lastTrackedDown = stats.bytesDown
                        if (deltaUp > 0L || deltaDown > 0L) {
                            val isWifi = isCurrentlyOnWifi()
                            withContext(Dispatchers.IO) {
                                TrafficHistoryManager.recordTrafficDelta(
                                    this@ProxyService,
                                    deltaUp,
                                    deltaDown,
                                    isWifi,
                                )
                            }
                        }
                        if (stats.watchdogRecoveries > lastTrackedWatchdog) {
                            lastTrackedWatchdog = stats.watchdogRecoveries
                            withContext(Dispatchers.IO) {
                                TrafficHistoryManager.recordEvent(
                                    this@ProxyService,
                                    "watchdog",
                                    "Watchdog: авто-восстановление канала (#${stats.watchdogRecoveries})",
                                )
                            }
                        }
                        val summary = buildNotificationSummary(stats)
                        updateNotificationText(summary)
                        ProxyWidgetProvider.requestUpdate(this@ProxyService)
                        statsPollCount++
                        if (statsPollCount % 2 == 0) {
                            ProxyTileService.requestUpdate(this@ProxyService)
                        }
                    }
                }
                delay(STATS_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopStatsPoller() {
        statsJob?.cancel()
        statsJob = null
    }

    private fun buildNotificationSummary(stats: ProxyStatsData): String {
        val routePart = if (stats.lastRoute.isNotBlank()) stats.lastRoute else getString(R.string.status_running)
        if (stats.bytesUp == 0L && stats.bytesDown == 0L && stats.totalConnections == 0L) {
            return "$routePart · ${getString(R.string.stats_waiting_short)}"
        }
        val up = NetworkUtils.formatBytes(stats.bytesUp)
        val down = NetworkUtils.formatBytes(stats.bytesDown)
        return "$routePart · ↑$up ↓$down · ${stats.activeConnections} акт."
    }

    private fun registerNetworkMonitor() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        lastNetworkHandle = null
        lastTransportSignature = null

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkEvent(cm, network)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                handleNetworkEvent(cm, network, networkCapabilities)
            }
        }

        try {
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Throwable) {
            android.util.Log.w("ProxyService", "Failed to register network callback", e)
        }
    }

    private fun unregisterNetworkMonitor() {
        pendingReconnectJob?.cancel()
        pendingReconnectJob = null
        val cb = networkCallback ?: return
        networkCallback = null
        lastNetworkHandle = null
        lastTransportSignature = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Throwable) {
        }
    }

    private fun handleNetworkEvent(
        cm: ConnectivityManager,
        network: Network,
        capsOverride: NetworkCapabilities? = null,
    ) {
        val handle = network.networkHandle
        val caps = capsOverride ?: try {
            cm.getNetworkCapabilities(network)
        } catch (_: Throwable) {
            null
        }
        val transportSig = computeTransportSignature(caps)

        val prevHandle = lastNetworkHandle
        val prevTransport = lastTransportSignature
        lastNetworkHandle = handle
        lastTransportSignature = transportSig

        // Ignore the initial registration callback when service just started.
        if (prevHandle == null) return
        if (prevHandle == handle && prevTransport == transportSig) return

        val autoPauseVpn = ProxySettingsRepository.isAutoPauseOnVpnEnabled(this)
        val vpnNow = !TgDirectVpnService.isActiveOrStarting &&
            (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true || isAnyVpnActive(cm))
        if (autoPauseVpn) {
            if (vpnNow && !pausedByVpn && proxyStarted) {
                pausedByVpn = true
                pausedArgs = prefs().getString(PREF_ARGS, null) ?: ProxySettingsRepository.getSavedArgs(this)
                ProxyBridge.setPausedByVpn(true)
                stopStatsPoller()
                scope.launch {
                    withContext(Dispatchers.IO) {
                        if (NativeProxy.nativeIsRunning()) {
                            NativeProxy.nativeStop()
                        }
                    }
                    ProxyBridge.onLog("[vpn] Активен системный VPN — прокси на паузе")
                    TrafficHistoryManager.recordEvent(this@ProxyService, "net", "Пауза: активен системный VPN")
                    goForeground(getString(R.string.status_paused_vpn))
                }
                return
            } else if (!vpnNow && pausedByVpn) {
                pausedByVpn = false
                ProxyBridge.setPausedByVpn(false)
                val resumeArgs = pausedArgs ?: ProxySettingsRepository.getSavedArgs(this)
                ProxyBridge.onLog("[vpn] Системный VPN отключён — возобновляю прокси")
                TrafficHistoryManager.recordEvent(this@ProxyService, "net", "Возобновлено после отключения VPN")
                scope.launch {
                    delay(400L)
                    startProxy(resumeArgs)
                }
                return
            }
        }

        if (pausedByVpn) return

        // Auto Wi-Fi / Mobile switch for Paid Whitelist / Free VLESS Direct
        val prevChannel = WhitelistManager.currentActiveChannel()
        WhitelistManager.applyToNative(this)
        val nowChannel = WhitelistManager.currentActiveChannel()
        WhitelistManager.notifyChanged()
        if (prevChannel != nowChannel) {
            val wlMsg = when (nowChannel) {
                WhitelistManager.CHANNEL_PAID -> "[network] Мобильная сеть — включён обход белых списков (XHTTP)"
                WhitelistManager.CHANNEL_FREE -> "[network] Переключено на бесплатный VLESS (Direct)"
                else -> "[network] Wi-Fi — обход белых списков на паузе (обычный Cloudflare)"
            }
            ProxyBridge.onLog(wlMsg)
            TrafficHistoryManager.recordEvent(this, "net", wlMsg.removePrefix("[network] "))
            if (proxyStarted && NativeProxy.nativeIsRunning()) {
                reconnectProxy(reason = wlMsg.removePrefix("[network] "))
            }
        }

        val autoSwitch = ProxySettingsRepository.isAutoSwitchPresetEnabled(this)
        val autoReconnect = ProxySettingsRepository.isAutoReconnectEnabled(this)
        if (!autoSwitch && !autoReconnect) return
        if (!proxyStarted || !NativeProxy.nativeIsRunning()) return

        val isWifiNow = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isCellularNow = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true && !isWifiNow
        val transportLabel = describeTransport(caps)

        pendingReconnectJob?.cancel()
        pendingReconnectJob = scope.launch {
            delay(NETWORK_SWITCH_DEBOUNCE_MS)
            if (!proxyStarted || !NativeProxy.nativeIsRunning()) return@launch

            if (autoSwitch && (isWifiNow || isCellularNow)) {
                val targetPreset = if (isWifiNow) ProxyPreset.WIFI else ProxyPreset.MOBILE
                val repo = ProxySettingsRepository(this@ProxyService)
                if (repo.config.value.activePreset != targetPreset) {
                    repo.applyPreset(targetPreset)
                    ProxyBridge.notifyConfigChanged()
                    val newArgs = repo.config.value.buildCliArgs()
                    val presetName = if (isWifiNow) getString(R.string.preset_wifi_title) else getString(R.string.preset_mobile_title)
                    ProxyBridge.onLog("[network] Автосмена профиля ($transportLabel) → $presetName")
                    TrafficHistoryManager.recordEvent(
                        this@ProxyService,
                        "profile",
                        "Автосмена ($transportLabel) → $presetName",
                    )
                    updateNotificationText(getString(R.string.status_reconnecting))
                    // Suppress the stopSelf() observer while performing an in-place preset switch.
                    proxyStarted = false
                    withContext(Dispatchers.IO) {
                        NativeProxy.nativeStop()
                    }
                    delay(150L)
                    startProxy(newArgs)
                    return@launch
                }
            }

            if (autoReconnect) {
                reconnectProxy(
                    reason = getString(R.string.reconnect_network_changed_reason, transportLabel),
                )
            }
        }
    }

    private fun computeTransportSignature(caps: NetworkCapabilities?): Int {
        if (caps == null) return 0
        var bits = 0
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) bits = bits or 1
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) bits = bits or 2
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) bits = bits or 4
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) bits = bits or 8
        return bits
    }

    private fun describeTransport(caps: NetworkCapabilities?): String {
        if (caps == null) return "сеть"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Мобильная сеть"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "сеть"
        }
    }

    private fun goForeground(text: String) {
        lastNotificationText = text
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(text), type)
    }

    private fun updateNotificationText(text: String) {
        if (text == lastNotificationText || !proxyStarted) return
        lastNotificationText = text
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification(text))
        } catch (_: Throwable) {
        }
    }

    private fun isCurrentlyOnWifi(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Throwable) {
            false
        }
    }

    private fun isAnyVpnActive(cm: ConnectivityManager): Boolean {
        return try {
            @Suppress("DEPRECATION")
            cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun stopProxy() {
        proxyStarted = false
        pausedByVpn = false
        pausedArgs = null
        ProxyBridge.setPausedByVpn(false)
        stopStatsPoller()
        unregisterNetworkMonitor()
        TrafficHistoryManager.recordEvent(this, "stop", "Прокси остановлен")
        scope.launch(Dispatchers.IO) {
            try {
                com.f1ndle.tgwsproxy.keepalive.KeepAliveManager.stopKeepAlive(this@ProxyService)
            } catch (e: Throwable) {
                android.util.Log.e("ProxyService", "Failed to stop keep-alive", e)
            }
        }
        stopNative()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openTgIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_SHORTCUT_ACTION, MainActivity.SHORTCUT_OPEN_TG)
        }
        val openTg = PendingIntent.getActivity(
            this,
            3,
            openTgIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reconnect = PendingIntent.getService(
            this,
            2,
            Intent(this, ProxyService::class.java).setAction(ACTION_RECONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, ProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val largeIcon = try {
            BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher)
        } catch (_: Exception) {
            null
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.notification_action_open_tg), openTg)
            .addAction(0, getString(R.string.notification_action_reconnect), reconnect)
            .addAction(0, getString(R.string.stop), stop)

        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        return builder.build()
    }

    private fun prefs() = getSharedPreferences(PREFS, MODE_PRIVATE)

    companion object {
        const val ACTION_START = "com.f1ndle.tgwsproxy.START"
        const val ACTION_STOP = "com.f1ndle.tgwsproxy.STOP"
        const val ACTION_RECONNECT = "com.f1ndle.tgwsproxy.RECONNECT"
        const val ACTION_RESTART = "com.f1ndle.tgwsproxy.RESTART"
        const val EXTRA_ARGS = "args"
        const val DEFAULT_ARGS =
            "--default-domains --cf-balance --pool-size 1 --host 127.0.0.1 --link-ip 127.0.0.1"
        const val PREFS = "tg_ws_proxy"
        const val PREF_ARGS = "args"

        private const val CHANNEL_ID = "proxy"
        private const val NOTIFICATION_ID = 1
        private const val REVIVAL_REQUEST_CODE = 999
        private const val STATS_POLL_INTERVAL_MS = 1_500L
        private const val NETWORK_SWITCH_DEBOUNCE_MS = 800L

        private val stopExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "proxy-stop").apply { isDaemon = true }
        }

        private const val STOP_REPORT_TIMEOUT_MS = 3_000L

        private fun stopNative() {
            stopExecutor.execute {
                if (NativeProxy.nativeIsRunning()) {
                    NativeProxy.nativeStop()
                    awaitStopReport()
                } else {
                    ProxyBridge.setRunning(false)
                }
            }
        }

        private fun awaitStopReport() {
            val timedOut = runBlocking {
                withTimeoutOrNull(STOP_REPORT_TIMEOUT_MS) {
                    ProxyBridge.running.first { !it }
                } == null
            }
            if (timedOut) {
                ProxyBridge.setRunning(false)
            }
        }

        fun start(context: Context, args: String) {
            val intent = Intent(context, ProxyService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ARGS, args)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ProxyService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun reconnect(context: Context) {
            val intent = Intent(context, ProxyService::class.java).setAction(ACTION_RECONNECT)
            context.startService(intent)
        }

        fun restart(context: Context, args: String) {
            val intent = Intent(context, ProxyService::class.java)
                .setAction(ACTION_RESTART)
                .putExtra(EXTRA_ARGS, args)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
