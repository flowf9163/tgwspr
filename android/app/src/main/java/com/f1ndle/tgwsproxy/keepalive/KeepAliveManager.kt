package com.f1ndle.tgwsproxy.keepalive

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log
import com.f1ndle.tgwsproxy.ProxyConfigData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object KeepAliveManager {
    private const val TAG = "KeepAliveManager"

    private val KNOWN_TELEGRAM_PACKAGES = listOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.messenger.beta",
        "org.telegram.plus",
        "org.thunderdog.challegram",
        "nekox.messenger",
        "org.forkclient.messenger",
        "org.forkgram.messenger",
    )

    suspend fun checkStatus(context: Context? = null): KeepAliveStatus = withContext(Dispatchers.IO) {
        val rootOk = RootHelper.isRootAvailable()
        val shizukuRunning = ShizukuHelper.isRunning()
        val shizukuPerm = if (shizukuRunning) ShizukuHelper.hasPermission() else false
        val shizukuInstalled = if (context != null) ShizukuHelper.isShizukuInstalled(context) else false
        KeepAliveStatus(
            rootAvailable = rootOk,
            shizukuRunning = shizukuRunning,
            shizukuPermission = shizukuPerm,
            shizukuInstalled = shizukuInstalled,
        )
    }

    fun findInstalledTelegramPackages(context: Context): List<String> {
        val pm = context.packageManager
        val installed = mutableListOf<String>()
        for (pkg in KNOWN_TELEGRAM_PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0)
                installed.add(pkg)
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: Exception) {
            }
        }
        return installed
    }

    suspend fun applyKeepAlive(
        context: Context,
        config: ProxyConfigData,
    ): KeepAliveExecutionResult = withContext(Dispatchers.IO) {
        if (!config.keepAliveEnabled) {
            return@withContext KeepAliveExecutionResult.Disabled
        }

        val status = checkStatus()
        val methodToUse = when (config.keepAliveMode.lowercase()) {
            "root" -> {
                if (!status.rootAvailable) {
                    return@withContext KeepAliveExecutionResult.Error("Root (su) не обнаружен или доступ не предоставлен")
                }
                "root"
            }
            "shizuku" -> {
                if (!status.shizukuRunning) {
                    return@withContext KeepAliveExecutionResult.Error("Сервис Shizuku не запущен")
                }
                if (!status.shizukuPermission) {
                    return@withContext KeepAliveExecutionResult.Error("Разрешение Shizuku не предоставлено")
                }
                "shizuku"
            }
            else -> { // "auto"
                when {
                    status.rootAvailable -> "root"
                    status.shizukuRunning && status.shizukuPermission -> "shizuku"
                    status.shizukuRunning && !status.shizukuPermission -> {
                        return@withContext KeepAliveExecutionResult.Error("Требуется предоставить разрешение Shizuku")
                    }
                    else -> {
                        return@withContext KeepAliveExecutionResult.Error("Ни Root, ни активный Shizuku не обнаружены")
                    }
                }
            }
        }

        val commands = mutableListOf<String>()
        val myPkg = context.packageName
        val myPid = Process.myPid()

        // 1. Whitelist our proxy app in Doze and background execution
        commands.add("dumpsys deviceidle whitelist +$myPkg")
        commands.add("cmd appops set $myPkg RUN_IN_BACKGROUND allow")
        commands.add("cmd appops set $myPkg RUN_ANY_IN_BACKGROUND allow")

        // 2. Protect Telegram clients if enabled
        if (config.keepAliveProtectTelegram) {
            val tgPackages = findInstalledTelegramPackages(context).ifEmpty {
                listOf("org.telegram.messenger", "org.telegram.messenger.web")
            }
            for (pkg in tgPackages) {
                commands.add("dumpsys deviceidle whitelist +$pkg")
                commands.add("cmd appops set $pkg RUN_IN_BACKGROUND allow")
                commands.add("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow")
            }
        }

        // 3. Disable Android 12+ Phantom Process Killer if enabled
        if (config.keepAliveDisablePhantom && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            commands.add("cmd device_config put activity_manager max_phantom_processes 2147483647")
            commands.add("cmd device_config set_sync_disabled_for_tests persistent")
            commands.add("/system/bin/device_config put activity_manager max_phantom_processes 2147483647")
        }

        // 4. Set OOM score adj to -1000 (only possible with Root UID 0)
        if (methodToUse == "root" && config.keepAliveOomLock) {
            commands.add("if [ -d /proc/$myPid ]; then echo -1000 > /proc/$myPid/oom_score_adj; fi")
            if (config.keepAliveProtectTelegram) {
                val tgPackages = findInstalledTelegramPackages(context)
                for (pkg in tgPackages) {
                    commands.add("for p in $(pidof $pkg 2>/dev/null); do if [ -d /proc/\$p ]; then echo -900 > /proc/\$p/oom_score_adj; fi; done")
                }
            }
        }

        Log.d(TAG, "Executing keep-alive via $methodToUse: ${commands.size} commands")
        val result = if (methodToUse == "root") {
            RootHelper.execute(commands)
        } else {
            ShizukuHelper.execute(commands)
        }

        if (result.success) {
            KeepAliveExecutionResult.Success(
                appliedMethod = if (methodToUse == "root") "Root (su)" else "Shizuku (ADB)",
                details = "Защита активна (${commands.size} правил применено)",
            )
        } else {
            KeepAliveExecutionResult.Partial(
                appliedMethod = if (methodToUse == "root") "Root (su)" else "Shizuku (ADB)",
                warning = result.message,
            )
        }
    }
}
