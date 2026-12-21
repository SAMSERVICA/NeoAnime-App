package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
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
    val popular: List<AnimeItem>
)

object AnimeScraper {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var liveSources: List<String> = listOf(
        "https://gogoanimetv.at",
        "https://gogoanime.forum",
        "https://gogoanime4.org",
        "https://9anime.mov",
        "https://9animetv.asia",
        "https://gogoanime.by",
        "https://9anime.or.at",
        "https://aniwaves.org"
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

    private fun cleanTitleText(raw: String): String {
        var t = raw.replace(Regex("\\s+"), " ").trim()
        t = t.replace(Regex("\\s*Episode\\s+\\d+.*$", RegexOption.IGNORE_CASE), "").trim()
        // حذف تکرار عنوان در صورتی که سایت دو بار پشت سر هم نوشته باشد
        val words = t.split(" ")
        if (words.size >= 4 && words.size % 2 == 0) {
            val half = words.size / 2
            val firstHalf = words.take(half).joinToString(" ")
            val secondHalf = words.drop(half).joinToString(" ")
            if (firstHalf.equals(secondHalf, ignoreCase = true)) t = firstHalf
        }
        return t
    }

    private fun parseSiteCards(html: String, baseUrl: String): List<AnimeItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val root = doc.selectFirst(".listupd, .postbody .listupd, .film_list-wrap, .ani.items, main, #content") ?: doc
        val cards = root.select("article.bs, .flw-item, .film_list-wrap .item, .ani.items .item, .items li")
        val seen = HashSet<String>()
        val result = ArrayList<AnimeItem>()
        for (card in cards) {
            val img = card.selectFirst("img") ?: continue
            val a = card.selectFirst("a[href]") ?: continue
            val href = a.absUrl("href").trim()
            if (!href.startsWith("http") || seen.contains(href)) continue
            if (listOf("/genre", "/filter", "/page/", "/az-list", "/schedule", "/contact").any { href.lowercase().contains(it) }) continue

            val rawTitle = listOf(
                card.selectFirst("h2")?.text(),
                card.selectFirst("h3")?.text(),
                card.selectFirst(".film-name a")?.text(),
                card.selectFirst(".name a")?.text(),
                card.selectFirst("a.d-title")?.text(),
                img.attr("alt"),
                a.attr("title")
            ).firstOrNull { !it.isNullOrBlank() && it.trim().length >= 2 } ?: continue

            val title = cleanTitleText(rawTitle)
            if (title.length < 2) continue

            val poster = listOf(img.absUrl("data-src"), img.absUrl("data-lazy-src"), img.absUrl("src"))
                .firstOrNull { it.startsWith("http") && !it.startsWith("data:") } ?: continue
            val epBadge = card.selectFirst(".epx, .tick-eps, .ep")?.text()?.trim() ?: ""
            seen.add(href)
            result.add(AnimeItem(url = href, title = title, poster = poster, episodesCount = epBadge))
        }
        return result.take(36)
    }

