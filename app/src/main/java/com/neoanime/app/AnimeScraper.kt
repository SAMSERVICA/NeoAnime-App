package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
    val synopsis: String = "",
    val malId: Int = 0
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

    private fun fetchText(url: String, referer: String? = null): String {
        val b = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9")
        if (!referer.isNullOrBlank()) b.header("Referer", referer)
        http.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    private fun parseJikanList(jsonStr: String): List<AnimeItem> {
        val arr = JSONObject(jsonStr).optJSONArray("data") ?: return emptyList()
        val list = ArrayList<AnimeItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val malId = o.optInt("mal_id", 0)
            val title = o.optString("title_english").takeIf { it.isNotBlank() && it != "null" }
                ?: o.optString("title", "Anime")
            val poster = o.optJSONObject("images")?.optJSONObject("jpg")?.optString("large_image_url")
                ?: o.optJSONObject("images")?.optJSONObject("jpg")?.optString("image_url")
                ?: ""
            val scoreVal = o.optDouble("score", 0.0)
            val score = if (scoreVal > 0) String.format("%.1f", scoreVal) else ""
            val eps = o.optInt("episodes", 0).let { if (it > 0) "$it" else "?" }
            val yr = o.optInt("year", 0).let { if (it > 0) "$it" else "" }
            val st = o.optString("status", "")
            val syn = o.optString("synopsis", "").take(600)
            list.add(
                AnimeItem(
                    url = "mal://$malId/${URLEncoder.encode(title, "UTF-8")}",
                    title = title,
                    poster = poster,
                    score = score,
                    episodesCount = eps,
                    year = yr,
                    status = st,
                    synopsis = syn,
                    malId = malId
                )
            )
        }
        return list
    }

    suspend fun fetchHomeCatalog(): HomeCatalog = withContext(Dispatchers.IO) {
        val airing = try {
            parseJikanList(fetchText("https://api.jikan.moe/v4/top/anime?filter=airing&limit=14"))
        } catch (_: Exception) { emptyList() }
        val seasonal = try {
            parseJikanList(fetchText("https://api.jikan.moe/v4/seasons/now?limit=14"))
        } catch (_: Exception) { emptyList() }
        val popular = try {
            parseJikanList(fetchText("https://api.jikan.moe/v4/top/anime?filter=bypopularity&limit=14"))
        } catch (_: Exception) { emptyList() }
        HomeCatalog(airing, seasonal, popular)
    }

    suspend fun searchJikanAdvanced(
        query: String,
        genreId: String,
        status: String,
        type: String,
        minScore: String,
        rating: String,
        year: String,
        orderBy: String
    ): List<AnimeItem> = withContext(Dispatchers.IO) {
        val params = mutableListOf("limit=24", "sfw=true")
        if (query.isNotBlank()) params.add("q=${URLEncoder.encode(query.trim(), "UTF-8")}")
        if (genreId.isNotBlank()) params.add("genres=$genreId")
        if (status.isNotBlank()) params.add("status=$status")
        if (type.isNotBlank()) params.add("type=$type")
        if (minScore.isNotBlank()) params.add("min_score=$minScore")
        if (rating.isNotBlank()) params.add("rating=$rating")
        if (year.isNotBlank()) {
            params.add("start_date=$year-01-01")
            params.add("end_date=$year-12-31")
        }
        if (orderBy.isNotBlank()) {
            params.add("order_by=$orderBy")
            params.add("sort=desc")
        }
        val url = "https://api.jikan.moe/v4/anime?${params.joinToString("&")}"
        parseJikanList(fetchText(url))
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
        val sources = liveSources
        if (sources.isEmpty()) return null
        val cleanQuery = title.replace(Regex("[^a-zA-Z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        val qEnc = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchPaths = listOf("/?s=$qEnc", "/filter?keyword=$qEnc", "/search?keyword=$qEnc")

        for (base in sources) {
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

    suspend fun getEmbedUrl(epUrl: String): Pair<String, String> = withContext(Dispatchers.IO) {
        try {
            val html = fetchText(epUrl, epUrl)
            val doc = Jsoup.parse(html, epUrl)
            val iframe = doc.selectFirst(".player-embed iframe, #pembed iframe, .video-content iframe, iframe[src]")
            val src = iframe?.absUrl("src")?.trim() ?: ""
            if (src.startsWith("http")) return@withContext (src to epUrl)
        } catch (_: Exception) {
        }
        epUrl to epUrl
    }
}
