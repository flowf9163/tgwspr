package com.f1ndle.tgwsproxy.quotes

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

class QuotesManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var quotes: List<String> = loadQuotes()

    @Volatile
    private var lastQuoteTime: Long = 0L

    private fun loadQuotes(): List<String> {
        val cached = prefs.getString(KEY_CACHED_QUOTES, null)
        if (!cached.isNullOrBlank()) {
            try {
                val array = JSONArray(cached)
                val list = mutableListOf<String>()
                for (i in 0 until array.length()) {
                    val q = array.optString(i)
                    if (!q.isNullOrBlank()) {
                        list.add(q)
                    }
                }
                if (list.isNotEmpty()) {
                    return list
                }
            } catch (e: Exception) {
                Log.d(TAG, "Failed to parse cached quotes: ${e.message}")
            }
        }
        return DEFAULT_QUOTES
    }

    /**
     * Checks if a random quote should be displayed on a user interaction.
     * Uses a cooldown of 45 seconds and ~12% probability.
     */
    fun tryTriggerQuote(): String? {
        val now = System.currentTimeMillis()
        if (now - lastQuoteTime < COOLDOWN_MS) {
            return null
        }
        // ~12% chance
        if (Random.nextInt(100) >= 12) {
            return null
        }
        val currentQuotes = quotes.ifEmpty { DEFAULT_QUOTES }
        val quote = currentQuotes[Random.nextInt(currentQuotes.size)]
        lastQuoteTime = now
        return quote
    }

    /**
     * Fetches fresh quotes from https://ota.f1ndle.biz/api/quotes.json in the background.
     */
    suspend fun syncQuotes(): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = URL(QUOTES_URL)
            if (url.protocol != "https" || url.host != QUOTES_HOST) {
                return@withContext false
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "TGWSProxy/Quotes")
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
                    if (total > MAX_QUOTES_BYTES) {
                        throw IOException("Quotes payload exceeds size limit")
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
            conn.disconnect()

            val json = JSONObject(body)
            val jsonArray = json.optJSONArray("quotes") ?: return@withContext false
            val freshQuotes = mutableListOf<String>()
            for (i in 0 until jsonArray.length()) {
                val line = jsonArray.optString(i)
                if (!line.isNullOrBlank()) {
                    freshQuotes.add(line)
                }
            }

            if (freshQuotes.isNotEmpty()) {
                quotes = freshQuotes
                prefs.edit().putString(KEY_CACHED_QUOTES, jsonArray.toString()).apply()
                Log.d(TAG, "Successfully synced ${freshQuotes.size} quotes from server")
                return@withContext true
            }
            false
        } catch (e: Exception) {
            Log.d(TAG, "Quotes sync skipped: ${e.message}")
            false
        }
    }

    companion object {
        private const val TAG = "QuotesManager"
        private const val PREFS_NAME = "tgws_quotes_prefs"
        private const val KEY_CACHED_QUOTES = "cached_quotes"
        private const val QUOTES_HOST = "ota.f1ndle.biz"
        private const val QUOTES_URL = "https://ota.f1ndle.biz/api/quotes.json"
        private const val MAX_QUOTES_BYTES = 512 * 1024
        private const val COOLDOWN_MS = 45_000L

        val DEFAULT_QUOTES: List<String> = listOf(
            "Моя любовь мертва, но просыпается раз в квартал",
            "Чувствую себя злодеем, но она говорит: «Герой»",
            "Первый миллион\nЯ первый чемпион, и мне стянуло кожу ртом",
            "Но захотелось стучать выше этих многоэтажек",
            "Моя хуйня стала мамбл — так разбирай на цитаты",
            "Если прощу тебя сейчас, то не прощу себя потом",
            "В уродстве вижу красоту, в уродстве моя красота",
            "Мальборо красный в моём кармане — я ковбой",
            "Детка, оставь мне ножевой, я хочу умереть звездой",
            "Создал сок, не понят, будто бы я в «Восьмой миле»",
            "Даже если тебя нету, навряд ли я буду падать",
            "Мы делаем много, но, честно, я знаю, что буду непонят",
            "Она знает этот свэг — малыш-2010",
            "Ну кто же знал: не утонув, я попаду на этот остров",
            "Спи и плачь, прекрасный странник — утонуть не будет поздно",
        )
    }
}
