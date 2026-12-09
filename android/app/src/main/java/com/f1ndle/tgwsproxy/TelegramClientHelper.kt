package com.f1ndle.tgwsproxy

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.net.toUri

data class TelegramClientApp(
    val packageName: String,
    val label: String,
)

object TelegramClientHelper {
    private val knownPackages = listOf(
        "org.telegram.messenger" to "Telegram",
        "org.telegram.messenger.web" to "Telegram (Direct)",
        "org.telegram.messenger.beta" to "Telegram Beta",
        "com.radolyn.ayugram" to "AyuGram",
        "tw.nekomimi.nekogram" to "Nekogram",
        "nekox.messenger" to "NekoX",
        "org.thunderdog.challegram" to "Telegram X",
        "org.forkclient.messenger" to "Forkgram",
        "uz.unnarsx.cherrygram" to "Cherrygram",
        "org.telegram.plus" to "Plus Messenger",
        "app.nicegram" to "Nicegram",
        "com.exteragram.messenger" to "exteraGram",
        "com.iMe.android" to "iMe",
        "org.vidogram.messenger" to "Vidogram",
        "ir.ilmili.telegraph" to "Graph Messenger",
    )

    fun findInstalledClients(context: Context): List<TelegramClientApp> {
        val pm = context.packageManager
        val found = linkedMapOf<String, TelegramClientApp>()

        // 1. Discover via tg:// intent resolution (catches custom forks too)
        try {
            val probeIntent = Intent(Intent.ACTION_VIEW, "tg://proxy?server=127.0.0.1&port=1443&secret=dd00".toUri())
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(probeIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probeIntent, 0)
            }
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                found.putIfAbsent(pkg, TelegramClientApp(pkg, label))
            }
        } catch (_: Throwable) {
        }

        // 2. Check known packages explicitly
        for ((pkg, fallbackName) in knownPackages) {
            if (found.containsKey(pkg)) continue
            try {
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
                val label = pm.getApplicationLabel(appInfo)?.toString()?.takeIf { it.isNotBlank() } ?: fallbackName
                found[pkg] = TelegramClientApp(pkg, label)
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: Throwable) {
            }
        }

        return found.values.toList()
    }

    fun openLink(context: Context, link: String, packageName: String? = null): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, link.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!packageName.isNullOrBlank()) {
                setPackage(packageName)
            }
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Throwable) {
            false
        }
    }
}
