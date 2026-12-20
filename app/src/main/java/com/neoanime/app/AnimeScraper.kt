package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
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

    private fun postAniList(payload: JSONObject): JSONObject {
        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("AniList HTTP ${resp.code}")
            return JSONObject(resp.body?.string() ?: "{}")
        }
    }

    private fun parseAniListArray(arr: JSONArray?): List<AnimeItem> {
        if (arr == null) return emptyList()
        val list = ArrayList<AnimeItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optInt("id", 0)
            val tObj = o.optJSONObject("title")
            val title = tObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
                ?: tObj?.optString("romaji")?.takeIf { it.isNotBlank() && it != "null" }
                ?: "Anime"
            val poster = o.optJSONObject("coverImage")?.optString("large") ?: ""
            val avg = o.optInt("averageScore", 0)
            val score = if (avg > 0) String.format("%.1f", avg / 10.0) else ""
            val eps = o.optInt("episodes", 0).let { if (it > 0) "$it" else "?" }
            val yr = o.optInt("seasonYear", 0).let { if (it > 0) "$it" else "" }
            val st = o.optString("status", "")
            val syn = o.optString("description", "").replace(Regex("<[^>]+>"), "").take(600)
            list.add(
                AnimeItem(
                    url = "al://$id/${URLEncoder.encode(title, "UTF-8")}",
                    title = title,
                    poster = poster,
                    score = score,
                    episodesCount = eps,
                    year = yr,
                    status = st,
                    synopsis = syn
                )
            )
        }
        return list
    }

    private fun parseJikanArray(jsonStr: String): List<AnimeItem> {
        val arr = JSONObject(jsonStr).optJSONArray("data") ?: return emptyList()
        val list = ArrayList<AnimeItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optInt("mal_id", 0)
            val title = o.optString("title_english").takeIf { it.isNotBlank() && it != "null" }
                ?: o.optString("title", "Anime")
            val poster = o.optJSONObject("images")?.optJSONObject("jpg")?.optString("large_image_url")
                ?: o.optJSONObject("images")?.optJSONObject("jpg")?.optString("image_url")
                ?: ""
            val scoreVal = o.optDouble("score", 0.0)
            val score = if (scoreVal > 0) String.format("%.1f", scoreVal) else ""
            val eps = o.optInt("episodes", 0).let { if (it > 0) "$it" else "?" }
            val yr = o.optInt("year", 0).let { if (it > 0) "$it" else "" }
            val syn = o.optString("synopsis", "").take(600)
            list.add(
                AnimeItem(
                    url = "mal://$id/${URLEncoder.encode(title, "UTF-8")}",
                    title = title,
                    poster = poster,
                    score = score,
                    episodesCount = eps,
                    year = yr,
                    synopsis = syn
                )
            )
        }
        return list
    }

    private fun parseSiteCards(html: String, baseUrl: String): List<AnimeItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val root = doc.selectFirst(".listupd, .film_list-wrap, .ani.items, main, #content") ?: doc
        val cards = root.select("article.bs, .flw-item, .film_list-wrap .item, .ani.items .item, .items li")
        val seen = HashSet<String>()
        val result = ArrayList<AnimeItem>()
        for (card in cards) {
            val img = card.selectFirst("img") ?: continue
            val titleEl = card.selectFirst("a.d-title, .film-name a, .name a, .tt, .film-name, .name, .title, h2 a, h3 a")
            val a = (if (titleEl != null && titleEl.tagName() == "a") titleEl else null) ?: card.selectFirst("a[href]") ?: continue
            val href = a.absUrl("href").trim()
            if (!href.startsWith("http") || seen.contains(href)) continue
            val title = (titleEl?.text() ?: img.attr("alt")).replace(Regex("\\s+"), " ").trim()
            if (title.length < 2) continue
            val poster = listOf(img.absUrl("data-src"), img.absUrl("data-lazy-src"), img.absUrl("src"))
                .firstOrNull { it.startsWith("http") && !it.startsWith("data:") } ?: continue
            seen.add(href)
            result.add(AnimeItem(url = href, title = title, poster = poster))
        }
        return result.take(24)
    }

    suspend fun fetchHomeCatalog(): HomeCatalog = withContext(Dispatchers.IO) {
        // لایه ۱: AniList GraphQL
        try {
            val gql = "query { airing: Page(page: 1, perPage: 14) { media(type: ANIME, status: RELEASING, sort: POPULARITY_DESC, isAdult: false) { id title { english romaji } coverImage { large } averageScore episodes seasonYear status description(asHtml: false) } } seasonal: Page(page: 1, perPage: 14) { media(type: ANIME, sort: TRENDING_DESC, isAdult: false) { id title { english romaji } coverImage { large } averageScore episodes seasonYear status description(asHtml: false) } } popular: Page(page: 1, perPage: 14) { media(type: ANIME, sort: SCORE_DESC, isAdult: false) { id title { english romaji } coverImage { large } averageScore episodes seasonYear status description(asHtml: false) } } }"
            val data = postAniList(JSONObject().put("query", gql)).optJSONObject("data")
            val airing = parseAniListArray(data?.optJSONObject("airing")?.optJSONArray("media"))
            val seasonal = parseAniListArray(data?.optJSONObject("seasonal")?.optJSONArray("media"))
            val popular = parseAniListArray(data?.optJSONObject("popular")?.optJSONArray("media"))
            if (airing.isNotEmpty() || seasonal.isNotEmpty() || popular.isNotEmpty()) {
                return@withContext HomeCatalog(airing, seasonal, popular)
            }
        } catch (_: Exception) {
        }

        // لایه ۲: Jikan تک‌درخواست
        try {
            val list = parseJikanArray(fetchText("https://api.jikan.moe/v4/top/anime?limit=24"))
            if (list.isNotEmpty()) {
                return@withContext HomeCatalog(
                    airing = list.take(12),
                    seasonal = list.drop(6).take(12).ifEmpty { list },
                    popular = list.reversed().take(12)
                )
            }
        } catch (_: Exception) {
        }

        // لایه ۳: سایت‌های منبع
        for (base in liveSources) {
            try {
                val cards = parseSiteCards(fetchText("$base/", "$base/"), base)
                if (cards.isNotEmpty()) {
                    return@withContext HomeCatalog(
                        airing = cards.take(12),
                        seasonal = cards.drop(6).take(12).ifEmpty { cards },
                        popular = cards.reversed().take(12)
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
        minScore: String,
        year: String,
        orderBy: String
    ): List<AnimeItem> = withContext(Dispatchers.IO) {
        try {
            val vars = JSONObject()
            val varDefs = mutableListOf<String>()
            val mediaArgs = mutableListOf("type: ANIME", "isAdult: false")
            if (query.isNotBlank()) {
                varDefs.add("\$search: String")
                mediaArgs.add("search: \$search")
                vars.put("search", query.trim())
            }
            if (genreName.isNotBlank()) {
                varDefs.add("\$genre: String")
                mediaArgs.add("genre: \$genre")
                vars.put("genre", genreName)
            }
            if (status.isNotBlank()) mediaArgs.add("status: $status")
            if (type.isNotBlank()) mediaArgs.add("format: $type")
            if (minScore.isNotBlank()) {
                val s = (minScore.toIntOrNull() ?: 0) * 10
                if (s > 0) mediaArgs.add("averageScore_greater: $s")
            }
            if (year.isNotBlank()) {
                year.toIntOrNull()?.let { mediaArgs.add("seasonYear: $it") }
            }
            val sortEnum = when (orderBy) {
                "score" -> "SCORE_DESC"
                "start_date" -> "START_DATE_DESC"
                "favorites" -> "FAVOURITES_DESC"
                else -> "POPULARITY_DESC"
            }
            mediaArgs.add("sort: $sortEnum")

            val header = if (varDefs.isEmpty()) "query" else "query(${varDefs.joinToString(", ")})"
            val gql = "$header { Page(page: 1, perPage: 24) { media(${mediaArgs.joinToString(", ")}) { id title { english romaji } coverImage { large } averageScore episodes seasonYear status description(asHtml: false) } } }"
            val data = postAniList(JSONObject().put("query", gql).put("variables", vars)).optJSONObject("data")
            return@withContext parseAniListArray(data?.optJSONObject("Page")?.optJSONArray("media"))
        } catch (_: Exception) {
        }

        if (query.isNotBlank()) {
            try {
                val qEnc = URLEncoder.encode(query.trim(), "UTF-8")
                val jRes = parseJikanArray(fetchText("https://api.jikan.moe/v4/anime?q=$qEnc&limit=20&sfw=true"))
                if (jRes.isNotEmpty()) return@withContext jRes
            } catch (_: Exception) {
            }
        }
        emptyList()
    }

    private fun extractEpisodesFromDoc(doc: org.jsoup.nodes.Document, baseUrl: String): List<EpisodeItem> {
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
            val els = doc.select(sel)
            if (els.isEmpty()) continue
            for (a in els) {
                val epUrl = a.absUrl("href").trim()
                if (!epUrl.startsWith("http")) continue
                val numRaw = a.selectFirst(".epl-num, .num, .ep-num")?.text()?.trim() ?: a.text().trim()
                val numMatch = Regex("\\d+(?:\\.\\d+)?").find(numRaw)?.value ?: continue
                val norm = numMatch.toFloatOrNull()?.let { f ->
                    if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()
                } ?: numMatch
                if (!byNumber.containsKey(norm)) {
                    byNumber[norm] = EpisodeItem(epUrl, norm, "")
                }
            }
            if (byNumber.isNotEmpty()) break
        }
        return byNumber.values.sortedBy { it.number.toFloatOrNull() ?: 9999f }
    }

    private fun findBestSourceAnimeUrl(title: String): String? {
        val cleanQuery = title.replace(Regex("[^a-zA-Z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        val qEnc = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchPaths = listOf("/?s=$qEnc", "/filter?keyword=$qEnc", "/search?keyword=$qEnc")

        for (base in liveSources) {
            for (pat in searchPaths) {
                try {
                    val html = fetchText("$base$pat", "$base/")
                    val doc = Jsoup.parse(html, base)
                    val root = doc.selectFirst(".listupd, .film_list-wrap, .ani.items, main") ?: doc
                    val links = root.select("article.bs a[href], .flw-item a[href], .film-name a[href], .item a[href]")
                    for (a in links) {
                        val href = a.absUrl("href").trim()
                        if (!href.startsWith("http")) continue
                        if (listOf("/genre", "/filter", "/page/", "/az-list").any { href.lowercase().contains(it) }) continue
                        return href
                    }
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    suspend fun getAnimeDetailWithEpisodes(item: AnimeItem): AnimeDetail = withContext(Dispatchers.IO) {
        val sourceUrl = if (item.url.startsWith("http")) item.url else findBestSourceAnimeUrl(item.title)
        var eps: List<EpisodeItem> = emptyList()
        if (!sourceUrl.isNullOrBlank()) {
            try {
                val html = fetchText(sourceUrl, sourceUrl)
                val doc = Jsoup.parse(html, sourceUrl)
                eps = extractEpisodesFromDoc(doc, sourceUrl)
                if (eps.isEmpty()) {
                    val seriesUrl = sourceUrl.replace(Regex("-episode-\\d+/?$", RegexOption.IGNORE_CASE), "/")
                    if (seriesUrl != sourceUrl) {
                        val sHtml = fetchText(seriesUrl, sourceUrl)
                        eps = extractEpisodesFromDoc(Jsoup.parse(sHtml, seriesUrl), seriesUrl)
                    }
                }
                if (eps.isEmpty()) {
                    eps = listOf(EpisodeItem(sourceUrl, "1", "پخش"))
                }
            } catch (_: Exception) {
            }
        }
        AnimeDetail(
            url = item.url,
            title = item.title,
            poster = item.poster,
            description = item.synopsis.ifBlank { "برای تماشا روی شماره قسمت مورد نظر بزنید." },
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
