package com.f1ndle.tgwsproxy.news

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class NewsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _posts = MutableStateFlow<List<NewsPost>>(loadCachedPosts())
    val posts: StateFlow<List<NewsPost>> = _posts.asStateFlow()

    private val _latestPost = MutableStateFlow<NewsPost?>(_posts.value.firstOrNull())
    val latestPost: StateFlow<NewsPost?> = _latestPost.asStateFlow()

    private fun loadCachedPosts(): List<NewsPost> {
        val cached = prefs.getString(KEY_CACHED_NEWS_JSON, null)
        if (!cached.isNullOrBlank()) {
            val parsed = parseNewsJson(cached)
            if (parsed.isNotEmpty()) {
                return parsed
            }
        }
        return DEFAULT_POSTS
    }

    private fun parseNewsJson(jsonString: String): List<NewsPost> {
        return try {
            val root = JSONObject(jsonString)
            val array = root.optJSONArray("posts") ?: return emptyList()
            val list = mutableListOf<NewsPost>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optLong("id", System.currentTimeMillis() - i)
                val date = obj.optString("date", "")
                val author = obj.optString("author", "F1NDLE")
                val title = obj.optString("title", "")
                val text = obj.optString("text", "")
                val link = obj.optString("link", "").takeIf { it.isNotBlank() }

                if (text.isNotBlank() || title.isNotBlank()) {
                    list.add(
                        NewsPost(
                            id = id,
                            date = date,
                            author = author,
                            title = title,
                            text = text,
                            link = link,
                        )
                    )
                }
            }
            list
        } catch (e: Exception) {
            Log.d(TAG, "Failed to parse news JSON: ${e.message}")
            emptyList()
        }
    }

    suspend fun syncNews(): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = URL(NEWS_URL)
            if (url.protocol != "https" || url.host != NEWS_HOST) {
                return@withContext false
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "TGWSProxy/News")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                return@withContext false
            }

            val body = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_NEWS_BYTES) {
                        throw IOException("News payload exceeds size limit")
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
            conn.disconnect()

            val freshPosts = parseNewsJson(body)
            if (freshPosts.isNotEmpty()) {
                _posts.value = freshPosts
                _latestPost.value = freshPosts.firstOrNull()
                prefs.edit().putString(KEY_CACHED_NEWS_JSON, body).apply()
                Log.d(TAG, "Successfully synced ${freshPosts.size} news posts from server")
                return@withContext true
            }
            false
        } catch (e: Exception) {
            Log.d(TAG, "News sync skipped: ${e.message}")
            false
        }
    }

    companion object {
        private const val TAG = "NewsManager"
        private const val PREFS_NAME = "tgws_news_prefs"
        private const val KEY_CACHED_NEWS_JSON = "cached_news_json"
        private const val NEWS_HOST = "ota.f1ndle.biz"
        private const val NEWS_URL = "https://ota.f1ndle.biz/api/news.json"
        private const val MAX_NEWS_BYTES = 512 * 1024

        val DEFAULT_POSTS: List<NewsPost> = listOf(
            NewsPost(
                id = 1L,
                date = "31 октября 2026",
                author = "F1NDLE",
                title = "Добро пожаловать в TG WS Proxy",
                text = "Здесь будут публиковаться свежие новости проекта, важные анонсы и мысли автора.",
                link = "https://t.me/F1NDLE_cn",
            )
        )
    }
}
