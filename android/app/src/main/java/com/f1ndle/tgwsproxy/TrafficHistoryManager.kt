package com.f1ndle.tgwsproxy

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyTrafficEntry(
    val date: String,
    val wifiUp: Long,
    val wifiDown: Long,
    val mobileUp: Long,
    val mobileDown: Long,
) {
    val totalWifi: Long get() = wifiUp + wifiDown
    val totalMobile: Long get() = mobileUp + mobileDown
    val totalAll: Long get() = totalWifi + totalMobile
}

data class ProxyEventEntry(
    val timestampMs: Long,
    val category: String,
    val message: String,
)

object TrafficHistoryManager {
    private const val PREFS_NAME = "tgws_traffic_history"
    private const val KEY_DAILY_JSON = "daily_json"
    private const val KEY_EVENTS_JSON = "events_json"
    private const val MAX_DAYS = 30
    private const val MAX_EVENTS = 60

    private val lock = Any()
    private val _daily = MutableStateFlow<List<DailyTrafficEntry>>(emptyList())
    val daily: StateFlow<List<DailyTrafficEntry>> = _daily.asStateFlow()

    private val _events = MutableStateFlow<List<ProxyEventEntry>>(emptyList())
    val events: StateFlow<List<ProxyEventEntry>> = _events.asStateFlow()

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun load(context: Context) {
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _daily.value = parseDaily(prefs.getString(KEY_DAILY_JSON, null))
            _events.value = parseEvents(prefs.getString(KEY_EVENTS_JSON, null))
        }
    }

    fun recordTrafficDelta(
        context: Context,
        deltaUp: Long,
        deltaDown: Long,
        isWifi: Boolean,
    ) {
        if (deltaUp <= 0L && deltaDown <= 0L) return
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = parseDaily(prefs.getString(KEY_DAILY_JSON, null)).toMutableList()
            val today = todayKey()
            val idx = current.indexOfFirst { it.date == today }
            val updated = if (idx >= 0) {
                val e = current[idx]
                if (isWifi) {
                    e.copy(wifiUp = e.wifiUp + deltaUp, wifiDown = e.wifiDown + deltaDown)
                } else {
                    e.copy(mobileUp = e.mobileUp + deltaUp, mobileDown = e.mobileDown + deltaDown)
                }
            } else {
                DailyTrafficEntry(
                    date = today,
                    wifiUp = if (isWifi) deltaUp else 0L,
                    wifiDown = if (isWifi) deltaDown else 0L,
                    mobileUp = if (!isWifi) deltaUp else 0L,
                    mobileDown = if (!isWifi) deltaDown else 0L,
                )
            }
            if (idx >= 0) current[idx] = updated else current.add(0, updated)
            val trimmed = current.sortedByDescending { it.date }.take(MAX_DAYS)
            prefs.edit { putString(KEY_DAILY_JSON, serializeDaily(trimmed)) }
            _daily.value = trimmed
        }
    }

    fun recordEvent(context: Context, category: String, message: String) {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) return
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = parseEvents(prefs.getString(KEY_EVENTS_JSON, null)).toMutableList()
            current.add(
                0,
                ProxyEventEntry(
                    timestampMs = System.currentTimeMillis(),
                    category = category,
                    message = cleanMsg,
                ),
            )
            val trimmed = current.take(MAX_EVENTS)
            prefs.edit { putString(KEY_EVENTS_JSON, serializeEvents(trimmed)) }
            _events.value = trimmed
        }
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                remove(KEY_DAILY_JSON)
                remove(KEY_EVENTS_JSON)
            }
            _daily.value = emptyList()
            _events.value = emptyList()
        }
    }

    fun todayTotalBytes(): Long {
        val today = todayKey()
        return _daily.value.firstOrNull { it.date == today }?.totalAll ?: 0L
    }

    fun weekTotalBytes(): Long = _daily.value.take(7).sumOf { it.totalAll }
    fun monthTotalBytes(): Long = _daily.value.take(30).sumOf { it.totalAll }

    private fun parseDaily(raw: String?): List<DailyTrafficEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val date = o.optString("date", "")
                    if (date.isBlank()) continue
                    add(
                        DailyTrafficEntry(
                            date = date,
                            wifiUp = o.optLong("wu", 0L),
                            wifiDown = o.optLong("wd", 0L),
                            mobileUp = o.optLong("mu", 0L),
                            mobileDown = o.optLong("md", 0L),
                        ),
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun serializeDaily(list: List<DailyTrafficEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("date", e.date)
                    put("wu", e.wifiUp)
                    put("wd", e.wifiDown)
                    put("mu", e.mobileUp)
                    put("md", e.mobileDown)
                },
            )
        }
        return arr.toString()
    }

    private fun parseEvents(raw: String?): List<ProxyEventEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ProxyEventEntry(
                            timestampMs = o.optLong("t", 0L),
                            category = o.optString("c", "info"),
                            message = o.optString("m", ""),
                        ),
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun serializeEvents(list: List<ProxyEventEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("t", e.timestampMs)
                    put("c", e.category)
                    put("m", e.message)
                },
            )
        }
        return arr.toString()
    }
}
