package com.animehlsplayer.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Парсер HLS-потоків для animeon.co та сумісних джерел.
 * 1) API-епізоди (якщо це сторінка тайтлу)
 * 2) Двоетапний HTML: iframe/player → .m3u8
 */
object StreamParser {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
    private const val REFERER = "https://v1.animeon.co/"

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // Гнучкий пошук будь-якого .m3u8
    private val M3U8_REGEX = Pattern.compile(
        """https?://[^\s\"'<>]+\.m3u8[^\s\"'<>]*""",
        Pattern.CASE_INSENSITIVE
    )

    // Специфічні домени плеєра
    private val MASTER_CLOUD_REGEX = Pattern.compile(
        """https?://(?:mochi|nya|ashdi|cdn|player)[a-z0-9.-]*animeon\.cloud[^\s\"'<>]*master\.m3u8[^\s\"'<>]*""",
        Pattern.CASE_INSENSITIVE
    )

    // iframe / embed / player src
    private val IFRAME_REGEX = Pattern.compile(
        """(?:src|data-src|href)=[\"'](https?://[^\"']+(?:mochi|nya|ashdi|player|animeon\.cloud|kodik|sibnet|allo|video)[^\"']*)[\"']""",
        Pattern.CASE_INSENSITIVE
    )

    private val PLAYER_URL_REGEX = Pattern.compile(
        """[\"'](https?://[^\"']*(?:/e/|/embed|/player|/video/)[^\"']*)[\"']""",
        Pattern.CASE_INSENSITIVE
    )

    data class Episode(
        val number: Int,
        val title: String = "Серія $number",
        /** Опційний прямий URL сторінки/плеєра для цієї серії */
        val pageUrl: String? = null
    )

    data class AnimeInfo(
        val id: String?,
        val slug: String?,
        val title: String?,
        val episodes: List<Episode>
    )

    fun isDirectM3u8(url: String): Boolean =
        url.contains(".m3u8", ignoreCase = true)

