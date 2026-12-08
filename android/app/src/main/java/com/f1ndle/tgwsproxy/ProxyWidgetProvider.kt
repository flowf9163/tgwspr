package com.f1ndle.tgwsproxy

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews

class ProxyWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        NativeProxy.load()
        ProxyBridge.syncFromNative()
        for (appWidgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateSingleWidget(context, appWidgetManager, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_TOGGLE) {
            NativeProxy.load()
            ProxyBridge.syncFromNative()
            val running = ProxyBridge.running.value || NativeProxy.nativeIsRunning()
            if (running) {
                ProxyService.stop(context)
            } else {
                val args = ProxySettingsRepository.getSavedArgs(context)
                ProxyService.start(context, args)
            }
            requestUpdate(context)
        }
    }

    companion object {
        const val ACTION_WIDGET_TOGGLE = "com.f1ndle.tgwsproxy.WIDGET_TOGGLE"

        fun requestUpdate(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, ProxyWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                for (id in ids) {
                    updateSingleWidget(context, manager, id)
                }
            } catch (_: Throwable) {
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val running = ProxyBridge.running.value || try {
                NativeProxy.nativeIsRunning()
            } catch (_: Throwable) {
                false
            }
            val stats = ProxyBridge.stats.value

            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 140)
            val isCompact1x1 = minWidthDp < 105

            val views = RemoteViews(context.packageName, R.layout.widget_proxy)
            views.setViewVisibility(
                R.id.widget_info_container,
                if (isCompact1x1) View.GONE else View.VISIBLE,
            )

            views.setImageViewResource(
                R.id.widget_status_dot,
                if (running) R.drawable.widget_dot_on else R.drawable.widget_dot_off,
            )
            views.setInt(
                R.id.widget_toggle_btn,
                "setBackgroundResource",
                if (running) R.drawable.widget_btn_on else R.drawable.widget_btn_off,
            )

            val subtitle = if (!running) {
                context.getString(R.string.widget_status_off)
            } else if (stats.bytesUp > 0L || stats.bytesDown > 0L) {
                val route = stats.lastRoute.ifBlank { "Proxy" }
                "$route · ↓${NetworkUtils.formatBytes(stats.bytesDown)} ↑${NetworkUtils.formatBytes(stats.bytesUp)}"
            } else if (stats.lastRoute.isNotBlank()) {
                stats.lastRoute
            } else {
                context.getString(R.string.widget_status_on)
            }
            views.setTextViewText(R.id.widget_subtitle, subtitle)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                100,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_info_container, openPending)

            val toggleIntent = Intent(context, ProxyWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_TOGGLE
            }
            val togglePending = PendingIntent.getBroadcast(
                context,
                101,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_toggle_btn, togglePending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
