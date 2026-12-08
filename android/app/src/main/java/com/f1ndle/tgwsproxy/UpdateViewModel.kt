package com.f1ndle.tgwsproxy

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.f1ndle.tgwsproxy.update.UpdateChecker
import com.f1ndle.tgwsproxy.update.UpdateInfo
import com.f1ndle.tgwsproxy.update.installedVersionCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Downloading(
        val percent: Int,
        val downloaded: Long,
        val total: Long,
    ) : UpdateUiState

    data class Ready(val info: UpdateInfo, val apk: File) : UpdateUiState
    data class PermissionRequired(val info: UpdateInfo, val apk: File) : UpdateUiState
    data class Error(val message: String, val manual: Boolean) : UpdateUiState
}

class UpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val checker = UpdateChecker(application)
    private val preferences =
        application.getSharedPreferences("update_check", Context.MODE_PRIVATE)
    private val installedCode = installedVersionCode(application)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val currentVersionName: String = runCatching {
        application.packageManager.getPackageInfo(application.packageName, 0).versionName
    }.getOrNull() ?: "?"

    init {
        check(manual = false)
    }

    fun check(manual: Boolean) {
        val current = _state.value
        if (current is UpdateUiState.Checking || current is UpdateUiState.Downloading) return
        if (!manual) {
            val lastCheck = preferences.getLong(KEY_LAST_CHECK, 0L)
            if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        }

        _state.value = UpdateUiState.Checking
        val channel = ProxySettingsRepository.getUpdateChannel(getApplication())
        viewModelScope.launch {
            checker.checkForUpdate(installedCode, channel)
                .onSuccess { info ->
                    preferences.edit()
                        .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                        .apply()
                    _state.value = when {
                        info != null -> UpdateUiState.Available(info)
                        manual -> UpdateUiState.UpToDate
                        else -> UpdateUiState.Idle
                    }
                }
                .onFailure { error ->
                    _state.value = if (manual) {
                        UpdateUiState.Error(error.message ?: "Не удалось проверить обновления", true)
                    } else {
                        UpdateUiState.Idle
                    }
                }
        }
    }

    fun download() {
        val info = (_state.value as? UpdateUiState.Available)?.info ?: return
        _state.value = UpdateUiState.Downloading(0, 0, info.artifact.size)
        viewModelScope.launch {
            checker.download(info) { percent, downloaded, total ->
                _state.value = UpdateUiState.Downloading(percent, downloaded, total)
            }.onSuccess { apk ->
                _state.value = UpdateUiState.Ready(info, apk)
            }.onFailure { error ->
                _state.value = UpdateUiState.Error(
                    error.message ?: "Не удалось скачать обновление",
                    true,
                )
            }
        }
    }

    fun install() {
        val current = _state.value
        val info: UpdateInfo
        val apk: File
        when (current) {
            is UpdateUiState.Ready -> {
                info = current.info
                apk = current.apk
            }

            is UpdateUiState.PermissionRequired -> {
                info = current.info
                apk = current.apk
            }

            else -> return
        }

        if (!checker.canInstallPackages()) {
            _state.value = UpdateUiState.PermissionRequired(info, apk)
            return
        }

        checker.install(apk)
            .onSuccess { _state.value = UpdateUiState.Idle }
            .onFailure { error ->
                _state.value = UpdateUiState.Error(
                    error.message ?: "Не удалось запустить установку",
                    true,
                )
            }
    }

    fun openInstallPermissionSettings() {
        checker.openInstallPermissionSettings()
        val current = _state.value
        if (current is UpdateUiState.Ready) {
            _state.value = UpdateUiState.PermissionRequired(current.info, current.apk)
        }
    }

    fun onResume() {
        val current = _state.value
        if (current is UpdateUiState.PermissionRequired && checker.canInstallPackages()) {
            install()
        }
    }

    fun dismiss() {
        val current = _state.value
        if (current is UpdateUiState.Available && current.info.mandatory) return
        _state.value = UpdateUiState.Idle
    }

    companion object {
        private const val KEY_LAST_CHECK = "last_check"
        private const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    }
}
