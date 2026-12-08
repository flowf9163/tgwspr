package com.f1ndle.tgwsproxy

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object AppDisguiseHelper {
    const val MODE_DEFAULT = "default"
    const val MODE_CALCULATOR = "calculator"
    const val MODE_NOTES = "notes"

    private val aliases = mapOf(
        MODE_DEFAULT to "com.f1ndle.tgwsproxy.LauncherDefault",
        MODE_CALCULATOR to "com.f1ndle.tgwsproxy.LauncherCalculator",
        MODE_NOTES to "com.f1ndle.tgwsproxy.LauncherNotes",
    )

    fun applyDisguise(context: Context, mode: String) {
        val pm = context.packageManager
        val targetMode = if (aliases.containsKey(mode)) mode else MODE_DEFAULT
        val targetClass = aliases[targetMode] ?: return

        // Enable the target launcher alias FIRST so the launcher never loses the icon.
        try {
            pm.setComponentEnabledSetting(
                ComponentName(context, targetClass),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        } catch (_: Throwable) {
        }

        aliases.forEach { (key, className) ->
            if (key != targetMode) {
                try {
                    pm.setComponentEnabledSetting(
                        ComponentName(context, className),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                } catch (_: Throwable) {
                }
            }
        }
    }
}
