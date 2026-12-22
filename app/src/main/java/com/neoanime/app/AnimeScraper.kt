package com.neoanime.app

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AnimeItem(
    val url: String,
    val title: String,
    val poster: String,
    val score: String = "",
    val episodesCount: String = "",
    val year: String = "",
    val status: String = "",
    val synopsis: String = ""
)

data class EpisodeItem(val url: String, val number: String, val title: String)

data class AnimeDetail(
    val url: String,
    val title: String,
    val poster: String,
    val description: String,
    val score: String,
    val year: String,
    val episodes: List<EpisodeItem>
)

data class HomeCatalog(
    val airing: List<AnimeItem>,
    val seasonal: List<AnimeItem>,
    val popular: List<AnimeItem>,
    val classics: List<AnimeItem>
)

object AnimeScraper {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var liveSources: List<String> = listOf(
        "https://gogoanimetv.at",
        "https://9anime.net.za"
    )

    fun updateSources(newSources: List<String>) {
        val clean = newSources.map { it.trim().trimEnd('/') }.filter { it.startsWith("http") }
        if (clean.isNotEmpty()) liveSources = clean
    }

    private fun fetchText(url: String, referer: String? = null): String {
        val b = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9")
        if (!referer.isNullOrBlank()) b.header("Referer", referer)
        http.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    private fun resolveDirectVideoUrl(candidateUrl: String, referer: String): String? {
        return try {
            val req = Request.Builder()
                .url(candidateUrl)
                .header("User-Agent", UA)
                .header("Referer", referer)
                .header("Range", "bytes=0-1")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ct = (resp.header("Content-Type") ?: "").lowercase()
                val finalUrl = resp.request.url.toString()
                if (ct.contains("video/") || ct.contains("mpegurl") || ct.contains("octet-stream") ||
                    finalUrl.lowercase().contains(".mp4") || finalUrl.lowercase().contains(".m3u8")
                ) {
                    finalUrl
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanTitleText(raw: String): String {
        var t = raw.replace(Regex("\\s+"), " ").trim()
        t = t.replace(Regex("\\s*Episode\\s+\\d+.*$", RegexOption.IGNORE_CASE), "").trim()
        val words = t.split(" ")
        if (words.size >= 4 && words.size % 2 == 0) {
            val half = words.size / 2
            val firstHalf = words.take(half).joinToString(" ")
            val secondHalf = words.drop(half).joinToString(" ")
            if (firstHalf.equals(secondHalf, ignoreCase = true)) t = firstHalf
        }
        return t
    }

    private fun toSeriesUrl(rawUrl: String): String {
        val m = Regex("^(https?://[^/]+)/([^/]+)-episode-\\d+(?:\\.\\d+)?/?.*$", RegexOption.IGNORE_CASE).find(rawUrl.trim())
        if (m != null) {
            val origin = m.groupValues[1]
            val slug = m.groupValues[2].trimEnd('-')
            return "$origin/anime/$slug/"
        }
        return rawUrl.trim()
    }

    private fun extractSeriesSlug(seriesUrl: String): String? {
        val m = Regex("/anime/([^/?#]+)", RegexOption.IGNORE_CASE).find(seriesUrl)
        return m?.groupValues?.get(1)?.trimEnd('/')?.lowercase()
    }

    private fun parseSiteCards(html: String, baseUrl: String): List<AnimeItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val root = doc.selectFirst(".listupd, .postbody .listupd, .film_list-wrap, main, #content") ?: doc
        val cards = root.select("article.bs, .bsx, .flw-item")
        val seen = HashSet<String>()
        val result = ArrayList<AnimeItem>()
        val skipParts = listOf(
            "/genre", "/filter", "/page/", "/az-list", "/schedule", "/bookmark",
            "/random", "/wp-content/", "/wp-includes/", "/wp-json/", "/themes/",
            "/assets/", ".woff", ".css", ".js"
        )
        for (card in cards) {
            val img = card.selectFirst("img") ?: continue
            val a = card.selectFirst("a[href*=/anime/], a[href*=-episode-], a[href]") ?: continue
            val rawHref = a.absUrl("href").trim()
            if (!rawHref.startsWith("http")) continue
            val lowHref = rawHref.lowercase()
            if (skipParts.any { lowHref.contains(it) }) continue

            val seriesHref = toSeriesUrl(rawHref)
            if (seen.contains(seriesHref)) continue

            val rawTitle = listOf(
                card.selectFirst(".film-name a")?.text(),
                card.selectFirst(".film-name")?.text(),
                card.selectFirst("h2")?.text(),
                card.selectFirst("h3")?.text(),
                card.selectFirst(".tt")?.ownText(),
                card.selectFirst("a.dynamic-name")?.text(),
                a.attr("title"),
                img.attr("alt")
            ).firstOrNull { !it.isNullOrBlank() && it.trim().length >= 2 } ?: continue

            val title = cleanTitleText(rawTitle)
            if (title.length < 2) continue

            val poster = listOf(img.absUrl("data-src"), img.absUrl("data-lazy-src"), img.absUrl("src"))
                .firstOrNull { it.startsWith("http") && !it.startsWith("data:") } ?: continue
            val epBadge = card.selectFirst(".epx, .ep, .tick-eps, .tick-sub")?.text()?.trim() ?: ""
            seen.add(seriesHref)
            result.add(AnimeItem(url = seriesHref, title = title, poster = poster, episodesCount = epBadge))
        }
        return result.take(30)
    }

    suspend fun fetchHomeCatalog(): HomeCatalog = withContext(Dispatchers.IO) {
        for (base in liveSources) {
            try {
                val ongoing = try {
                    parseSiteCards(fetchText("$base/anime/?status=ongoing&order=update", "$base/"), base)
                } catch (_: Exception) { emptyList() }
                val updated = try {
                    parseSiteCards(fetchText("$base/anime/?order=update", "$base/"), base)
                } catch (_: Exception) { ongoing }
                val popular = try {
                    parseSiteCards(fetchText("$base/anime/?order=popular", "$base/"), base)
                } catch (_: Exception) { ongoing.reversed() }
                val classics = try {
                    parseSiteCards(fetchText("$base/anime/?status=completed&order=popular&page=3", "$base/"), base)
                } catch (_: Exception) { popular.reversed() }

                val baseList = ongoing
                    .ifEmpty { updated }
                    .ifEmpty { parseSiteCards(fetchText("$base/", "$base/"), base) }
                if (baseList.isNotEmpty()) {
                    return@withContext HomeCatalog(
                        airing = baseList.take(15),
                        seasonal = updated.ifEmpty { baseList.drop(5).ifEmpty { baseList } }.take(15),
                        popular = popular.ifEmpty { baseList.reversed() }.take(15),
                        classics = classics.ifEmpty { popular.reversed() }.take(15)
                    )
                }
            } catch (_: Exception) {
            }
        }
        throw Exception("اتصال به سرور انیمه‌ها برقرار نشد. اینترنت خود را بررسی کنید.")
    }

    suspend fun searchAdvanced(
        query: String,
        genreName: String,
        status: String,
        type: String,
        orderBy: String,
        page: Int = 1
    ): List<AnimeItem> = withContext(Dispatchers.IO) {
        val qTrim = query.trim()
        val qEnc = URLEncoder.encode(qTrim, "UTF-8")
        val hasFilters = genreName.isNotBlank() || status.isNotBlank() || type.isNotBlank() || orderBy.isNotBlank()

        if (!hasFilters && qTrim.isBlank() && page <= 1) {
            return@withContext fetchHomeCatalog().airing
        }

        if (qTrim.isNotBlank() && genreName.isBlank() && status.isBlank() && type.isBlank()) {
            val found = LinkedHashMap<String, AnimeItem>()
            for (base in liveSources) {
                try {
                    val path = if (page <= 1) "/?s=$qEnc" else "/page/$page/?s=$qEnc"
                    val cards = parseSiteCards(fetchText("$base$path", "$base/"), base)
                    cards.forEach { c ->
                        val k = c.title.lowercase().replace(Regex("[^a-z0-9]"), "")
                        if (!found.containsKey(k)) found[k] = c
                    }
                    if (found.size >= 12) break
                } catch (_: Exception) {
                }
            }
            val list = found.values.toList()
            return@withContext if (orderBy == "oldest") list.reversed() else list
        }

        val statusVal = status.trim().lowercase()
        val typeVal = type.trim().lowercase()
        val genreVal = genreName.trim().lowercase()
        val isOldest = orderBy == "oldest"
        val effectiveOrder = when {
            isOldest -> "latest"
            orderBy.isBlank() -> "update"
            else -> orderBy.trim().lowercase()
        }

        val baseParams = mutableListOf<String>()
        if (genreVal.isNotBlank()) baseParams.add("genre%5B%5D=${URLEncoder.encode(genreVal, "UTF-8")}")
        baseParams.add("status=${URLEncoder.encode(statusVal, "UTF-8")}")
        baseParams.add("type=${URLEncoder.encode(typeVal, "UTF-8")}")
        baseParams.add("order=${URLEncoder.encode(effectiveOrder, "UTF-8")}")
        val queryStr = baseParams.joinToString("&")

        val primaryBase = liveSources.firstOrNull { it.contains("gogoanimetv", true) } ?: liveSources.first()

        try {
            val targetPg = if (isOldest) (10 + page) else page
            val url = if (targetPg <= 1) "$primaryBase/anime/?$queryStr" else "$primaryBase/anime/?page=$targetPg&$queryStr"
            var cards = parseSiteCards(fetchText(url, "$primaryBase/"), primaryBase)
            if (isOldest && cards.isEmpty() && page == 1) {
                for (pg in listOf(6, 3, 1)) {
                    try {
                        val fallbackUrl = if (pg == 1) "$primaryBase/anime/?$queryStr" else "$primaryBase/anime/?page=$pg&$queryStr"
                        val c = parseSiteCards(fetchText(fallbackUrl, "$primaryBase/"), primaryBase)
                        if (c.isNotEmpty()) {
                            cards = c
                            break
                        }
                    } catch (_: Exception) {}
                }
            }
            if (isOldest) cards = cards.reversed()

            if (cards.isNotEmpty()) {
                val filtered = if (qTrim.isNotBlank()) {
                    cards.filter { it.title.contains(qTrim, ignoreCase = true) }
                } else cards
                if (filtered.isNotEmpty()) return@withContext filtered
            }
        } catch (_: Exception) {
        }

        if (qTrim.isNotBlank()) {
            try {
                val path = if (page <= 1) "/?s=$qEnc" else "/page/$page/?s=$qEnc"
                val cards = parseSiteCards(fetchText("$primaryBase$path", "$primaryBase/"), primaryBase)
                if (cards.isNotEmpty()) return@withContext if (isOldest) cards.reversed() else cards
            } catch (_: Exception) {
            }
        }

        emptyList()
    }

    private fun extractEpisodesFromSeriesDoc(doc: org.jsoup.nodes.Document, seriesUrl: String): List<EpisodeItem> {
        val cleanDoc = doc.clone()
        cleanDoc.select("aside, #sidebar, .sidebar, footer, header, nav, .related, .recommended").remove()

        val slug = extractSeriesSlug(seriesUrl)
        val byNumber = LinkedHashMap<String, EpisodeItem>()

        if (!slug.isNullOrBlank()) {
            val epRegex = Regex("/${Regex.escape(slug)}-episode-(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
            for (a in cleanDoc.select("a[href]")) {
                val epUrl = a.absUrl("href").trim()
                val m = epRegex.find(epUrl) ?: continue
                val numVal = m.groupValues[1].toFloatOrNull() ?: continue
                if (numVal <= 0f || numVal > 2000f) continue
                val norm = if (numVal == numVal.toInt().toFloat()) numVal.toInt().toString() else numVal.toString()
                if (!byNumber.containsKey(norm)) {
                    byNumber[norm] = EpisodeItem(epUrl, norm, "")
                }
            }
        }

        if (byNumber.isEmpty()) {
            for (a in cleanDoc.select(".eplister ul li a, .episodelist ul li a, .ss-list a, .ep-item")) {
                val epUrl = a.absUrl("href").trim()
                if (!epUrl.startsWith("http")) continue
                val m = Regex("-episode-(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).find(epUrl)
                    ?: Regex("\\d+(?:\\.\\d+)?").find(a.attr("data-number").ifBlank { a.selectFirst(".epl-num")?.text() ?: a.text() })
                    ?: continue
                val numVal = m.groupValues.last().toFloatOrNull() ?: continue
                if (numVal <= 0f || numVal > 2000f) continue
                val norm = if (numVal == numVal.toInt().toFloat()) numVal.toInt().toString() else numVal.toString()
                if (!byNumber.containsKey(norm)) {
                    byNumber[norm] = EpisodeItem(epUrl, norm, "")
                }
            }
        }

        return byNumber.values.sortedBy { it.number.toFloatOrNull() ?: 9999f }
    }

    suspend fun getAnimeDetailWithEpisodes(item: AnimeItem): AnimeDetail = withContext(Dispatchers.IO) {
        val seriesUrl = toSeriesUrl(item.url)
        var desc = item.synopsis
        var eps: List<EpisodeItem> = emptyList()
        var finalTitle = cleanTitleText(item.title)

        if (seriesUrl.startsWith("http")) {
            try {
                val html = fetchText(seriesUrl, seriesUrl)
                val doc = Jsoup.parse(html, seriesUrl)
                eps = extractEpisodesFromSeriesDoc(doc, seriesUrl)
                doc.selectFirst("h1.entry-title, .infox h1, h2.film-name, h1")?.text()?.takeIf { it.isNotBlank() }?.let {
                    finalTitle = cleanTitleText(it)
                }
                if (desc.isBlank()) {
                    desc = doc.selectFirst(".entry-content, .synp .entry-content, .synp, .film-description .text, .film-description")?.text()?.take(500) ?: ""
                }
            } catch (_: Exception) {
            }
        }

        if (eps.isEmpty() && item.url.startsWith("http")) {
            eps = listOf(EpisodeItem(item.url, "1", "پخش"))
        }

        AnimeDetail(
            url = seriesUrl,
            title = finalTitle,
            poster = item.poster,
            description = desc.ifBlank { "برای تماشا روی شماره قسمت مورد نظر بزنید." },
            score = item.score,
            year = item.year,
            episodes = eps
        )
    }

    suspend fun getEmbedAndDirectHints(epUrl: String): Triple<String?, String, String> = withContext(Dispatchers.IO) {
        var direct: String? = null
        var embedUrl = epUrl
        var bestReferer = epUrl

        try {
            val html = fetchText(epUrl, epUrl)
            direct = Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?").find(html)?.value
            val doc = Jsoup.parse(html, epUrl)

            val iframe = doc.selectFirst(".player-embed iframe, #pembed iframe, .video-content iframe, iframe[src], iframe[data-src]")
            val src = iframe?.absUrl("src")?.ifBlank { iframe.absUrl("data-src") }?.trim() ?: ""
            if (src.startsWith("http")) embedUrl = src

            if (embedUrl == epUrl) {
                val dv = doc.selectFirst("[data-video], [data-embed]")
                val dvVal = (dv?.attr("data-video")?.ifBlank { dv.attr("data-embed") } ?: "").trim()
                if (dvVal.startsWith("http")) {
                    embedUrl = dvVal
                } else if (dvVal.startsWith("//")) {
                    embedUrl = "https:$dvVal"
                }
            }

            if (embedUrl == epUrl) {
                for (el in doc.select("option[value], [data-embed], [data-video]")) {
                    val v = (el.attr("value").ifBlank { el.attr("data-embed") }.ifBlank { el.attr("data-video") }).trim()
                    if (v.length < 24) continue
                    try {
                        val dec = String(Base64.decode(v, Base64.DEFAULT), Charsets.UTF_8)
                        val found = Regex("https?://[^\"'\\s<>]+").find(dec)?.value
                        if (!found.isNullOrBlank() && (dec.contains("iframe", true) || found.contains("embed", true) || found.contains("play", true))) {
                            embedUrl = found
                            break
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            if (direct.isNullOrBlank() && embedUrl.startsWith("http") && embedUrl != epUrl) {
                if (embedUrl.contains("/play/")) {
                    val streamCandidate = embedUrl.replace("/play/", "/stream/")
                    val resolved = resolveDirectVideoUrl(streamCandidate, embedUrl)
                    if (!resolved.isNullOrBlank()) {
                        direct = resolved
                        bestReferer = embedUrl
                    }
                }
                if (direct.isNullOrBlank()) {
                    val embHtml = fetchText(embedUrl, epUrl)
                    val directInEmbed = Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?").find(embHtml)?.value
                    if (!directInEmbed.isNullOrBlank()) {
                        direct = directInEmbed
                        bestReferer = embedUrl
                    } else {
                        val streamUrl = Regex("https?://[^\"'\\s<>]+/stream/[^\"'\\s<>]+").find(embHtml)?.value
                        if (!streamUrl.isNullOrBlank()) {
                            val resolved = resolveDirectVideoUrl(streamUrl, embedUrl)
                            if (!resolved.isNullOrBlank()) {
                                direct = resolved
                                bestReferer = embedUrl
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        Triple(direct, embedUrl, bestReferer)
    }
}
