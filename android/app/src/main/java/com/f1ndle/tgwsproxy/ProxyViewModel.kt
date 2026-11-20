package com.f1ndle.tgwsproxy

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.mutableStateListOf
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ProxyViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ProxySettingsRepository(application)
    val config: StateFlow<ProxyConfigData> = repository.config

    val running = ProxyBridge.running
    val tgLink = ProxyBridge.tgLink
    val error = ProxyBridge.error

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

    private val _keepAliveStatus = MutableStateFlow(com.f1ndle.tgwsproxy.keepalive.KeepAliveStatus())
    val keepAliveStatus: StateFlow<com.f1ndle.tgwsproxy.keepalive.KeepAliveStatus> = _keepAliveStatus.asStateFlow()

    private val _isApplyingKeepAlive = MutableStateFlow(false)
    val isApplyingKeepAlive: StateFlow<Boolean> = _isApplyingKeepAlive.asStateFlow()

    private val quotesManager = com.f1ndle.tgwsproxy.quotes.QuotesManager(application)
    private val newsManager = com.f1ndle.tgwsproxy.news.NewsManager(application)

    val showWelcomeBanner: StateFlow<Boolean> = repository.showWelcomeBanner
    val newsPosts = newsManager.posts
    val latestNewsPost = newsManager.latestPost

    private val _showAllNewsDialog = MutableStateFlow(false)
    val showAllNewsDialog: StateFlow<Boolean> = _showAllNewsDialog.asStateFlow()

    private val _floatingQuote = MutableStateFlow<String?>(null)
    val floatingQuote: StateFlow<String?> = _floatingQuote.asStateFlow()

    private val _showPortConflictDialog = MutableStateFlow(false)
    val showPortConflictDialog: StateFlow<Boolean> = _showPortConflictDialog.asStateFlow()

    private val _conflictingPort = MutableStateFlow(1443)
    val conflictingPort: StateFlow<Int> = _conflictingPort.asStateFlow()

    private val _suggestedPort = MutableStateFlow(1444)
    val suggestedPort: StateFlow<Int> = _suggestedPort.asStateFlow()

    init {
        ProxyBridge.syncFromNative()
        com.f1ndle.tgwsproxy.keepalive.ShizukuHelper.init {
            refreshKeepAliveStatus()
        }
        refreshKeepAliveStatus()
        viewModelScope.launch {
            quotesManager.syncQuotes()
        }
        viewModelScope.launch {
            newsManager.syncNews()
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
            val currentPort = config.value.port
            if (!isPortAvailable(currentPort)) {
                _conflictingPort.value = currentPort
                _suggestedPort.value = findNextAvailablePort(currentPort + 1)
                _showPortConflictDialog.value = true
                return
            }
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
        autoOpenPending = false
        val args = config.value.buildCliArgs()
        ProxyService.start(getApplication(), args)
    }

    fun stop() {
        ProxyService.stop(getApplication())
    }

    fun openLink() {
        onUserAction()
        val link = tgLink.value ?: config.value.expectedTgLink
        val intent = Intent(Intent.ACTION_VIEW, link.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            ProxyBridge.reportMessage(getApplication<Application>().getString(R.string.telegram_missing))
        }
    }

    fun openSocks5Link() {
        onUserAction()
        val link = config.value.expectedSocks5Link
        val intent = Intent(Intent.ACTION_VIEW, link.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            getApplication<Application>().startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            ProxyBridge.reportMessage(getApplication<Application>().getString(R.string.telegram_missing))
        }
    }

    fun updateAutostart(enabled: Boolean) = repository.updateAutostart(enabled)
    fun updateConnectionMode(mode: String) = repository.updateConnectionMode(mode)
    fun updateCfPriority(enabled: Boolean) = repository.updateCfPriority(enabled)
    fun updateCfBalance(enabled: Boolean) = repository.updateCfBalance(enabled)
    fun updateTcpFallback(enabled: Boolean) = repository.updateTcpFallback(enabled)
    fun updateDefaultDomains(enabled: Boolean) = repository.updateDefaultDomains(enabled)
    fun updateCustomDomain(domain: String) = repository.updateCustomDomain(domain)
    fun updateWorkerDomain(domain: String) = repository.updateWorkerDomain(domain)
    fun updateFaketlsDomain(domain: String) = repository.updateFaketlsDomain(domain)
    fun updatePoolSize(size: Int) = repository.updatePoolSize(size)
    fun updateSecret(secret: String) = repository.updateSecret(secret)
    fun regenerateSecret(): String = repository.regenerateSecret()

    fun copyToClipboard(label: String, text: String) {
        val clipboard = getApplication<Application>().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText(label, text)
        clipboard?.setPrimaryClip(clip)
        ProxyBridge.reportMessage(getApplication<Application>().getString(R.string.secret_copied_hint))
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

    fun updateQuiet(quiet: Boolean) = repository.updateQuiet(quiet)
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