    suspend fun fetchHomeCatalog(): HomeCatalog = withContext(Dispatchers.IO) {
        for (base in liveSources) {
            try {
                val cards = parseSiteCards(fetchText("$base/", "$base/"), base)
                if (cards.isNotEmpty()) {
                    val popCards = try {
                        parseSiteCards(fetchText("$base/anime/?order=popular", "$base/"), base).ifEmpty { cards.reversed() }
                    } catch (_: Exception) { cards.reversed() }
                    return@withContext HomeCatalog(
                        airing = cards.take(14),
                        seasonal = cards.drop(8).take(14).ifEmpty { cards },
                        popular = popCards.take(14)
                    )
                }
            } catch (_: Exception) {
            }
        }

        try {
            val gql = "query { airing: Page(page: 1, perPage: 14) { media(type: ANIME, status: RELEASING, sort: POPULARITY_DESC, isAdult: false) { id title { english romaji } coverImage { large } averageScore episodes seasonYear description(asHtml: false) } } }"
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(JSONObject().put("query", gql).toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", UA)
                .build()
            val body = http.newCall(req).execute().use { it.body?.string() ?: "{}" }
            val arr = JSONObject(body).optJSONObject("data")?.optJSONObject("airing")?.optJSONArray("media")
            val list = ArrayList<AnimeItem>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val tObj = o.optJSONObject("title")
                    val t = tObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" } ?: tObj?.optString("romaji") ?: "Anime"
                    val p = o.optJSONObject("coverImage")?.optString("large") ?: ""
                    list.add(AnimeItem("al://${o.optInt("id")}", t, p))
                }
            }
            if (list.isNotEmpty()) return@withContext HomeCatalog(list, list.reversed(), list)
        } catch (_: Exception) {
        }
        throw Exception("اتصال به سرورهای انیمه برقرار نشد. اینترنت یا لیست سایت‌ها را بررسی کنید.")
    }

    suspend fun searchAdvanced(
        query: String,
        genreName: String,
        status: String,
        type: String,
        orderBy: String
    ): List<AnimeItem> = withContext(Dispatchers.IO) {
        val qTrim = query.trim()
        val qEnc = URLEncoder.encode(qTrim, "UTF-8")

        val params = mutableListOf<String>()
        if (genreName.isNotBlank()) params.add("genre%5B%5D=${URLEncoder.encode(genreName.lowercase(), "UTF-8")}")
        if (status.isNotBlank()) params.add("status=$status")
        if (type.isNotBlank()) params.add("type=$type")
        if (orderBy.isNotBlank()) params.add("order=$orderBy")

        val paths = mutableListOf<String>()
        if (qTrim.isNotBlank()) {
            paths.add("/?s=$qEnc")
            paths.add("/filter?keyword=$qEnc")
            paths.add("/search?keyword=$qEnc")
        }
        if (params.isNotEmpty()) {
            paths.add("/anime/?${params.joinToString("&")}")
        }
        if (paths.isEmpty()) return@withContext fetchHomeCatalog().airing

        for (base in liveSources) {
            for (pat in paths) {
                try {
                    val cards = parseSiteCards(fetchText("$base$pat", "$base/"), base)
                    if (cards.isNotEmpty()) return@withContext cards
                } catch (_: Exception) {
                }
            }
        }
        emptyList()
    }

    private fun extractEpisodesFromDoc(doc: org.jsoup.nodes.Document, baseUrl: String): List<EpisodeItem> {
        // حذف سایدبار و فوتر تا هرگز لینک انیمه‌های دیگر وارد لیست قسمت‌ها نشود
        val cleanDoc = doc.clone()
        cleanDoc.select("aside, #sidebar, .sidebar, footer, header, nav, .related, .recommended").remove()

        val strictContainers = listOf(
            ".eplister ul li a",
            ".episodelist ul li a",
            "#episode_related li a",
            ".ep-list a",
            "#episodes a",
            "ul.episodes li a"
        )
        val byNumber = LinkedHashMap<String, EpisodeItem>()
        for (sel in strictContainers) {
            val els = cleanDoc.select(sel)
            if (els.isEmpty()) continue
            for (a in els) {
                val epUrl = a.absUrl("href").trim()
                if (!epUrl.startsWith("http")) continue
                val numRaw = a.selectFirst(".epl-num, .num, .ep-num")?.text()?.trim() ?: a.text().trim()
                val numMatch = Regex("\\d+(?:\\.\\d+)?").find(numRaw)?.value ?: continue
                val numVal = numMatch.toFloatOrNull() ?: continue
                if (numVal <= 0f || numVal > 2000f) continue
                val norm = if (numVal == numVal.toInt().toFloat()) numVal.toInt().toString() else numVal.toString()
                if (!byNumber.containsKey(norm)) {
                    byNumber[norm] = EpisodeItem(epUrl, norm, "")
                }
            }
            if (byNumber.isNotEmpty()) break
        }

        // اگر AJAX لازم بود، فقط در صورتی قبول کن که پاسخ یک تکه HTML باشد (نه صفحه کامل ریدایرکت‌شده)
        if (byNumber.size <= 1) {
            val dataId = cleanDoc.selectFirst("[data-id]")?.attr("data-id")
            if (!dataId.isNullOrBlank()) {
                val origin = Regex("^https?://[^/]+").find(baseUrl)?.value ?: ""
                for (ajaxUrl in listOf("$origin/ajax/episode/list/$dataId", "$origin/ajax/v2/episode/list/$dataId")) {
                    try {
                        val raw = fetchText(ajaxUrl, baseUrl)
                        if (raw.contains("<!DOCTYPE", ignoreCase = true) || raw.contains("<html", ignoreCase = true)) continue
                        val htmlPart = if (raw.trim().startsWith("{")) {
                            JSONObject(raw).optString("html", "")
                        } else raw
                        if (htmlPart.isBlank()) continue
                        val aDoc = Jsoup.parse(htmlPart, baseUrl)
                        for (a in aDoc.select("a[href]")) {
                            val epUrl = a.absUrl("href").trim()
                            if (!epUrl.startsWith("http")) continue
                            val numStr = a.attr("data-number").ifBlank { a.text() }
                            val numMatch = Regex("\\d+(?:\\.\\d+)?").find(numStr)?.value ?: continue
                            val numVal = numMatch.toFloatOrNull() ?: continue
                            if (numVal <= 0f || numVal > 2000f) continue
                            val norm = if (numVal == numVal.toInt().toFloat()) numVal.toInt().toString() else numVal.toString()
                            if (!byNumber.containsKey(norm)) byNumber[norm] = EpisodeItem(epUrl, norm, "")
                        }
                        if (byNumber.size > 1) break
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return byNumber.values.sortedBy { it.number.toFloatOrNull() ?: 9999f }
    }

    suspend fun getAnimeDetailWithEpisodes(item: AnimeItem): AnimeDetail = withContext(Dispatchers.IO) {
        val targetUrl = if (item.url.startsWith("http")) item.url else {
            val qEnc = URLEncoder.encode(item.title, "UTF-8")
            var found: String? = null
            for (base in liveSources) {
                try {
                    val cards = parseSiteCards(fetchText("$base/?s=$qEnc", "$base/"), base)
                    if (cards.isNotEmpty()) { found = cards.first().url; break }
                } catch (_: Exception) {}
            }
            found ?: item.url
        }

        var desc = item.synopsis
        var eps: List<EpisodeItem> = emptyList()
        if (targetUrl.startsWith("http")) {
            try {
                val html = fetchText(targetUrl, targetUrl)
                var doc = Jsoup.parse(html, targetUrl)
                eps = extractEpisodesFromDoc(doc, targetUrl)
                if (eps.size <= 1) {
                    val seriesLink = doc.selectFirst("a.series, .allc a[href], .breadcrumb a[href*=/anime/], .anime-info a[href]")?.absUrl("href")
                        ?: targetUrl.replace(Regex("-episode-\\d+/?$", RegexOption.IGNORE_CASE), "/")
                    if (seriesLink.isNotBlank() && seriesLink != targetUrl) {
                        try {
                            val sDoc = Jsoup.parse(fetchText(seriesLink, targetUrl), seriesLink)
                            val sEps = extractEpisodesFromDoc(sDoc, seriesLink)
                            if (sEps.size > eps.size) {
                                doc = sDoc
                                eps = sEps
                            }
                        } catch (_: Exception) {}
                    }
                }
                if (desc.isBlank()) {
                    desc = doc.selectFirst(".entry-content, .synp, .film-description, .desc")?.text()?.take(500) ?: ""
                }
                if (eps.isEmpty()) eps = listOf(EpisodeItem(targetUrl, "1", "پخش"))
            } catch (_: Exception) {
            }
        }
        AnimeDetail(
            url = targetUrl,
            title = cleanTitleText(item.title),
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
        try {
            val html = fetchText(epUrl, epUrl)
            direct = Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?").find(html)?.value
            val doc = Jsoup.parse(html, epUrl)
            val iframe = doc.selectFirst(".player-embed iframe, #pembed iframe, .video-content iframe, iframe[src]")
            val src = iframe?.absUrl("src")?.trim() ?: ""
            if (src.startsWith("http")) embedUrl = src
        } catch (_: Exception) {
        }
        Triple(direct, embedUrl, epUrl)
    }
}
