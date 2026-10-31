package com.f1ndle.tgwsproxy.keepalive

import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

object ShizukuHelper {
    private const val TAG = "ShizukuHelper"
    const val SHIZUKU_PERMISSION_REQUEST_CODE = 4001

    /**
     * Checks if Shizuku binder is alive and responding.
     */
    fun isRunning(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (e: Throwable) {
            Log.d(TAG, "Shizuku pingBinder failed: ${e.message}")
            false
        }
    }

    /**
     * Checks if this app has been granted Shizuku permission.
     */
    fun hasPermission(): Boolean {
        if (!isRunning()) return false
        return try {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }
        } catch (e: Throwable) {
            Log.d(TAG, "Shizuku checkSelfPermission failed: ${e.message}")
            false
        }
    }

    /**
     * Requests Shizuku permission.
     */
    fun requestPermission(requestCode: Int = SHIZUKU_PERMISSION_REQUEST_CODE) {
        if (!isRunning()) return
        try {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(requestCode)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to request Shizuku permission", e)
        }
    }

    /**
     * Executes shell commands in Shizuku's ADB shell context (uid 2000).
     */
    suspend fun execute(commands: List<String>): CommandResult = withContext(Dispatchers.IO) {
        if (!isRunning()) {
            return@withContext CommandResult(false, "Shizuku service is not running")
        }
        if (!hasPermission()) {
            return@withContext CommandResult(false, "Shizuku permission not granted")
        }
        if (commands.isEmpty()) {
            return@withContext CommandResult(true, "No commands to execute")
        }

        try {
            // Shizuku.newProcess is hidden / private in Shizuku 13.x; access via reflection.
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            method.isAccessible = true
            val process = method.invoke(null, arrayOf("sh"), null, null) as? java.lang.Process
                ?: return@withContext CommandResult(false, "Shizuku process could not be started")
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
        } catch (e: Throwable) {
            Log.e(TAG, "Shizuku command execution failed", e)
            CommandResult(false, e.message ?: "Shizuku execution error")
        }
    }
}
