package com.animehlsplayer.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Парсер HLS-потоків з сторінок animeon.co / mochi.animeon.cloud
 */
object StreamParser {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // Основний regex з ТЗ
    private val MASTER_M3U8_REGEX = Pattern.compile(
        """https://mochi\.animeon\.cloud/e/[A-Za-z0-9_-]+/master\.m3u8""",
        Pattern.CASE_INSENSITIVE
    )

    // Додаткові патерни на випадок варіацій
    private val FALLBACK_PATTERNS = listOf(
        Pattern.compile("""https?://[^\"'\s]+master\.m3u8""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""https?://[^\"'\s]+\.m3u8""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""[\"'](https?://[^\"']+master\.m3u8)[\"']""", Pattern.CASE_INSENSITIVE)
    )

    /**
     * Виконує HTTP GET на [pageUrl] і шукає пряме посилання на master.m3u8
     * @return URL потоку або null, якщо не знайдено
     */
    suspend fun extractHlsUrl(pageUrl: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(pageUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "uk-UA,uk;q=0.9,en-US;q=0.8,en;q=0.7")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null

                // Спочатку шукаємо точний патерн з ТЗ
                val matcher = MASTER_M3U8_REGEX.matcher(body)
                if (matcher.find()) {
                    return@withContext matcher.group()
                }

                // Fallback
                for (pattern in FALLBACK_PATTERNS) {
                    val m = pattern.matcher(body)
                    if (m.find()) {
                        val found = m.group(1) ?: m.group()
                        if (found.contains(".m3u8", ignoreCase = true)) {
                            return@withContext found
                        }
                    }
                }
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Перевіряє, чи рядок вже є готовим .m3u8 посиланням
     */
    fun isDirectM3u8(url: String): Boolean {
        return url.contains(".m3u8", ignoreCase = true)
    }
}
