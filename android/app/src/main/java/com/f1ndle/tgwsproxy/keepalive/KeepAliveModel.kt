package com.f1ndle.tgwsproxy.keepalive

data class CommandResult(
    val success: Boolean,
    val message: String,
)

data class KeepAliveStatus(
    val rootAvailable: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuPermission: Boolean = false,
    val shizukuInstalled: Boolean = false,
)

sealed class KeepAliveExecutionResult {
    data class Success(val appliedMethod: String, val details: String) : KeepAliveExecutionResult()
    data class Partial(val appliedMethod: String, val warning: String) : KeepAliveExecutionResult()
    data class Error(val reason: String) : KeepAliveExecutionResult()
    object Disabled : KeepAliveExecutionResult()
}