    /**
     * Головний метод: повертає пряме HLS-посилання.
     * [episodeNumber] — якщо відомий номер серії (для API-шляхів).
     */
    suspend fun extractHlsUrl(pageUrl: String, episodeNumber: Int? = null): String? =
        withContext(Dispatchers.IO) {
            try {
                if (isDirectM3u8(pageUrl)) return@withContext pageUrl

                // 1) AnimeOn API path
                val apiStream = tryAnimeOnApiStream(pageUrl, episodeNumber)
                if (!apiStream.isNullOrBlank()) return@withContext apiStream

                // 2) HTML + two-step
                val html = fetchText(pageUrl) ?: return@withContext null
                findM3u8InText(html)?.let { return@withContext it }

                val playerUrls = findPlayerUrls(html)
                for (playerUrl in playerUrls.take(5)) {
                    val playerHtml = fetchText(playerUrl) ?: continue
                    findM3u8InText(playerHtml)?.let { return@withContext it }
                }

                // 3) Іноді .m3u8 ховається в __NEXT_DATA__ JSON
                extractFromNextData(html)?.let { return@withContext it }

                null
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

    /**
     * Завантажує список серій зі сторінки / API animeon.
     */
    suspend fun loadEpisodes(pageUrl: String): AnimeInfo? = withContext(Dispatchers.IO) {
        try {
            val slug = extractAnimeSlug(pageUrl)
            if (slug != null) {
                val apiUrl = "https://v1.animeon.co/api/anime/$slug"
                val body = fetchText(apiUrl) ?: return@withContext null
                return@withContext parseAnimeOnApi(body, pageUrl)
            }

            // Fallback: HTML-цифри серій
            val html = fetchText(pageUrl) ?: return@withContext null
            val episodes = parseEpisodesFromHtml(html)
            AnimeInfo(id = null, slug = null, title = null, episodes = episodes)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun parseAnimeOnApi(json: String, pageUrl: String): AnimeInfo? {
        val root = JSONObject(json)
        val id = root.optString("id", null)
        val slug = root.optString("anime_url", null)
        val title = root.optString("title", null)
            ?: root.optJSONObject("material_data")?.optString("anime_title")

        val episodes = mutableListOf<Episode>()
        val selfHosted = root.optJSONObject("self_hosted")
        if (selfHosted != null && selfHosted.optBoolean("available", false)) {
            val arr = selfHosted.optJSONArray("episodes")
            if (arr != null) {
                val nums = mutableListOf<Int>()
                for (i in 0 until arr.length()) {
                    arr.optString(i).toIntOrNull()?.let { nums.add(it) }
                }
                nums.sorted().forEach { n ->
                    episodes.add(Episode(number = n, title = "Серія $n"))
                }
            }
        }

        if (episodes.isEmpty()) {
            val available = root.optInt("episodes_available", 0)
            if (available > 0) {
                for (n in 1..available) {
                    episodes.add(Episode(number = n))
                }
            }
        }

        // episode_screenshots keys as episode numbers
        if (episodes.isEmpty()) {
            val shots = root.optJSONObject("episode_screenshots")
            if (shots != null) {
                val keys = shots.keys().asSequence().mapNotNull { it.toIntOrNull() }.sorted()
                keys.forEach { n -> episodes.add(Episode(number = n)) }
            }
        }

        return AnimeInfo(id = id, slug = slug, title = title, episodes = episodes)
    }

    private suspend fun tryAnimeOnApiStream(pageUrl: String, episodeNumber: Int?): String? {
        val slug = extractAnimeSlug(pageUrl) ?: return null
        val animeJson = fetchText("https://v1.animeon.co/api/anime/$slug") ?: return null
        val root = try {
            JSONObject(animeJson)
        } catch (_: Exception) {
            return null
        }
        val animeId = root.optString("id", null) ?: return null
        val ep = episodeNumber ?: 1

        // Кандидати API (сайт змінюється — пробуємо кілька шляхів)
        val candidates = listOf(
            "https://v1.animeon.co/api/anime/$animeId/episode/$ep/stream",
            "https://v1.animeon.co/api/anime/$slug/episode/$ep/stream",
            "https://v1.animeon.co/api/anime/watching-now/$animeId/stream?episode=$ep",
            "https://v1.animeon.co/api/anime/$animeId/stream?episode=$ep",
            "https://v1.animeon.co/api/player/$animeId/$ep",
            "https://v1.animeon.co/api/self-hosted/$animeId/$ep"
        )

        for (url in candidates) {
            val body = fetchText(url) ?: continue
            findM3u8InText(body)?.let { return it }
            // JSON з полем url / link / stream / m3u8
            try {
                val j = JSONObject(body)
                listOf("url", "link", "stream", "m3u8", "hls", "src", "file")
                    .mapNotNull { key -> j.optString(key, null)?.takeIf { it.isNotBlank() } }
                    .firstOrNull { isDirectM3u8(it) }
                    ?.let { return it }
                // nested data
                val data = j.optJSONObject("data")
                if (data != null) {
                    listOf("url", "link", "stream", "m3u8", "hls")
                        .mapNotNull { key -> data.optString(key, null)?.takeIf { it.isNotBlank() } }
                        .firstOrNull { isDirectM3u8(it) }
                        ?.let { return it }
                }
            } catch (_: Exception) {
                // not json
            }
        }

        // Іноді stream лежить у HTML сторінки з ?episode=
        val pageWithEp = if (pageUrl.contains("?")) {
            "$pageUrl&episode=$ep"
        } else {
            "$pageUrl?episode=$ep"
        }
        val html = fetchText(pageWithEp) ?: fetchText(pageUrl)
        if (html != null) {
            findM3u8InText(html)?.let { return it }
            for (playerUrl in findPlayerUrls(html).take(5)) {
                val playerHtml = fetchText(playerUrl) ?: continue
                findM3u8InText(playerHtml)?.let { return it }
            }
            extractFromNextData(html)?.let { return it }
        }
        return null
    }

    private fun extractAnimeSlug(url: String): String? {
        val m = Pattern.compile(
            """animeon\.co/anime/([A-Za-z0-9_-]+)""",
            Pattern.CASE_INSENSITIVE
        ).matcher(url)
        return if (m.find()) m.group(1) else null
    }

    private fun findM3u8InText(text: String): String? {
        val cloud = MASTER_CLOUD_REGEX.matcher(text)
        if (cloud.find()) return cleanUrl(cloud.group())

        val m = M3U8_REGEX.matcher(text)
        val found = mutableListOf<String>()
        while (m.find()) {
            found.add(cleanUrl(m.group()))
        }
        // Prefer master.m3u8
        return found.firstOrNull { it.contains("master.m3u8", ignoreCase = true) }
            ?: found.firstOrNull()
    }

    private fun findPlayerUrls(html: String): List<String> {
        val urls = linkedSetOf<String>()
        val iframe = IFRAME_REGEX.matcher(html)
        while (iframe.find()) {
            urls.add(cleanUrl(iframe.group(1)))
        }
        val player = PLAYER_URL_REGEX.matcher(html)
        while (player.find()) {
            urls.add(cleanUrl(player.group(1)))
        }
        return urls.toList()
    }

    private fun extractFromNextData(html: String): String? {
        val start = html.indexOf("__NEXT_DATA__")
        if (start < 0) return null
        val jsonStart = html.indexOf('>', start)
        val jsonEnd = html.indexOf("</script>", jsonStart)
        if (jsonStart < 0 || jsonEnd < 0) return null
        val json = html.substring(jsonStart + 1, jsonEnd)
        return findM3u8InText(json)
    }

    private fun parseEpisodesFromHtml(html: String): List<Episode> {
        val episodes = linkedSetOf<Int>()
        // data-episode / episode-N / «Серия 12»
        val patterns = listOf(
            Pattern.compile("""data-episode=[\"']?(\d+)\"']?""", Pattern.CASE_INSENSITIVE),
            Pattern.compile("""episode[/=_-](\d+)""", Pattern.CASE_INSENSITIVE),
            Pattern.compile("""(?:Серія|Серия|Episode)\s*(\d+)""", Pattern.CASE_INSENSITIVE)
        )
        for (p in patterns) {
            val m = p.matcher(html)
            while (m.find()) {
                m.group(1)?.toIntOrNull()?.let { if (it in 1..500) episodes.add(it) }
            }
        }
        return episodes.sorted().map { Episode(number = it) }
    }

    private fun cleanUrl(raw: String): String =
        raw.trim()
            .replace("\\/", "/")
            .replace("\\u002F", "/")
            .trim('"', '\'', ' ', '\t', '\n', '\r', ',', ';')

    private fun fetchText(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Referer", REFERER)
                .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "uk-UA,uk;q=0.9,ru;q=0.8,en-US;q=0.7,en;q=0.6")
                .header("Origin", "https://v1.animeon.co")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
