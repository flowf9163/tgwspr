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

    const val WATCHDOG_SCRIPT_PATH = "/data/local/tmp/tgws_watchdog.sh"
    const val WATCHDOG_FLAG_ACTIVE = "/data/local/tmp/tgws_keepalive_active"
    const val WATCHDOG_FLAG_PROTECT_TG = "/data/local/tmp/tgws_protect_tg"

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

    private fun buildWatchdogScript(pkg: String): String {
        return """
cat << 'EOF' > $WATCHDOG_SCRIPT_PATH
#!/system/bin/sh
FLAG="$WATCHDOG_FLAG_ACTIVE"
TG_FLAG="$WATCHDOG_FLAG_PROTECT_TG"
PKG="$pkg"
SERVICE="${'$'}PKG/.ProxyService"
ACTION="${'$'}PKG.START"

while [ -f "${'$'}FLAG" ]; do
    PID=${'$'}(pidof ${'$'}PKG 2>/dev/null)
    if [ -z "${'$'}PID" ]; then
        am start-foreground-service --user 0 -n "${'$'}SERVICE" -a "${'$'}ACTION" >/dev/null 2>&1
        sleep 1
        PID=${'$'}(pidof ${'$'}PKG 2>/dev/null)
    fi

    if [ -n "${'$'}PID" ] && [ -d "/proc/${'$'}PID" ]; then
        echo -1000 > /proc/${'$'}PID/oom_score_adj 2>/dev/null
        chmod 444 /proc/${'$'}PID/oom_score_adj 2>/dev/null
    fi

    if [ -f "${'$'}TG_FLAG" ]; then
        for tg in org.telegram.messenger org.telegram.messenger.web org.telegram.messenger.beta org.telegram.plus org.thunderdog.challegram nekox.messenger org.forkclient.messenger org.forkgram.messenger; do
            for p in ${'$'}(pidof ${'$'}tg 2>/dev/null); do
                if [ -d "/proc/${'$'}p" ]; then
                    echo -900 > /proc/${'$'}p/oom_score_adj 2>/dev/null
                fi
            done
        done
    fi

    sleep 2
done
EOF
        """.trimIndent()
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
        commands.add("dumpsys deviceidle whitelist +$myPkg 2>/dev/null || true")
        commands.add("cmd appops set $myPkg RUN_IN_BACKGROUND allow 2>/dev/null || true")
        commands.add("cmd appops set $myPkg RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true")
        commands.add("cmd appops set $myPkg START_FOREGROUND allow 2>/dev/null || true")

        // OEM-specific background autostart rules (Xiaomi MIUI/HyperOS, Oppo, Huawei, Vivo, Samsung)
        commands.add("cmd appops set $myPkg 10008 allow 2>/dev/null || true")
        commands.add("cmd appops set $myPkg AUTO_START allow 2>/dev/null || true")
        commands.add("cmd appops set $myPkg 10021 allow 2>/dev/null || true")
        commands.add("dumpsys powerkeeper allow $myPkg 2>/dev/null || true")

        // Disable Android 11+ Cached App Freezer
        commands.add("cmd device_config put activity_manager use_freezer false 2>/dev/null || true")
        commands.add("device_config put activity_manager use_freezer false 2>/dev/null || true")

        // 2. Protect Telegram clients if enabled
        if (config.keepAliveProtectTelegram) {
            val tgPackages = findInstalledTelegramPackages(context).ifEmpty {
                listOf("org.telegram.messenger", "org.telegram.messenger.web")
            }
            for (pkg in tgPackages) {
                commands.add("dumpsys deviceidle whitelist +$pkg 2>/dev/null || true")
                commands.add("cmd appops set $pkg RUN_IN_BACKGROUND allow 2>/dev/null || true")
                commands.add("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true")
                commands.add("cmd appops set $pkg 10008 allow 2>/dev/null || true")
                commands.add("cmd appops set $pkg AUTO_START allow 2>/dev/null || true")
            }
        }

        // 3. Disable Android 12+ Phantom Process Killer if enabled
        if (config.keepAliveDisablePhantom && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            commands.add("cmd device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null || true")
            commands.add("cmd device_config set_sync_disabled_for_tests persistent 2>/dev/null || true")
            commands.add("/system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null || true")
        }

        // 4. Set OOM score adj to -1000 (only possible with Root UID 0) & Start Root Watchdog
        if (methodToUse == "root") {
            if (config.keepAliveOomLock && myPid > 0) {
                commands.add("if [ -d /proc/$myPid ]; then echo -1000 > /proc/$myPid/oom_score_adj 2>/dev/null; chmod 444 /proc/$myPid/oom_score_adj 2>/dev/null; fi")
            }
            if (config.keepAliveProtectTelegram) {
                val tgPackages = findInstalledTelegramPackages(context)
                for (pkg in tgPackages) {
                    commands.add("for p in $(pidof $pkg 2>/dev/null); do if [ -d /proc/\$p ]; then echo -900 > /proc/\$p/oom_score_adj 2>/dev/null; fi; done")
                }
            }

            // Flag files for persistent root watchdog daemon
            commands.add("touch $WATCHDOG_FLAG_ACTIVE")
            if (config.keepAliveProtectTelegram) {
                commands.add("touch $WATCHDOG_FLAG_PROTECT_TG")
            } else {
                commands.add("rm -f $WATCHDOG_FLAG_PROTECT_TG 2>/dev/null || true")
            }

            // Write watchdog script line by line
            buildWatchdogScript(myPkg).lines().forEach { line ->
                commands.add(line)
            }
            commands.add("chmod 755 $WATCHDOG_SCRIPT_PATH")

            // Kill any old instance and spawn persistent watchdog daemon
            commands.add("pkill -f 'tgws_watchdog.sh' 2>/dev/null || true")
            commands.add("nohup sh $WATCHDOG_SCRIPT_PATH </dev/null >/dev/null 2>&1 &")
        }

        Log.d(TAG, "Executing keep-alive via $methodToUse: ${commands.size} commands")
        val result = if (methodToUse == "root") {
            RootHelper.execute(commands)
        } else {
            ShizukuHelper.execute(commands)
        }

        if (result.success) {
            val details = if (methodToUse == "root") {
                "Защита активна (Watchdog запущен, OOM -1000)"
            } else {
                "Защита активна (${commands.size} правил применено)"
            }
            KeepAliveExecutionResult.Success(
                appliedMethod = if (methodToUse == "root") "Root (su)" else "Shizuku (ADB)",
                details = details,
            )
        } else {
            KeepAliveExecutionResult.Partial(
                appliedMethod = if (methodToUse == "root") "Root (su)" else "Shizuku (ADB)",
                warning = result.message,
            )
        }
    }

    suspend fun stopKeepAlive(context: Context) = withContext(Dispatchers.IO) {
        try {
            if (RootHelper.isRootAvailable()) {
                val cleanupCmds = listOf(
                    "rm -f $WATCHDOG_FLAG_ACTIVE $WATCHDOG_FLAG_PROTECT_TG 2>/dev/null || true",
                    "pkill -f 'tgws_watchdog.sh' 2>/dev/null || true"
                )
                RootHelper.execute(cleanupCmds)
            }
        } catch (e: Throwable) {
            Log.d(TAG, "Failed to stop keep-alive: ${e.message}")
        }
    }
}
