package com.f1ndle.tgwsproxy

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ServerNotice(
    val id: Long,
    val text: String,
    val updatedAt: String = "",
)

class NoticeManager(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _notice = MutableStateFlow<ServerNotice?>(null)
    val notice: StateFlow<ServerNotice?> = _notice.asStateFlow()

    private val _remoteCfIps = MutableStateFlow<List<String>>(emptyList())
    val remoteCfIps: StateFlow<List<String>> = _remoteCfIps.asStateFlow()

    suspend fun syncNotice() = withContext(Dispatchers.IO) {
        try {
            val body = httpGet(NOTICE_URL) ?: return@withContext
            val obj = JSONObject(body)
            val active = obj.optBoolean("active", false)
            val id = obj.optLong("id", 0L)
            val text = obj.optString("text", "").trim()
            val updatedAt = obj.optString("updated_at", "")
            val dismissedId = prefs.getLong(KEY_DISMISSED_ID, 0L)
            if (active && text.isNotEmpty() && id > dismissedId) {
                _notice.value = ServerNotice(id = id, text = text, updatedAt = updatedAt)
            } else {
                _notice.value = null
            }
        } catch (_: Throwable) {
        }
    }

    suspend fun syncRemoteCfIps() = withContext(Dispatchers.IO) {
        try {
            val body = httpGet(CF_IPS_URL) ?: return@withContext
            val ips = body.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .distinct()
                .toList()
            if (ips.isNotEmpty()) {
                _remoteCfIps.value = ips
            }
        } catch (_: Throwable) {
        }
    }

    fun dismissCurrent() {
        val current = _notice.value ?: return
        prefs.edit { putLong(KEY_DISMISSED_ID, current.id) }
        _notice.value = null
    }

    private fun httpGet(rawUrl: String): String? {
        val url = URL(rawUrl)
        if (url.protocol != "https" || url.host != OTA_HOST) return null
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 7_000
            readTimeout = 7_000
            instanceFollowRedirects = false
            requestMethod = "GET"
            setRequestProperty("User-Agent", "TGWSProxy/3.10")
        }
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val PREFS_NAME = "tgws_notice_prefs"
        private const val KEY_DISMISSED_ID = "dismissed_notice_id"
        private const val OTA_HOST = "ota.f1ndle.biz"
        private const val NOTICE_URL = "https://ota.f1ndle.biz/api/notice.json"
        private const val CF_IPS_URL = "https://ota.f1ndle.biz/api/cf-ips.txt"
    }
}
