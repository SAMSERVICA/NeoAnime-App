package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AnimeItem(val url: String, val title: String, val poster: String)
data class EpisodeItem(val url: String, val number: String, val title: String)
data class AnimeDetail(
    val url: String,
    val title: String,
    val poster: String,
    val description: String,
    val episodes: List<EpisodeItem>
)
data class WatchTarget(val embedUrl: String, val referer: String)

object AnimeScraper {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var liveSources: List<String> = emptyList()

    fun updateSources(newSources: List<String>) {
        liveSources = newSources.map { it.trim().trimEnd('/') }.filter { it.startsWith("http") }
    }

    private val skipParts = listOf("/az-list", "/filter", "/genre/", "/tag/", "/page/", "/schedule", "/contact", "/dmca", "/browser")
    private val badTitleRegex = Regex("^\\s*\\d+\\s*(TV|OVA|ONA|Movie|Special|Sub|Dub|Ep|Eps)?\\s*$", RegexOption.IGNORE_CASE)

    private fun fetchHtml(url: String, referer: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    private fun cleanTitle(raw: String): String {
        val t = raw.replace(Regex("\\s+"), " ").trim()
        val parts = t.split(" ")
        if (parts.size >= 2 && parts.size % 2 == 0) {
            val half = parts.size / 2
            val first = parts.subList(0, half).joinToString(" ")
            val second = parts.subList(half, parts.size).joinToString(" ")
            if (first.equals(second, ignoreCase = true)) return first
        }
        return t
    }

    private fun parseCards(html: String, baseUrl: String): List<AnimeItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val root = doc.selectFirst(".listupd, .postbody, .film_list-wrap, .ani.items, main, #content") ?: doc
        val cards = root.select("article.bs, .flw-item, .film_list-wrap .item, .ani.items .item, .listupd .bs, .items li")
        val seen = HashSet<String>()
        val result = ArrayList<AnimeItem>()

        for (card in cards) {
            val img = card.selectFirst("img") ?: continue
            val titleEl = card.selectFirst("a.d-title, .film-name a, .name a, .tt, .film-name, .name, .title, h2 a, h3 a, h2, h3")
            val a = (if (titleEl != null && titleEl.tagName() == "a") titleEl else null) ?: card.selectFirst("a[href]") ?: continue

            val fullUrl = a.absUrl("href").trim()
            if (fullUrl.isBlank() || seen.contains(fullUrl)) continue
            if (skipParts.any { fullUrl.lowercase().contains(it) }) continue

            val candidates = listOfNotNull(
                titleEl?.attr("data-jp"),
                titleEl?.attr("title"),
                titleEl?.text(),
                img.attr("alt"),
                img.attr("title"),
                a.attr("title")
            )
            val title = candidates
                .map { cleanTitle(it) }
                .firstOrNull { it.length >= 2 && !badTitleRegex.matches(it) }
                ?: continue

            val poster = listOf(
                img.absUrl("data-src"),
                img.absUrl("data-lazy-src"),
                img.absUrl("src")
            ).firstOrNull { it.startsWith("http") && !it.startsWith("data:") } ?: continue

            seen.add(fullUrl)
            result.add(AnimeItem(fullUrl, title, poster))
        }
        return result.take(30)
    }

    suspend fun getHome(sourceIndex: Int): List<AnimeItem> = withContext(Dispatchers.IO) {
        val sources = liveSources
        if (sources.isEmpty()) throw Exception("هیچ سروری در پنل تنظیم نشده است")
        val safeIdx = sourceIndex.coerceIn(0, sources.lastIndex)
        val order = listOf(safeIdx) + sources.indices.filter { it != safeIdx }
        var lastErr: Exception? = null
        for (idx in order) {
            try {
                val base = sources[idx]
                val html = fetchHtml("$base/", "$base/")
                val items = parseCards(html, base)
                if (items.isNotEmpty()) return@withContext items
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: Exception("بارگذاری لیست ناموفق بود")
    }

    suspend fun search(query: String, sourceIndex: Int): List<AnimeItem> = withContext(Dispatchers.IO) {
        val sources = liveSources
        if (sources.isEmpty()) return@withContext emptyList()
        val safeIdx = sourceIndex.coerceIn(0, sources.lastIndex)
        val qEnc = URLEncoder.encode(query.trim(), "UTF-8")
        val qWords = Regex("[a-zA-Z0-9]+").findAll(query.lowercase()).map { it.value }.filter { it.length >= 2 }.toList()
        val patterns = listOf("/?s=$qEnc", "/filter?keyword=$qEnc", "/browser?keyword=$qEnc", "/search?keyword=$qEnc")
        val order = listOf(safeIdx) + sources.indices.filter { it != safeIdx }

        var fallback: List<AnimeItem>? = null
        for (idx in order) {
            val base = sources[idx]
            for (pat in patterns) {
                try {
                    val html = fetchHtml("$base$pat", "$base/")
                    val items = parseCards(html, base)
                    if (items.isNotEmpty()) {
                        val matched = if (qWords.isEmpty()) items else items.filter { itm ->
                            qWords.any { w -> itm.title.lowercase().contains(w) }
                        }
                        if (matched.isNotEmpty()) return@withContext matched
                        if (fallback == null) fallback = items
                    }
                } catch (_: Exception) {
                }
            }
        }
        return@withContext fallback ?: emptyList()
    }

    suspend fun getDetails(animeUrl: String): AnimeDetail = withContext(Dispatchers.IO) {
        val html = fetchHtml(animeUrl, animeUrl)
        val doc = Jsoup.parse(html, animeUrl)

        val title = cleanTitle(doc.selectFirst("h1.entry-title, .film-name, h1.title, h1")?.text() ?: "Anime")
        val desc = doc.selectFirst(".entry-content, .synp, .film-description, .desc, .synopsis")?.text()?.take(600) ?: ""
        val img = doc.selectFirst(".thumb img, .film-poster img, .thumbook img, .poster img")
        val poster = if (img != null) {
            listOf(img.absUrl("data-src"), img.absUrl("src")).firstOrNull { it.startsWith("http") } ?: ""
        } else ""

        val eps = ArrayList<EpisodeItem>()
        val seen = HashSet<String>()
        for (a in doc.select(".eplister ul li a, .episodelist ul li a, .ep-list a, #episodes a, ul.episodes li a")) {
            val epUrl = a.absUrl("href").trim()
            if (epUrl.isBlank() || seen.contains(epUrl)) continue
            seen.add(epUrl)
            val num = a.selectFirst(".epl-num, .num")?.text()?.trim() ?: a.text().trim()
            val subTitle = a.selectFirst(".epl-title, .name")?.text()?.trim() ?: ""
            eps.add(EpisodeItem(epUrl, num.ifBlank { "${eps.size + 1}" }, subTitle))
        }
        if (eps.isEmpty()) {
            eps.add(EpisodeItem(animeUrl, "1", "پخش"))
        }

        AnimeDetail(animeUrl, title, poster, desc, eps)
    }

    suspend fun getWatchTarget(epUrl: String): WatchTarget = withContext(Dispatchers.IO) {
        var embedUrl = epUrl
        try {
            val html = fetchHtml(epUrl, epUrl)
            val doc = Jsoup.parse(html, epUrl)
            val iframe = doc.selectFirst(".player-embed iframe, #pembed iframe, .video-content iframe, iframe[src]")
            val src = iframe?.absUrl("src")?.trim() ?: ""
            if (src.startsWith("http")) {
                embedUrl = src
            }
        } catch (_: Exception) {
        }
        WatchTarget(embedUrl, epUrl)
    }
}
