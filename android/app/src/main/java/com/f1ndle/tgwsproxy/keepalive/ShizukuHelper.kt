package com.f1ndle.tgwsproxy.keepalive

import android.content.Context
import android.content.Intent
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
    const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"

    private var isInitialized = false
    private var onStatusChangedListener: (() -> Unit)? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Log.i(TAG, "Shizuku binder received (ping=${isRunning()})")
        onStatusChangedListener?.invoke()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Log.i(TAG, "Shizuku binder dead")
        onStatusChangedListener?.invoke()
    }

    private val requestPermissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        Log.i(TAG, "Shizuku permission result: $grantResult (req=$requestCode)")
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
            onStatusChangedListener?.invoke()
        }
    }

    /**
     * Registers sticky binder and permission lifecycle listeners.
     */
    fun init(onStatusChanged: (() -> Unit)? = null) {
        if (onStatusChanged != null) {
            onStatusChangedListener = onStatusChanged
        }
        if (isInitialized) return
        isInitialized = true
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(requestPermissionResultListener)
            Log.d(TAG, "Shizuku listeners registered successfully")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to register Shizuku listeners", e)
        }
    }

    fun setOnStatusChangedListener(listener: (() -> Unit)?) {
        onStatusChangedListener = listener
    }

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
     * Requests Shizuku permission. Returns true if request was dispatched.
     */
    fun requestPermission(requestCode: Int = SHIZUKU_PERMISSION_REQUEST_CODE): Boolean {
        if (!isRunning()) {
            Log.w(TAG, "Cannot request permission: Shizuku binder is not running")
            return false
        }
        return try {
            if (Shizuku.isPreV11()) {
                false
            } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(requestCode)
                true
            } else {
                true
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to request Shizuku permission", e)
            false
        }
    }

    /**
     * Checks if the Shizuku Manager application is installed.
     */
    fun isShizukuInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0) != null
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Launches the Shizuku Manager application.
     */
    fun openShizukuApp(context: Context): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE_NAME)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to open Shizuku app", e)
            false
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
