package com.f1ndle.tgwsproxy

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.mutableStateListOf
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProxyViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ProxySettingsRepository(application)
    val config: StateFlow<ProxyConfigData> = repository.config

    val running = ProxyBridge.running
    val pausedByVpn = ProxyBridge.pausedByVpn
    val tgLink = ProxyBridge.tgLink
    val error = ProxyBridge.error
    val stats = ProxyBridge.stats
    val speedHistory = ProxyBridge.speedHistory

    private val _logs = mutableStateListOf<LogLine>()
    val logs: List<LogLine> = _logs

    private var nextLogId = 0L
    private var autoOpenPending = false

    private val _showLogsSheet = MutableStateFlow(false)
    val showLogsSheet: StateFlow<Boolean> = _showLogsSheet.asStateFlow()

    private val _showDomainDialog = MutableStateFlow(false)
    val showDomainDialog: StateFlow<Boolean> = _showDomainDialog.asStateFlow()

    private val _showThemeDialog = MutableStateFlow(false)
    val showThemeDialog: StateFlow<Boolean> = _showThemeDialog.asStateFlow()

    private val _showPortDialog = MutableStateFlow(false)
    val showPortDialog: StateFlow<Boolean> = _showPortDialog.asStateFlow()

    private val _showModeDialog = MutableStateFlow(false)
    val showModeDialog: StateFlow<Boolean> = _showModeDialog.asStateFlow()

    private val _showFaketlsDialog = MutableStateFlow(false)
    val showFaketlsDialog: StateFlow<Boolean> = _showFaketlsDialog.asStateFlow()

    private val _showSecretDialog = MutableStateFlow(false)
    val showSecretDialog: StateFlow<Boolean> = _showSecretDialog.asStateFlow()

    private val _showWorkerDialog = MutableStateFlow(false)
    val showWorkerDialog: StateFlow<Boolean> = _showWorkerDialog.asStateFlow()

    private val _showPoolDialog = MutableStateFlow(false)
    val showPoolDialog: StateFlow<Boolean> = _showPoolDialog.asStateFlow()

    private val _showKeepAliveDialog = MutableStateFlow(false)
    val showKeepAliveDialog: StateFlow<Boolean> = _showKeepAliveDialog.asStateFlow()

    private val _showDiagnosticsDialog = MutableStateFlow(false)
    val showDiagnosticsDialog: StateFlow<Boolean> = _showDiagnosticsDialog.asStateFlow()

    private val _isRunningDiagnostics = MutableStateFlow(false)
    val isRunningDiagnostics: StateFlow<Boolean> = _isRunningDiagnostics.asStateFlow()

    private val _probeResults = MutableStateFlow<List<ProbeResult>>(emptyList())
    val probeResults: StateFlow<List<ProbeResult>> = _probeResults.asStateFlow()

    private val _showLanQrDialog = MutableStateFlow(false)
    val showLanQrDialog: StateFlow<Boolean> = _showLanQrDialog.asStateFlow()

    private val _lanIp = MutableStateFlow<String?>(null)
    val lanIp: StateFlow<String?> = _lanIp.asStateFlow()

    private val _showFrontingDialog = MutableStateFlow(false)
    val showFrontingDialog: StateFlow<Boolean> = _showFrontingDialog.asStateFlow()

    private val _showUpstreamMtprotoDialog = MutableStateFlow(false)
    val showUpstreamMtprotoDialog: StateFlow<Boolean> = _showUpstreamMtprotoDialog.asStateFlow()

    private val _showOutboundProxyDialog = MutableStateFlow(false)
    val showOutboundProxyDialog: StateFlow<Boolean> = _showOutboundProxyDialog.asStateFlow()

    private val _showDohDialog = MutableStateFlow(false)
    val showDohDialog: StateFlow<Boolean> = _showDohDialog.asStateFlow()

    private val _showCfIpDialog = MutableStateFlow(false)
    val showCfIpDialog: StateFlow<Boolean> = _showCfIpDialog.asStateFlow()

    private val _showConfigShareDialog = MutableStateFlow(false)
    val showConfigShareDialog: StateFlow<Boolean> = _showConfigShareDialog.asStateFlow()

    private val _pendingImportConfig = MutableStateFlow<ImportedConfig?>(null)
    val pendingImportConfig: StateFlow<ImportedConfig?> = _pendingImportConfig.asStateFlow()

    private val _showResetDefaultsDialog = MutableStateFlow(false)
    val showResetDefaultsDialog: StateFlow<Boolean> = _showResetDefaultsDialog.asStateFlow()

    private val _showBatteryGuideDialog = MutableStateFlow(false)
    val showBatteryGuideDialog: StateFlow<Boolean> = _showBatteryGuideDialog.asStateFlow()

    private val _isBatteryUnrestricted = MutableStateFlow(true)
    val isBatteryUnrestricted: StateFlow<Boolean> = _isBatteryUnrestricted.asStateFlow()

    private val _telegramClientPickerLink = MutableStateFlow<String?>(null)
    val telegramClientPickerLink: StateFlow<String?> = _telegramClientPickerLink.asStateFlow()

    private val _installedTelegramClients = MutableStateFlow<List<TelegramClientApp>>(emptyList())
    val installedTelegramClients: StateFlow<List<TelegramClientApp>> = _installedTelegramClients.asStateFlow()

    private val _keepAliveStatus = MutableStateFlow(com.f1ndle.tgwsproxy.keepalive.KeepAliveStatus())
    val keepAliveStatus: StateFlow<com.f1ndle.tgwsproxy.keepalive.KeepAliveStatus> = _keepAliveStatus.asStateFlow()

    private val _isApplyingKeepAlive = MutableStateFlow(false)
    val isApplyingKeepAlive: StateFlow<Boolean> = _isApplyingKeepAlive.asStateFlow()

    private val quotesManager = com.f1ndle.tgwsproxy.quotes.QuotesManager(application)
    private val newsManager = com.f1ndle.tgwsproxy.news.NewsManager(application)
    private val noticeManager = NoticeManager(application)

    val showWelcomeBanner: StateFlow<Boolean> = repository.showWelcomeBanner
    val newsPosts = newsManager.posts
    val latestNewsPost = newsManager.latestPost
    val serverNotice = noticeManager.notice
    val remoteCfIps = noticeManager.remoteCfIps
    val dailyTraffic = TrafficHistoryManager.daily
    val eventLog = TrafficHistoryManager.events

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _savedProfiles = MutableStateFlow<List<SavedProfile>>(emptyList())
    val savedProfiles: StateFlow<List<SavedProfile>> = _savedProfiles.asStateFlow()

    private val _showProfilesDialog = MutableStateFlow(false)
    val showProfilesDialog: StateFlow<Boolean> = _showProfilesDialog.asStateFlow()

    private val _showHistoryDialog = MutableStateFlow(false)
    val showHistoryDialog: StateFlow<Boolean> = _showHistoryDialog.asStateFlow()

    private val _showAutomationDialog = MutableStateFlow(false)
    val showAutomationDialog: StateFlow<Boolean> = _showAutomationDialog.asStateFlow()

    private val _showUpdateChannelDialog = MutableStateFlow(false)
    val showUpdateChannelDialog: StateFlow<Boolean> = _showUpdateChannelDialog.asStateFlow()

    private val _showCfScannerDialog = MutableStateFlow(false)
    val showCfScannerDialog: StateFlow<Boolean> = _showCfScannerDialog.asStateFlow()

    private val _isScanningCfIps = MutableStateFlow(false)
    val isScanningCfIps: StateFlow<Boolean> = _isScanningCfIps.asStateFlow()

    private val _cfScanResults = MutableStateFlow<List<CfIpScanResult>>(emptyList())
    val cfScanResults: StateFlow<List<CfIpScanResult>> = _cfScanResults.asStateFlow()

    private val _isRunningSpeedTest = MutableStateFlow(false)
    val isRunningSpeedTest: StateFlow<Boolean> = _isRunningSpeedTest.asStateFlow()

    private val _speedTestReport = MutableStateFlow<SpeedTestReport?>(null)
    val speedTestReport: StateFlow<SpeedTestReport?> = _speedTestReport.asStateFlow()

    private val _showAccentDialog = MutableStateFlow(false)
    val showAccentDialog: StateFlow<Boolean> = _showAccentDialog.asStateFlow()

    private val _showCoreTuningDialog = MutableStateFlow(false)
    val showCoreTuningDialog: StateFlow<Boolean> = _showCoreTuningDialog.asStateFlow()

    private val _showSniCheckDialog = MutableStateFlow(false)
    val showSniCheckDialog: StateFlow<Boolean> = _showSniCheckDialog.asStateFlow()

    private val _sniTargetField = MutableStateFlow("faketls")
    val sniTargetField: StateFlow<String> = _sniTargetField.asStateFlow()

    private val _isProbingSnis = MutableStateFlow(false)
    val isProbingSnis: StateFlow<Boolean> = _isProbingSnis.asStateFlow()

    private val _sniProbeResults = MutableStateFlow<List<SniProbeResult>>(emptyList())
    val sniProbeResults: StateFlow<List<SniProbeResult>> = _sniProbeResults.asStateFlow()

    private val _showAutoTuneDialog = MutableStateFlow(false)
    val showAutoTuneDialog: StateFlow<Boolean> = _showAutoTuneDialog.asStateFlow()

    private val _isRunningAutoTune = MutableStateFlow(false)
    val isRunningAutoTune: StateFlow<Boolean> = _isRunningAutoTune.asStateFlow()

    private val _autoTuneReport = MutableStateFlow<AutoTuneReport?>(null)
    val autoTuneReport: StateFlow<AutoTuneReport?> = _autoTuneReport.asStateFlow()

    private val _isProbingRtt = MutableStateFlow(false)
    val isProbingRtt: StateFlow<Boolean> = _isProbingRtt.asStateFlow()

    private val _showAllNewsDialog = MutableStateFlow(false)
    val showAllNewsDialog: StateFlow<Boolean> = _showAllNewsDialog.asStateFlow()

    private val _floatingQuote = MutableStateFlow<String?>(null)
    val floatingQuote: StateFlow<String?> = _floatingQuote.asStateFlow()

    private val _showPortConflictDialog = MutableStateFlow(false)
    val showPortConflictDialog: StateFlow<Boolean> = _showPortConflictDialog.asStateFlow()

    private val _whitelistState = MutableStateFlow(WhitelistUiState())
    val whitelistState: StateFlow<WhitelistUiState> = _whitelistState.asStateFlow()

    private val _showWhitelistCodeDialog = MutableStateFlow(false)
    val showWhitelistCodeDialog: StateFlow<Boolean> = _showWhitelistCodeDialog.asStateFlow()

    private var lastWhitelistRefreshMs: Long = 0L

    private val _conflictingPort = MutableStateFlow(1443)
    val conflictingPort: StateFlow<Int> = _conflictingPort.asStateFlow()

    private val _suggestedPort = MutableStateFlow(1444)
    val suggestedPort: StateFlow<Int> = _suggestedPort.asStateFlow()

    init {
        ProxyBridge.syncFromNative()
        refreshLanIp()
        refreshBatteryStatus()
        refreshHistory()
        _savedProfiles.value = ProfilesManager.loadProfiles(application)
        com.f1ndle.tgwsproxy.keepalive.ShizukuHelper.init {
            refreshKeepAliveStatus()
        }
        refreshKeepAliveStatus()
        viewModelScope.launch {
            ProxyBridge.configVersion.collect { version ->
                if (version > 0L) {
                    repository.reload()
                }
            }
        }
        viewModelScope.launch {
            quotesManager.syncQuotes()
        }
        viewModelScope.launch {
            newsManager.syncNews()
        }
        viewModelScope.launch {
            noticeManager.syncNotice()
        }
        viewModelScope.launch {
            noticeManager.syncRemoteCfIps()
        }
        _whitelistState.value = WhitelistManager.readUiState(application)
        WhitelistManager.applyToNative(application)
        refreshWhitelistStatus(silent = true)
        viewModelScope.launch {
            WhitelistManager.stateVersion.collect {
                val cur = _whitelistState.value
                val fresh = WhitelistManager.readUiState(application)
                _whitelistState.value = fresh.copy(
                    isBusy = cur.isBusy,
                    statusMessage = cur.statusMessage,
                    errorMessage = cur.errorMessage,
                )
            }
        }
        viewModelScope.launch {
            TgDirectVpnService.running.collect { vpnOn ->
                val cur = _whitelistState.value
                if (cur.directVpnRunning != vpnOn) {
                    _whitelistState.value = WhitelistManager.readUiState(application).copy(
                        directVpnRunning = vpnOn,
                    )
                }
            }
        }
        viewModelScope.launch {
            ProxyBridge.logs.collect { line ->
                _logs.add(LogLine(nextLogId++, line))
                if (_logs.size > MAX_LOG_LINES) {
                    _logs.removeAt(0)
                }
            }
        }
        viewModelScope.launch {
            ProxyBridge.tgLink.collect { link ->
                if (link != null && autoOpenPending) {
                    autoOpenPending = false
                    openLink()
                }
            }
        }
        viewModelScope.launch {
            ProxyBridge.error.collect { err ->
                if (err != null && (err.contains("already in use", ignoreCase = true) || err.contains("os error 98", ignoreCase = true) || err.contains("Address already in use", ignoreCase = true))) {
                    val port = config.value.port
                    _conflictingPort.value = port
                    _suggestedPort.value = findNextAvailablePort(port + 1)
                    _showPortConflictDialog.value = true
                }
            }
        }
    }

    fun toggleRunning() {
        onUserAction()
        if (running.value) {
            stop()
        } else {
            start()
        }
    }

    fun onUserAction() {
        val quote = quotesManager.tryTriggerQuote()
        if (quote != null) {
            _floatingQuote.value = quote
        }
    }

    fun dismissFloatingQuote() {
        _floatingQuote.value = null
    }

    fun start() {
        ProxyBridge.clearError()
        autoOpenPending = config.value.autoOpenTelegram
        val args = config.value.buildCliArgs()
        ProxyService.start(getApplication(), args)
    }

    fun stop() {
        ProxyService.stop(getApplication())
    }

    fun reconnect() {
        onUserAction()
        if (running.value) {
            ProxyService.reconnect(getApplication())
        }
    }

    fun resetTrafficCounters() {
        try {
            NativeProxy.nativeResetStats()
        } catch (_: Throwable) {
        }
        ProxyBridge.resetCounters()
        ProxyWidgetProvider.requestUpdate(getApplication())
    }

    private fun restartIfRunning() {
        if (!running.value) return
        viewModelScope.launch {
            stop()
            delay(250L)
            start()
        }
    }

    fun applyPreset(preset: ProxyPreset) {
        onUserAction()
        repository.applyPreset(preset)
        val app = getApplication<Application>()
        if (running.value) {
            restartIfRunning()
            ProxyBridge.reportMessage(app.getString(R.string.preset_applied_restarting))
        } else {
            ProxyBridge.reportMessage(app.getString(R.string.preset_applied))
        }
    }

    fun openLink() {
        onUserAction()
        launchTelegramLink(config.value.expectedTgLink)
    }

    fun openSocks5Link() {
        onUserAction()
        launchTelegramLink(config.value.expectedSocks5Link)
    }

    private fun launchTelegramLink(link: String) {
        val app = getApplication<Application>()
        val clients = TelegramClientHelper.findInstalledClients(app)
        if (clients.size > 1) {
            _installedTelegramClients.value = clients
            _telegramClientPickerLink.value = link
            return
        }
        val pkg = clients.firstOrNull()?.packageName
        if (!TelegramClientHelper.openLink(app, link, pkg)) {
            ProxyBridge.reportMessage(app.getString(R.string.telegram_missing))
        }
    }

    fun openLinkInClient(packageName: String) {
        val link = _telegramClientPickerLink.value ?: return
        _telegramClientPickerLink.value = null
        val app = getApplication<Application>()
        if (!TelegramClientHelper.openLink(app, link, packageName)) {
            ProxyBridge.reportMessage(app.getString(R.string.telegram_missing))
        }
    }

    fun copyPickerLink() {
        val link = _telegramClientPickerLink.value ?: return
        _telegramClientPickerLink.value = null
        val app = getApplication<Application>()
        copyToClipboard("Telegram Proxy", link, app.getString(R.string.lan_qr_link_copied))
    }

    fun dismissTelegramClientPicker() {
        _telegramClientPickerLink.value = null
    }

    fun updateAutostart(enabled: Boolean) = repository.updateAutostart(enabled)
    fun updateConnectionMode(mode: String) {
        repository.updateConnectionMode(mode)
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateCfPriority(enabled: Boolean) = repository.updateCfPriority(enabled)
    fun updateCfBalance(enabled: Boolean) = repository.updateCfBalance(enabled)
    fun updateTcpFallback(enabled: Boolean) {
        repository.updateTcpFallback(enabled)
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateDefaultDomains(enabled: Boolean) = repository.updateDefaultDomains(enabled)
    fun updateCustomDomain(domain: String) = repository.updateCustomDomain(domain)
    fun updateWorkerDomain(domain: String) = repository.updateWorkerDomain(domain)
    fun updateFaketlsDomain(domain: String) = repository.updateFaketlsDomain(domain)
    fun updatePoolSize(size: Int) = repository.updatePoolSize(size)
    fun updateSecret(secret: String) = repository.updateSecret(secret)
    fun regenerateSecret(): String = repository.regenerateSecret()
    fun updateAutoReconnect(enabled: Boolean) = repository.updateAutoReconnect(enabled)

    fun updateLanSharing(enabled: Boolean) {
        repository.updateLanSharing(enabled)
        refreshLanIp()
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateFrontingDomain(domain: String) {
        repository.updateFrontingDomain(domain)
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateUpstreamMtproto(raw: String) {
        val cleaned = raw.trim()
        val normalized = if (cleaned.isEmpty()) "" else NetworkUtils.normalizeMtprotoProxyList(cleaned).ifBlank { cleaned }
        repository.updateUpstreamMtproto(normalized)
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateOutboundProxy(url: String) {
        repository.updateOutboundProxy(url.trim())
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateCfIp(ip: String) {
        repository.updateCfIp(ip.trim())
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateDohMode(mode: String) {
        repository.updateDohMode(mode.trim())
        if (running.value) {
            restartIfRunning()
        }
    }

    fun updateAutoSwitchPreset(enabled: Boolean) = repository.updateAutoSwitchPreset(enabled)
    fun updateAutoOpenTelegram(enabled: Boolean) = repository.updateAutoOpenTelegram(enabled)

    fun refreshBatteryStatus() {
        _isBatteryUnrestricted.value = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(getApplication())
    }

    fun requestBatteryUnrestricted() {
        BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(getApplication())
    }

    fun openAppBatteryDetails() {
        BatteryOptimizationHelper.openAppDetailsSettings(getApplication())
    }

    fun handleDeepLink(rawUri: String) {
        if (rawUri.startsWith("tgws://sub", ignoreCase = true)) {
            val code = runCatching { rawUri.toUri().getQueryParameter("code") }.getOrNull()
            if (!code.isNullOrBlank()) {
                activateWhitelistCode(code)
            }
            return
        }
        val parsed = ConfigShareHelper.parseImport(rawUri) ?: return
        _pendingImportConfig.value = parsed
    }

    fun setShowWhitelistCodeDialog(show: Boolean) {
        if (show) {
            _whitelistState.value = _whitelistState.value.copy(errorMessage = null, statusMessage = null)
        }
        _showWhitelistCodeDialog.value = show
    }

    fun openWhitelistBot() {
        openLinkUrl(WhitelistManager.SALES_BOT_URL)
    }

    fun openAquaVpnBot() {
        openLinkUrl(WhitelistManager.AQUAVPN_BOT_URL)
    }

    fun activateWhitelistCode(code: String) {
        if (_whitelistState.value.isBusy) return
        val app = getApplication<Application>()
        _whitelistState.value = _whitelistState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
        viewModelScope.launch {
            val updated = WhitelistManager.activateCode(app, code)
            _whitelistState.value = updated
            if (updated.errorMessage == null && updated.hasSubscription) {
                _showWhitelistCodeDialog.value = false
                lastWhitelistRefreshMs = System.currentTimeMillis()
                if (TgDirectVpnService.isRunning) {
                    TgDirectVpnService.refresh(app)
                }
                if (running.value) {
                    restartIfRunning()
                }
            }
        }
    }

    fun setWhitelistEnabled(enabled: Boolean) {
        val app = getApplication<Application>()
        val updated = WhitelistManager.setEnabled(app, enabled)
        val msg = when {
            !updated.enabled && updated.freeVlessActiveNow ->
                "Белые списки выключены · работает бесплатный VLESS"
            !updated.enabled -> "Обход белых списков выключен"
            updated.tunnelActiveNow -> "Обход белых списков активен (мобильная сеть)"
            else -> "Обход включён: активируется на мобильной сети (на Wi-Fi пауза)"
        }
        _whitelistState.value = updated.copy(statusMessage = msg, errorMessage = null)
        if (TgDirectVpnService.isRunning) {
            TgDirectVpnService.refresh(app)
        }
        if (running.value) {
            restartIfRunning()
        }
    }

    fun setFreeVlessEnabled(enabled: Boolean) {
        if (_whitelistState.value.isBusy) return
        val app = getApplication<Application>()
        _whitelistState.value = _whitelistState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
        viewModelScope.launch {
            val updated = WhitelistManager.setFreeVlessEnabled(app, enabled)
            val msg = if (updated.errorMessage != null) {
                null
            } else if (!updated.freeVlessEnabled) {
                "Бесплатный VLESS выключен"
            } else if (updated.tunnelActiveNow) {
                "Бесплатный VLESS включён (сейчас приоритет у обхода белых списков)"
            } else {
                "Бесплатный VLESS активен (Wi-Fi и мобильная сеть)"
            }
            _whitelistState.value = updated.copy(
                isBusy = false,
                statusMessage = msg,
            )
            if (TgDirectVpnService.isRunning) {
                TgDirectVpnService.refresh(app)
            }
            if (running.value) {
                restartIfRunning()
            }
        }
    }

    fun startDirectTgVpn() {
        if (_whitelistState.value.isBusy) return
        val app = getApplication<Application>()
        val st = WhitelistManager.readUiState(app)
        viewModelScope.launch {
            _whitelistState.value = _whitelistState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            // If user has an active paid subscription and is on mobile, ensure paid bypass is on;
            // otherwise automatically enable Free Direct VLESS so Direct TG works for everyone on Wi-Fi & Mobile!
            if (st.hasSubscription && !st.isExpired && st.onMobileNetwork) {
                if (!st.enabled) {
                    WhitelistManager.setEnabled(app, true)
                }
            } else if (!st.freeVlessEnabled) {
                val res = WhitelistManager.setFreeVlessEnabled(app, true)
                if (res.errorMessage != null) {
                    _whitelistState.value = res.copy(isBusy = false, directVpnRunning = false)
                    return@launch
                }
            } else {
                val (ok, err) = WhitelistManager.ensureFreeTransport(app, force = false)
                if (!ok) {
                    _whitelistState.value = WhitelistManager.readUiState(app).copy(
                        isBusy = false,
                        directVpnRunning = false,
                        errorMessage = err ?: "Нет связи с сервером для прямого обхода",
                    )
                    return@launch
                }
                WhitelistManager.applyToNative(app)
            }
            TgDirectVpnService.start(app, config.value.port)
            val fresh = WhitelistManager.readUiState(app)
            val msg = when {
                fresh.tunnelActiveNow -> "Прямой обход Telegram включён (белые списки · моб. сеть)"
                fresh.freeVlessActiveNow -> "Прямой обход Telegram включён (бесплатный VLESS)"
                else -> "Прямой обход Telegram включён"
            }
            _whitelistState.value = fresh.copy(
                isBusy = false,
                directVpnRunning = true,
                statusMessage = msg,
                errorMessage = null,
            )
        }
    }

    fun stopDirectTgVpn() {
        val app = getApplication<Application>()
        TgDirectVpnService.stop(app)
        _whitelistState.value = WhitelistManager.readUiState(app).copy(
            directVpnRunning = false,
            statusMessage = "Прямой обход Telegram остановлен",
            errorMessage = null,
        )
    }

    fun reportDirectVpnPermissionDenied() {
        _whitelistState.value = _whitelistState.value.copy(
            directVpnRunning = false,
            errorMessage = "Нужно разрешить VPN-подключение для прямого обхода Telegram",
        )
    }

    fun refreshWhitelistStatus(silent: Boolean = false) {
        val app = getApplication<Application>()
        // Always re-evaluate Wi-Fi vs Mobile state immediately on foreground/resume
        // so the UI badge and native XHTTP slot stay accurate even between server polls.
        WhitelistManager.applyToNative(app)
        val cur = _whitelistState.value
        val freshLocal = WhitelistManager.readUiState(app)
        _whitelistState.value = freshLocal.copy(
            isBusy = cur.isBusy,
            statusMessage = cur.statusMessage,
            errorMessage = cur.errorMessage,
        )
        val now = System.currentTimeMillis()
        if (silent && now - lastWhitelistRefreshMs < 5 * 60_000L) return
        if (_whitelistState.value.isBusy) return
        if (!silent) {
            _whitelistState.value = _whitelistState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
        }
        viewModelScope.launch {
            val wasActive = _whitelistState.value.anyVlessActiveNow
            val updated = WhitelistManager.refreshStatus(app, silent = silent)
            lastWhitelistRefreshMs = System.currentTimeMillis()
            _whitelistState.value = updated
            if (wasActive != updated.anyVlessActiveNow) {
                if (TgDirectVpnService.isRunning) {
                    TgDirectVpnService.refresh(app)
                }
                if (running.value) {
                    restartIfRunning()
                }
            }
        }
    }

    fun tryImportManualConfig(raw: String): Boolean {
        val parsed = ConfigShareHelper.parseImport(raw)
        return if (parsed != null) {
            _showConfigShareDialog.value = false
            _pendingImportConfig.value = parsed
            true
        } else {
            false
        }
    }

    fun confirmImportConfig() {
        val pending = _pendingImportConfig.value ?: return
        _pendingImportConfig.value = null
        repository.importConfig(pending)
        val app = getApplication<Application>()
        if (running.value) {
            restartIfRunning()
            ProxyBridge.reportMessage(app.getString(R.string.config_imported_restarting))
        } else {
            ProxyBridge.reportMessage(app.getString(R.string.config_imported))
        }
    }

    fun dismissPendingImport() {
        _pendingImportConfig.value = null
    }

    fun copyConfigShareLink() {
        val app = getApplication<Application>()
        val uri = ConfigShareHelper.exportToUri(config.value)
        copyToClipboard("TG WS Config", uri, app.getString(R.string.config_link_copied))
    }

    fun copyConfigJson() {
        val app = getApplication<Application>()
        val json = ConfigShareHelper.exportToJson(config.value)
        copyToClipboard("TG WS Config JSON", json, app.getString(R.string.config_json_copied))
    }

    fun shareConfigLink() {
        val app = getApplication<Application>()
        val uri = ConfigShareHelper.exportToUri(config.value)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, uri)
        }
        val chooser = Intent.createChooser(sendIntent, app.getString(R.string.config_share_chooser)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            app.startActivity(chooser)
        } catch (_: Throwable) {
            copyConfigShareLink()
        }
    }

    fun confirmResetDefaults() {
        _showResetDefaultsDialog.value = false
        repository.resetToDefaults()
        val app = getApplication<Application>()
        if (running.value) {
            restartIfRunning()
            ProxyBridge.reportMessage(app.getString(R.string.reset_defaults_done_restarting))
        } else {
            ProxyBridge.reportMessage(app.getString(R.string.reset_defaults_done))
        }
    }

    fun autoSelectFastestDomain() {
        val fastest = _probeResults.value.firstOrNull { it.ok && it.kind == "cf" }
        if (fastest != null) {
            selectDomainFromDiagnostics(fastest.target)
        }
    }

    fun refreshLanIp() {
        viewModelScope.launch {
            _lanIp.value = withContext(Dispatchers.IO) {
                NetworkUtils.detectLocalIpv4()
            }
        }
    }

    fun openLanQrDialog() {
        refreshLanIp()
        _showLanQrDialog.value = true
    }

    fun setShowLanQrDialog(show: Boolean) {
        _showLanQrDialog.value = show
    }

    fun openDiagnosticsAndRun() {
        _showDiagnosticsDialog.value = true
        if (!_isRunningDiagnostics.value) {
            runDiagnostics()
        }
    }

    fun setShowDiagnosticsDialog(show: Boolean) {
        _showDiagnosticsDialog.value = show
    }

    fun runDiagnostics() {
        if (_isRunningDiagnostics.value) return
        viewModelScope.launch {
            _isRunningDiagnostics.value = true
            _probeResults.value = emptyList()
            val args = config.value.buildCliArgs()
            val results = withContext(Dispatchers.IO) {
                try {
                    val raw = NativeProxy.nativeRunCheck(args).orEmpty()
                    DiagnosticsParser.parseTsv(raw)
                } catch (e: Throwable) {
                    listOf(
                        ProbeResult(
                            kind = "error",
                            target = "diagnostics",
                            ok = false,
                            latencyMs = null,
                            detail = e.message ?: "Ошибка диагностики",
                        ),
                    )
                }
            }
            _probeResults.value = results
            _isRunningDiagnostics.value = false
        }
    }

    fun selectDomainFromDiagnostics(domain: String) {
        repository.updateCustomDomain(domain)
        _showDiagnosticsDialog.value = false
        val app = getApplication<Application>()
        if (running.value) {
            restartIfRunning()
            ProxyBridge.reportMessage(app.getString(R.string.diagnostics_domain_selected_restarting, domain))
        } else {
            ProxyBridge.reportMessage(app.getString(R.string.diagnostics_domain_selected, domain))
        }
    }

    fun copyToClipboard(label: String, text: String, message: String? = null) {
        val app = getApplication<Application>()
        val clipboard = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText(label, text)
        clipboard?.setPrimaryClip(clip)
        ProxyBridge.reportMessage(message ?: app.getString(R.string.secret_copied_hint))
    }

    fun copySanitizedLogs(appVersion: String) {
        val app = getApplication<Application>()
        val report = NetworkUtils.sanitizeLogsForExport(_logs.toList(), config.value, appVersion)
        copyToClipboard("TG WS Proxy Logs", report, app.getString(R.string.logs_copied_hint))
    }

    fun shareSanitizedLogs(appVersion: String) {
        val app = getApplication<Application>()
        val report = NetworkUtils.sanitizeLogsForExport(_logs.toList(), config.value, appVersion)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "TG WS Proxy $appVersion Logs")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        val chooser = Intent.createChooser(sendIntent, app.getString(R.string.logs_share_chooser)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            app.startActivity(chooser)
        } catch (_: Throwable) {
            copySanitizedLogs(appVersion)
        }
    }

    fun updatePort(port: Int) {
        repository.updatePort(port)
        if (running.value) {
            ProxyBridge.reportMessage(getApplication<Application>().getString(R.string.port_changed_restart_hint))
        }
    }

    fun dismissPortConflictDialog() {
        _showPortConflictDialog.value = false
    }

    fun applyPortConflictResolution(newPort: Int) {
        _showPortConflictDialog.value = false
        updatePort(newPort)
        start()
    }

    fun updateCfNoTls(noTls: Boolean) = repository.updateCfNoTls(noTls)

    fun updateQuiet(quiet: Boolean) {
        repository.updateQuiet(quiet)
        try {
            NativeProxy.nativeSetLogQuiet(quiet)
        } catch (_: Throwable) {
        }
    }

    fun updateThemeMode(mode: String) = repository.updateThemeMode(mode)

    fun updateKeepAliveEnabled(enabled: Boolean) {
        repository.updateKeepAliveEnabled(enabled)
        if (enabled) {
            refreshKeepAliveStatus()
        } else {
            viewModelScope.launch {
                com.f1ndle.tgwsproxy.keepalive.KeepAliveManager.stopKeepAlive(getApplication())
            }
        }
    }

    fun updateKeepAliveMode(mode: String) {
        repository.updateKeepAliveMode(mode)
    }

    fun updateKeepAliveProtectTelegram(enabled: Boolean) {
        repository.updateKeepAliveProtectTelegram(enabled)
    }

    fun updateKeepAliveDisablePhantom(enabled: Boolean) {
        repository.updateKeepAliveDisablePhantom(enabled)
    }

    fun updateKeepAliveOomLock(enabled: Boolean) {
        repository.updateKeepAliveOomLock(enabled)
    }

    fun setShowKeepAliveDialog(show: Boolean) {
        _showKeepAliveDialog.value = show
        if (show) {
            refreshKeepAliveStatus()
        }
    }

    fun refreshKeepAliveStatus() {
        viewModelScope.launch {
            _keepAliveStatus.value = com.f1ndle.tgwsproxy.keepalive.KeepAliveManager.checkStatus(getApplication())
        }
    }

    fun requestShizukuPermission() {
        val sent = com.f1ndle.tgwsproxy.keepalive.ShizukuHelper.requestPermission()
        if (!sent) {
            refreshKeepAliveStatus()
        }
    }

    fun openShizukuApp() {
        com.f1ndle.tgwsproxy.keepalive.ShizukuHelper.openShizukuApp(getApplication())
    }

    fun applyKeepAliveNow() {
        viewModelScope.launch {
            _isApplyingKeepAlive.value = true
            val app = getApplication<Application>()
            try {
                val result = com.f1ndle.tgwsproxy.keepalive.KeepAliveManager.applyKeepAlive(app, config.value)
                when (result) {
                    is com.f1ndle.tgwsproxy.keepalive.KeepAliveExecutionResult.Success -> {
                        ProxyBridge.reportMessage(app.getString(R.string.keepalive_applied_success))
                    }
                    is com.f1ndle.tgwsproxy.keepalive.KeepAliveExecutionResult.Partial -> {
                        ProxyBridge.reportMessage(app.getString(R.string.keepalive_applied_partial, result.warning))
                    }
                    is com.f1ndle.tgwsproxy.keepalive.KeepAliveExecutionResult.Error -> {
                        ProxyBridge.reportMessage(result.reason)
                    }
                    com.f1ndle.tgwsproxy.keepalive.KeepAliveExecutionResult.Disabled -> {
                        ProxyBridge.reportMessage(app.getString(R.string.setting_keepalive_desc))
                    }
                }
            } catch (e: Throwable) {
                ProxyBridge.reportMessage(e.message ?: app.getString(R.string.keepalive_applied_error))
            } finally {
                _isApplyingKeepAlive.value = false
                refreshKeepAliveStatus()
            }
        }
    }

    fun setShowLogsSheet(show: Boolean) {
        _showLogsSheet.value = show
    }

    fun setShowDomainDialog(show: Boolean) {
        _showDomainDialog.value = show
    }

    fun setShowModeDialog(show: Boolean) {
        _showModeDialog.value = show
    }

    fun setShowFaketlsDialog(show: Boolean) {
        _showFaketlsDialog.value = show
    }

    fun setShowSecretDialog(show: Boolean) {
        _showSecretDialog.value = show
    }

    fun setShowWorkerDialog(show: Boolean) {
        _showWorkerDialog.value = show
    }

    fun setShowPoolDialog(show: Boolean) {
        _showPoolDialog.value = show
    }

    fun setShowThemeDialog(show: Boolean) {
        _showThemeDialog.value = show
    }

    fun setShowPortDialog(show: Boolean) {
        _showPortDialog.value = show
    }

    fun setShowFrontingDialog(show: Boolean) {
        _showFrontingDialog.value = show
    }

    fun setShowUpstreamMtprotoDialog(show: Boolean) {
        _showUpstreamMtprotoDialog.value = show
    }

    fun setShowOutboundProxyDialog(show: Boolean) {
        _showOutboundProxyDialog.value = show
    }

    fun setShowDohDialog(show: Boolean) {
        _showDohDialog.value = show
    }

    fun setShowCfIpDialog(show: Boolean) {
        _showCfIpDialog.value = show
    }

    fun setShowConfigShareDialog(show: Boolean) {
        _showConfigShareDialog.value = show
    }

    fun setShowResetDefaultsDialog(show: Boolean) {
        _showResetDefaultsDialog.value = show
    }

    fun setShowBatteryGuideDialog(show: Boolean) {
        if (show) {
            refreshBatteryStatus()
        }
        _showBatteryGuideDialog.value = show
    }

    fun selectTab(index: Int) {
        _selectedTab.value = index.coerceIn(0, 1)
    }

    fun dismissServerNotice() {
        noticeManager.dismissCurrent()
    }

    fun refreshHistory() {
        TrafficHistoryManager.load(getApplication())
    }

    fun clearHistory() {
        TrafficHistoryManager.clearAll(getApplication())
        ProxyBridge.reportMessage(getApplication<Application>().getString(R.string.history_cleared))
    }

    fun setShowProfilesDialog(show: Boolean) {
        if (show) {
            _savedProfiles.value = ProfilesManager.loadProfiles(getApplication())
        }
        _showProfilesDialog.value = show
    }

    fun saveCurrentProfile(name: String) {
        val app = getApplication<Application>()
        _savedProfiles.value = ProfilesManager.saveCurrentAsProfile(app, name, config.value)
        ProxyBridge.reportMessage(app.getString(R.string.profile_saved, name.trim()))
    }

    fun applySavedProfile(profile: SavedProfile) {
        val app = getApplication<Application>()
        repository.applyProfile(profile)
        TrafficHistoryManager.recordEvent(app, "profile", "Профиль → ${profile.name}")
        _showProfilesDialog.value = false
        if (running.value) {
            restartIfRunning()
            ProxyBridge.reportMessage(app.getString(R.string.profile_applied_restarting, profile.name))
        } else {
            ProxyBridge.reportMessage(app.getString(R.string.profile_applied, profile.name))
        }
    }

    fun deleteSavedProfile(id: String) {
        _savedProfiles.value = ProfilesManager.deleteProfile(getApplication(), id)
    }

    fun setShowHistoryDialog(show: Boolean) {
        if (show) refreshHistory()
        _showHistoryDialog.value = show
    }

    fun setShowAutomationDialog(show: Boolean) {
        _showAutomationDialog.value = show
    }

    fun setShowUpdateChannelDialog(show: Boolean) {
        _showUpdateChannelDialog.value = show
    }

    fun setShowCfScannerDialog(show: Boolean) {
        _showCfScannerDialog.value = show
    }

    fun openCfScannerAndRun() {
        _showCfScannerDialog.value = true
        if (!_isScanningCfIps.value) {
            runCfIpScan()
        }
    }

    fun runCfIpScan() {
        if (_isScanningCfIps.value) return
        viewModelScope.launch {
            _isScanningCfIps.value = true
            _cfScanResults.value = emptyList()
            val args = config.value.buildCliArgs()
            val results = withContext(Dispatchers.IO) {
                try {
                    val raw = NativeProxy.nativeScanCfIps(args).orEmpty()
                    DiagnosticsParser.parseCfScanTsv(raw)
                } catch (e: Throwable) {
                    listOf(
                        CfIpScanResult(
                            ip = "error",
                            ok = false,
                            latencyMs = null,
                            detail = e.message ?: "Ошибка сканирования",
                        ),
                    )
                }
            }
            _cfScanResults.value = results
            _isScanningCfIps.value = false
        }
    }

    fun selectScannedCfIp(ip: String) {
        _showCfScannerDialog.value = false
        updateCfIp(ip)
        val app = getApplication<Application>()
        ProxyBridge.reportMessage(app.getString(R.string.cf_scanner_ip_applied, ip))
    }

    fun runSpeedTest() {
        if (_isRunningSpeedTest.value) return
        viewModelScope.launch {
            _isRunningSpeedTest.value = true
            _speedTestReport.value = null
            val args = config.value.buildCliArgs()
            val report = withContext(Dispatchers.IO) {
                try {
                    val raw = NativeProxy.nativeRunSpeedTest(args).orEmpty()
                    DiagnosticsParser.parseSpeedTestTsv(raw)
                } catch (e: Throwable) {
                    SpeedTestReport(
                        ok = false,
                        rttMs = 0L,
                        speedKbps = 0L,
                        bytesDownloaded = 0L,
                        throttled = false,
                        detail = e.message ?: "Ошибка теста скорости",
                    )
                }
            }
            _speedTestReport.value = report
            _isRunningSpeedTest.value = false
        }
    }

    fun updateWatchdogEnabled(enabled: Boolean) {
        repository.updateWatchdogEnabled(enabled)
        if (running.value) restartIfRunning()
    }

    fun updatePreconnectEnabled(enabled: Boolean) {
        repository.updatePreconnectEnabled(enabled)
        if (running.value) restartIfRunning()
    }

    fun updatePreferIpv6(enabled: Boolean) {
        repository.updatePreferIpv6(enabled)
        if (running.value) restartIfRunning()
    }

    fun updateTlsFragEnabled(enabled: Boolean) {
        repository.updateTlsFragEnabled(enabled)
        if (running.value) restartIfRunning()
    }

    fun updateCompactMode(enabled: Boolean) = repository.updateCompactMode(enabled)

    fun updateUpdateChannel(channel: String) {
        repository.updateUpdateChannel(channel)
    }

    fun updateCfRaceEnabled(enabled: Boolean) {
        repository.updateCfRaceEnabled(enabled)
        if (running.value) restartIfRunning()
    }

    fun updateAccentColor(color: String) = repository.updateAccentColor(color)
    fun updateAutoPauseOnVpn(enabled: Boolean) = repository.updateAutoPauseOnVpn(enabled)

    fun setShowAccentDialog(show: Boolean) {
        _showAccentDialog.value = show
    }

    fun setShowCoreTuningDialog(show: Boolean) {
        _showCoreTuningDialog.value = show
    }

    fun updateCoreTuning(
        wsTimeout: Int,
        cfTimeout: Int,
        cfCooldown: Int,
        poolMaxAge: Int,
        maxConns: Int,
        skipTlsVerify: Boolean,
    ) {
        repository.updateCoreTuning(wsTimeout, cfTimeout, cfCooldown, poolMaxAge, maxConns, skipTlsVerify)
        if (running.value) restartIfRunning()
    }

    fun addExtraLanSecret() {
        val current = config.value.extraSecretsList().toMutableList()
        if (current.size >= 5) return
        current.add(ProxySettingsRepository.generateSecret())
        repository.updateExtraSecrets(current.joinToString(","))
        if (running.value) restartIfRunning()
    }

    fun removeExtraLanSecret(target: String) {
        val next = config.value.extraSecretsList().filterNot { it.equals(target, ignoreCase = true) }
        repository.updateExtraSecrets(next.joinToString(","))
        if (running.value) restartIfRunning()
    }

    fun selectScannedCfIpPool(ips: List<String>) {
        val cleaned = ips.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        if (cleaned.isEmpty()) return
        val csv = cleaned.joinToString(",")
        _showCfScannerDialog.value = false
        updateCfIp(csv)
        val app = getApplication<Application>()
        ProxyBridge.reportMessage(app.getString(R.string.cf_scanner_pool_applied, cleaned.size))
    }

    fun probeLiveRtt() {
        if (_isProbingRtt.value) return
        viewModelScope.launch {
            _isProbingRtt.value = true
            val args = config.value.buildCliArgs()
            val ms = withContext(Dispatchers.IO) {
                try {
                    NativeProxy.nativeProbeRtt(args)
                } catch (_: Throwable) {
                    0L
                }
            }
            if (ms > 0L) {
                ProxyBridge.updateLiveRtt(ms)
            }
            _isProbingRtt.value = false
        }
    }

    fun openSniChecker(targetField: String) {
        _sniTargetField.value = targetField
        _showSniCheckDialog.value = true
        if (!_isProbingSnis.value) {
            runSniProbe()
        }
    }

    fun setShowSniCheckDialog(show: Boolean) {
        _showSniCheckDialog.value = show
    }

    fun runSniProbe() {
        if (_isProbingSnis.value) return
        viewModelScope.launch {
            _isProbingSnis.value = true
            _sniProbeResults.value = emptyList()
            val args = config.value.buildCliArgs()
            val extra = listOf(config.value.faketlsDomain, config.value.frontingDomain)
                .filter { it.isNotBlank() }
                .joinToString(",")
            val results = withContext(Dispatchers.IO) {
                try {
                    val raw = NativeProxy.nativeProbeSnis(args, extra).orEmpty()
                    DiagnosticsParser.parseSniProbeTsv(raw)
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            _sniProbeResults.value = results
            _isProbingSnis.value = false
        }
    }

    fun selectProbedSni(host: String) {
        _showSniCheckDialog.value = false
        if (_sniTargetField.value == "fronting") {
            updateFrontingDomain(host)
        } else {
            updateFaketlsDomain(host)
        }
        val app = getApplication<Application>()
        ProxyBridge.reportMessage(app.getString(R.string.sni_applied_hint, host))
    }

    fun openAutoTuneAndRun() {
        _showAutoTuneDialog.value = true
        if (!_isRunningAutoTune.value) {
            runAutoTune()
        }
    }

    fun setShowAutoTuneDialog(show: Boolean) {
        _showAutoTuneDialog.value = show
    }

    fun runAutoTune() {
        if (_isRunningAutoTune.value) return
        viewModelScope.launch {
            _isRunningAutoTune.value = true
            _autoTuneReport.value = null
            val args = config.value.buildCliArgs()
            val report = withContext(Dispatchers.IO) {
                try {
                    val raw = NativeProxy.nativeAutoTune(args).orEmpty()
                    DiagnosticsParser.parseAutoTuneTsv(raw)
                } catch (e: Throwable) {
                    AutoTuneReport(
                        ok = false,
                        bestDomain = "",
                        cfIpsCsv = "",
                        cfNoTls = true,
                        bestRttMs = 0L,
                        speedKbps = 0L,
                        throttled = false,
                        summary = e.message ?: "Ошибка автонастройки",
                    )
                }
            }
            _autoTuneReport.value = report
            _isRunningAutoTune.value = false
        }
    }

    fun applyAutoTuneResult() {
        val rep = _autoTuneReport.value ?: return
        if (!rep.ok) return
        _showAutoTuneDialog.value = false
        if (rep.bestDomain.isNotBlank()) {
            repository.updateCustomDomain(rep.bestDomain)
        }
        repository.updateCfNoTls(rep.cfNoTls)
        repository.updateCfPriority(true)
        repository.updateCfIp(rep.cfIpsCsv)
        val app = getApplication<Application>()
        TrafficHistoryManager.recordEvent(app, "profile", "Автонастройка: ${rep.bestDomain} (${rep.bestRttMs} мс)")
        if (running.value) {
            restartIfRunning()
            ProxyBridge.reportMessage(app.getString(R.string.autotune_applied_restarting))
        } else {
            ProxyBridge.reportMessage(app.getString(R.string.autotune_applied))
        }
    }

    fun clearLogs() {
        _logs.clear()
    }

    fun dismissWelcomeBanner() {
        repository.dismissWelcomeBanner()
    }

    fun joinChannelFromBanner() {
        openTelegramChannel()
        dismissWelcomeBanner()
    }

    fun setShowAllNewsDialog(show: Boolean) {
        _showAllNewsDialog.value = show
    }

    fun refreshNews() {
        viewModelScope.launch {
            newsManager.syncNews()
        }
    }

    fun openTelegramChannel() {
        openLinkUrl("https://t.me/F1NDLE_cn")
    }

    fun openLinkUrl(url: String) {
        val uri = url.toUri()
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            ProxyBridge.reportMessage(getApplication<Application>().getString(R.string.telegram_missing))
        }
    }

    fun requestAddQuickSettingsTile() {
        val app = getApplication<Application>()
        ProxyTileService.requestAddTile(app) { supported, added ->
            if (supported) {
                if (added) {
                    ProxyBridge.reportMessage(app.getString(R.string.tile_added_success))
                }
            } else {
                ProxyBridge.reportMessage(app.getString(R.string.tile_manual_add_hint))
            }
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 500
    }
}
