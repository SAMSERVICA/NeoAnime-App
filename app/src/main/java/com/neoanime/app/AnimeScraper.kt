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
data class StreamSource(val streamUrl: String?, val subtitleUrl: String?, val embedFallback: String, val referer: String)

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

    private fun cleanTitle(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim()

    private fun normalizeSeriesUrl(rawUrl: String): String =
        rawUrl.replace(Regex("-episode-\\d+/?$", RegexOption.IGNORE_CASE), "/")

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

            val title = listOfNotNull(
                titleEl?.attr("data-jp"),
                titleEl?.attr("title"),
                titleEl?.text(),
                img.attr("alt"),
                a.attr("title")
            ).map { cleanTitle(it) }.firstOrNull { it.length >= 2 } ?: continue

            val poster = listOf(
                img.absUrl("data-src"),
                img.absUrl("data-lazy-src"),
                img.absUrl("src")
            ).firstOrNull { it.startsWith("http") && !it.startsWith("data:") } ?: continue

            seen.add(fullUrl)
            result.add(AnimeItem(fullUrl, title, poster))
        }
        return result.take(36)
    }

    suspend fun getHomeSilentFailover(): List<AnimeItem> = withContext(Dispatchers.IO) {
        val sources = liveSources
        if (sources.isEmpty()) throw Exception("منبعی در دسترس نیست")
        var lastErr: Exception? = null
        for (base in sources) {
            try {
                val html = fetchHtml("$base/", "$base/")
                val items = parseCards(html, base)
                if (items.isNotEmpty()) return@withContext items
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: Exception("بارگذاری ناموفق بود")
    }

    suspend fun searchAdvancedSilentFailover(
        query: String,
        genre: String = "",
        status: String = "",
        type: String = "",
        sort: String = ""
    ): List<AnimeItem> = withContext(Dispatchers.IO) {
        val sources = liveSources
        if (sources.isEmpty()) return@withContext emptyList()

        val qEnc = URLEncoder.encode(query.trim(), "UTF-8")
        val params = mutableListOf<String>()
        if (query.isNotBlank()) params.add("keyword=$qEnc")
        if (genre.isNotBlank()) params.add("genre=${URLEncoder.encode(genre, "UTF-8")}")
        if (status.isNotBlank()) params.add("status=${URLEncoder.encode(status, "UTF-8")}")
        if (type.isNotBlank()) params.add("type=${URLEncoder.encode(type, "UTF-8")}")
        if (sort.isNotBlank()) params.add("sort=${URLEncoder.encode(sort, "UTF-8")}")

        val filterQuery = params.joinToString("&")
        val patterns = mutableListOf<String>()
        if (filterQuery.isNotBlank()) {
            patterns.add("/filter?$filterQuery")
            patterns.add("/anime/?$filterQuery")
        }
        if (query.isNotBlank()) {
            patterns.add("/?s=$qEnc")
            patterns.add("/search?keyword=$qEnc")
        }
        if (genre.isNotBlank() && query.isBlank()) {
            patterns.add("/genres/${genre.lowercase()}/")
            patterns.add("/genre/${genre.lowercase()}/")
        }
        if (patterns.isEmpty()) return@withContext getHomeSilentFailover()

        for (base in sources) {
            for (pat in patterns) {
                try {
                    val html = fetchHtml("$base$pat", "$base/")
                    val items = parseCards(html, base)
                    if (items.isNotEmpty()) return@withContext items
                } catch (_: Exception) {
                }
            }
        }
        emptyList()
    }

    private fun extractEpisodesFromDoc(doc: org.jsoup.nodes.Document, baseUrl: String): List<EpisodeItem> {
        val selectors = listOf(
            ".eplister ul li a",
            ".episodelist ul li a",
            "#episode_related li a",
            ".ep-list a",
            "#episodes a",
            "ul.episodes li a",
            "a[href*=episode]",
            "a[href*=-ep-]"
        )
        val map = LinkedHashMap<String, EpisodeItem>()
        for (sel in selectors) {
            for (a in doc.select(sel)) {
                val epUrl = a.absUrl("href").trim()
                if (epUrl.isBlank() || !epUrl.startsWith("http") || map.containsKey(epUrl)) continue
                val numText = a.selectFirst(".epl-num, .num, .ep-num")?.text()?.trim() ?: a.text().trim()
                val match = Regex("\\d+(?:\\.\\d+)?").find(numText)?.value
                val num = match ?: "${map.size + 1}"
                val title = a.selectFirst(".epl-title, .name, .ep-title")?.text()?.trim() ?: ""
                map[epUrl] = EpisodeItem(epUrl, num, title)
            }
            if (map.size >= 2) break
        }

        if (map.size <= 1) {
            val dataId = doc.selectFirst("[data-id]")?.attr("data-id")
                ?: Regex("(?:anime_id|movie_id|data-id)\\s*[:=]\\s*['\"]?(\\d+)['\"]?").find(doc.html())?.groupValues?.get(1)
            if (!dataId.isNullOrBlank()) {
                val origin = Regex("^https?://[^/]+").find(baseUrl)?.value ?: ""
                val ajaxUrls = listOf(
                    "$origin/wp-admin/admin-ajax.php?action=episode_list&id=$dataId",
                    "$origin/ajax/episode/list/$dataId"
                )
                for (ajaxUrl in ajaxUrls) {
                    try {
                        val ajaxHtml = fetchHtml(ajaxUrl, baseUrl)
                        val ajaxDoc = Jsoup.parse(ajaxHtml, baseUrl)
                        for (a in ajaxDoc.select("a[href]")) {
                            val epUrl = a.absUrl("href").trim()
                            if (epUrl.isBlank() || map.containsKey(epUrl)) continue
                            val num = Regex("\\d+").find(a.text())?.value ?: "${map.size + 1}"
                            map[epUrl] = EpisodeItem(epUrl, num, a.text().trim())
                        }
                        if (map.size > 1) break
                    } catch (_: Exception) {
                    }
                }
            }
        }

        return map.values.sortedBy { it.number.toFloatOrNull() ?: 9999f }
    }

    suspend fun getDetails(animeUrl: String): AnimeDetail = withContext(Dispatchers.IO) {
        val html = fetchHtml(animeUrl, animeUrl)
        var doc = Jsoup.parse(html, animeUrl)
        var eps = extractEpisodesFromDoc(doc, animeUrl)

        if (eps.size <= 1) {
            val seriesLink = doc.selectFirst("a.series, .breadcrumb a[href*=/anime/], .anime-info a[href]")?.absUrl("href")
                ?: normalizeSeriesUrl(animeUrl)
            if (seriesLink.isNotBlank() && seriesLink != animeUrl) {
                try {
                    val sHtml = fetchHtml(seriesLink, animeUrl)
                    val sDoc = Jsoup.parse(sHtml, seriesLink)
                    val sEps = extractEpisodesFromDoc(sDoc, seriesLink)
                    if (sEps.size > eps.size) {
                        doc = sDoc
                        eps = sEps
                    }
                } catch (_: Exception) {
                }
            }
        }

        val title = cleanTitle(doc.selectFirst("h1.entry-title, .film-name, h1.title, h1")?.text() ?: "Anime")
        val desc = doc.selectFirst(".entry-content, .synp, .film-description, .desc, .synopsis")?.text()?.take(650) ?: ""
        val img = doc.selectFirst(".thumb img, .film-poster img, .thumbook img, .poster img")
        val poster = img?.let {
            listOf(it.absUrl("data-src"), it.absUrl("src")).firstOrNull { u -> u.startsWith("http") }
        } ?: ""

        val finalEps = if (eps.isEmpty()) listOf(EpisodeItem(animeUrl, "1", "پخش")) else eps
        AnimeDetail(animeUrl, title, poster, desc, finalEps)
    }

    suspend fun resolveStream(epUrl: String): StreamSource = withContext(Dispatchers.IO) {
        var embedUrl = epUrl
        var directStream: String? = null
        var subUrl: String? = null
        try {
            val html = fetchHtml(epUrl, epUrl)
            val doc = Jsoup.parse(html, epUrl)
            val iframe = doc.selectFirst(".player-embed iframe, #pembed iframe, .video-content iframe, iframe[src]")
            val src = iframe?.absUrl("src")?.trim() ?: ""
            if (src.startsWith("http")) embedUrl = src

            directStream = Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?").find(html)?.value
            subUrl = Regex("https?://[^\"'\\s<>]+\\.(?:vtt|srt)(?:\\?[^\"'\\s<>]*)?").find(html)?.value

            if (directStream == null && embedUrl.startsWith("http")) {
                val eHtml = fetchHtml(embedUrl, epUrl)
                directStream = Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?").find(eHtml)?.value
                if (subUrl == null) {
                    subUrl = Regex("https?://[^\"'\\s<>]+\\.(?:vtt|srt)(?:\\?[^\"'\\s<>]*)?").find(eHtml)?.value
                }
            }
        } catch (_: Exception) {
        }
        StreamSource(directStream, subUrl, embedUrl, epUrl)
    }
}
