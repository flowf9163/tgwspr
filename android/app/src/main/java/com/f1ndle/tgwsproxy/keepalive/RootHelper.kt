package com.f1ndle.tgwsproxy.keepalive

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader

object RootHelper {
    private const val TAG = "RootHelper"

    private val SU_BINARY_PATHS = arrayOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/data/local/su",
    )

    /**
     * Checks if a su binary exists in the filesystem.
     */
    fun hasSuBinary(): Boolean {
        for (path in SU_BINARY_PATHS) {
            try {
                if (File(path).exists()) return true
            } catch (_: SecurityException) {
            }
        }
        val pathEnv = System.getenv("PATH") ?: return false
        for (dir in pathEnv.split(":")) {
            val file = File(dir.trim(), "su")
            try {
                if (file.exists()) return true
            } catch (_: SecurityException) {
            }
        }
        return false
    }

    /**
     * Verifies that running `su` actually grants root access (uid=0).
     */
    suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        if (!hasSuBinary()) return@withContext false
        try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            exitCode == 0 && output.contains("uid=0")
        } catch (e: Exception) {
            Log.d(TAG, "Root check failed: ${e.message}")
            false
        }
    }

    /**
     * Executes a batch of shell commands with root privileges.
     */
    suspend fun execute(commands: List<String>): CommandResult = withContext(Dispatchers.IO) {
        if (commands.isEmpty()) {
            return@withContext CommandResult(true, "No commands to execute")
        }
        try {
            val process = Runtime.getRuntime().exec("su")
            val output = StringBuilder()
            val error = StringBuilder()

            DataOutputStream(process.outputStream).use { os ->
                for (cmd in commands) {
                    os.writeBytes("$cmd\n")
                }
                os.writeBytes("exit\n")
                os.flush()
            }

            val outReader = BufferedReader(InputStreamReader(process.inputStream))
            val errReader = BufferedReader(InputStreamReader(process.errorStream))

            var line: String?
            while (outReader.readLine().also { line = it } != null) {
                output.append(line).append("\n")
            }
            while (errReader.readLine().also { line = it } != null) {
                error.append(line).append("\n")
            }

            val exitCode = process.waitFor()
            val success = exitCode == 0
            val msg = if (success) {
                output.toString().trim().ifEmpty { "Success" }
            } else {
                error.toString().trim().ifEmpty { "Exit code $exitCode" }
            }
            CommandResult(success, msg)
        } catch (e: Exception) {
            Log.e(TAG, "Root execution failed", e)
            CommandResult(false, e.message ?: "Execution error")
        }
    }
}
