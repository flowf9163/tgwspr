package com.f1ndle.tgwsproxy

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri
import java.util.Locale

data class OemBatteryGuide(
    val vendorName: String,
    val steps: String,
)

object BatteryOptimizationHelper {
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context): Boolean {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return true
        } catch (_: Throwable) {
        }

        return try {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun openAppDetailsSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    fun detectOemGuide(): OemBatteryGuide {
        val mfr = (Build.MANUFACTURER ?: "").lowercase(Locale.ROOT)
        val brand = (Build.BRAND ?: "").lowercase(Locale.ROOT)
        val combined = "$mfr $brand"

        return when {
            combined.contains("xiaomi") || combined.contains("redmi") || combined.contains("poco") ->
                OemBatteryGuide(
                    vendorName = "Xiaomi / HyperOS (MIUI)",
                    steps = "1. Настройки → Приложения → TG WS Proxy → Контроль активности → «Нет ограничений».\n" +
                        "2. Включите «Автозапуск в фоне».\n" +
                        "3. В списке недавних приложений зажмите карточку и закрепите её (значок замка).",
                )

            combined.contains("samsung") ->
                OemBatteryGuide(
                    vendorName = "Samsung OneUI",
                    steps = "1. Настройки → Приложения → TG WS Proxy → Батарея → «Не ограничено».\n" +
                        "2. Обслуживание устройства → Батарея → Ограничения фонового использования → «Приложения без режима сна» → добавьте TG WS Proxy.",
                )

            combined.contains("oppo") || combined.contains("realme") || combined.contains("oneplus") ->
                OemBatteryGuide(
                    vendorName = "OPPO / Realme / OnePlus",
                    steps = "1. Настройки → Приложения → TG WS Proxy → Расход заряда → разрешите работу в фоне и автозапуск.\n" +
                        "2. Зафиксируйте приложение в меню многозадачности (значок замка).",
                )

            combined.contains("huawei") || combined.contains("honor") ->
                OemBatteryGuide(
                    vendorName = "Huawei / Honor",
                    steps = "1. Настройки → Батарея → Запуск приложений → найдите TG WS Proxy.\n" +
                        "2. Отключите «Управлять автоматически» и включите все 3 пункта вручную (Автозапуск, Косвенный запуск, Работа в фоне).",
                )

            combined.contains("vivo") || combined.contains("iqoo") ->
                OemBatteryGuide(
                    vendorName = "Vivo / iQOO",
                    steps = "1. Настройки → Батарея → Фоновое энергопотребление → разрешите высокое энергопотребление в фоне для TG WS Proxy.\n" +
                        "2. Разрешите автозапуск в iManager.",
                )

            else ->
                OemBatteryGuide(
                    vendorName = Build.MANUFACTURER?.takeIf { it.isNotBlank() } ?: "Android",
                    steps = "1. Нажмите кнопку ниже, чтобы убрать TG WS Proxy из оптимизации батареи (Doze).\n" +
                        "2. В свойствах приложения проверьте, что фоновая работа не ограничена системой.",
                )
        }
    }
}
