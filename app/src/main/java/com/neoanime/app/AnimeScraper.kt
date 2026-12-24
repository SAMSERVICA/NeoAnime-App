package com.neoanime.app

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val fastHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private const val ALLANIME_API = "https://api.allanime.day/api"
    private const val ALLANIME_REF = "https://allmanga.to"

    @Volatile
    var lastResolvedSubUrl: String? = null

    @Volatile
    private var liveSources: List<String> = listOf(
        "https://gogoanimetv.at",
        "https://9anime.net.za",
        "https://gotaku.to"
    )

    private fun allAnimeGql(query: String, variables: org.json.JSONObject): org.json.JSONObject? {
        return try {
            val qEnc = URLEncoder.encode(query, "UTF-8")
            val vEnc = URLEncoder.encode(variables.toString(), "UTF-8")
            val url = "$ALLANIME_API?variables=$vEnc&query=$qEnc"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", ALLANIME_REF)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                org.json.JSONObject(resp.body?.string() ?: "{}")
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeAllAnimeUrl(enc: String): String {
        if (!enc.startsWith("--")) return enc
        val hex = enc.substring(2)
        val sb = StringBuilder()
        var i = 0
        while (i + 1 < hex.length) {
            val v = hex.substring(i, i + 2).toIntOrNull(16) ?: break
            sb.append((v xor 0x38).toChar())
            i += 2
        }
        return sb.toString()
    }

    private fun searchAllAnime(query: String, page: Int = 1, limit: Int = 24, sortBy: String = ""): List<AnimeItem> {
        val gql = "query(\$search: SearchInput \$limit: Int \$page: Int \$translationType: VaildTranslationTypeEnumType \$countryOrigin: VaildCountryOriginEnumType) { shows(search: \$search limit: \$limit page: \$page translationType: \$translationType countryOrigin: \$countryOrigin) { edges { _id name englishName thumbnail availableEpisodes score season } } }"
        val searchObj = org.json.JSONObject()
            .put("allowAdult", false)
            .put("allowUnknown", false)
        if (query.isNotBlank()) searchObj.put("query", query.trim())
        if (sortBy.isNotBlank()) searchObj.put("sortBy", sortBy)
        val vars = org.json.JSONObject()
            .put("search", searchObj)
            .put("limit", limit)
            .put("page", page.coerceAtLeast(1))
            .put("translationType", "sub")
            .put("countryOrigin", "ALL")
        val root = allAnimeGql(gql, vars) ?: return emptyList()
        val edges = root.optJSONObject("data")?.optJSONObject("shows")?.optJSONArray("edges") ?: return emptyList()
        val out = ArrayList<AnimeItem>()
        for (i in 0 until edges.length()) {
            val o = edges.optJSONObject(i) ?: continue
            val id = o.optString("_id", "").trim()
            if (id.isBlank()) continue
            val name = o.optString("englishName", "").takeIf { it.isNotBlank() && it != "null" }
                ?: o.optString("name", "").trim()
            if (name.isBlank()) continue
            var thumb = o.optString("thumbnail", "").trim()
            if (thumb.startsWith("//")) thumb = "https:$thumb"
            if (!thumb.startsWith("http")) continue
            val epsSub = o.optJSONObject("availableEpisodes")?.optInt("sub", 0) ?: 0
            val year = o.optJSONObject("season")?.optInt("year", 0)?.takeIf { it > 1950 }?.toString() ?: ""
            val score = o.optDouble("score", 0.0).takeIf { !it.isNaN() && it > 0.0 }?.toString() ?: ""
            out.add(
                AnimeItem(
                    url = "allanime://$id",
                    title = name,
                    poster = thumb,
                    score = score,
                    episodesCount = if (epsSub > 0) "EP $epsSub" else "",
                    year = year
                )
            )
        }
        return out
    }

    private fun getAllAnimeDetail(showId: String, fallback: AnimeItem): AnimeDetail {
        val gql = "query(\$showId: String!) { show(_id: \$showId) { _id name englishName thumbnail description score season availableEpisodesDetail } }"
        val root = allAnimeGql(gql, org.json.JSONObject().put("showId", showId))
        val s = root?.optJSONObject("data")?.optJSONObject("show")
        val title = s?.optString("englishName", "")?.takeIf { it.isNotBlank() && it != "null" }
            ?: s?.optString("name", "")?.takeIf { it.isNotBlank() }
            ?: fallback.title
        val desc = s?.optString("description", "")?.replace(Regex("<[^>]+>"), "")?.trim()?.take(500)
            ?: fallback.synopsis
        val epsArr = s?.optJSONObject("availableEpisodesDetail")?.optJSONArray("sub")
        val eps = ArrayList<EpisodeItem>()
        if (epsArr != null) {
            for (i in 0 until epsArr.length()) {
                val epNum = epsArr.optString(i, "").trim()
                if (epNum.isNotBlank()) {
                    eps.add(EpisodeItem("allanime-ep://$showId/$epNum", epNum, ""))
                }
            }
        }
        val sortedEps = eps.sortedBy { it.number.toFloatOrNull() ?: 9999f }
        return AnimeDetail(
            url = "allanime://$showId",
            title = title,
            poster = fallback.poster,
            description = desc.ifBlank { "برای تماشا روی شماره قسمت مورد نظر بزنید." },
            score = fallback.score,
            year = fallback.year,
            episodes = sortedEps
        )
    }

    private fun resolveAllAnimeEpisode(epUri: String): Triple<String?, String, String> {
        lastResolvedSubUrl = null
        val parts = epUri.removePrefix("allanime-ep://").split("/", limit = 2)
        if (parts.size < 2) return Triple(null, epUri, ALLANIME_REF)
        val showId = parts[0]
        val epNum = parts[1]
        val gql = "query(\$showId: String!, \$translationType: VaildTranslationTypeEnumType!, \$episodeString: String!) { episode(showId: \$showId translationType: \$translationType episodeString: \$episodeString) { episodeString sourceUrls } }"
        val vars = org.json.JSONObject()
            .put("showId", showId)
            .put("translationType", "sub")
            .put("episodeString", epNum)
        val root = allAnimeGql(gql, vars) ?: return Triple(null, epUri, ALLANIME_REF)
        val srcs = root.optJSONObject("data")?.optJSONObject("episode")?.optJSONArray("sourceUrls")
            ?: return Triple(null, epUri, ALLANIME_REF)

        var fallbackEmbed: String? = null
        for (i in 0 until srcs.length()) {
            val item = srcs.optJSONObject(i) ?: continue
            val rawUrl = item.optString("sourceUrl", "").trim()
            if (rawUrl.isBlank()) continue
            val decoded = decodeAllAnimeUrl(rawUrl)
            if (decoded.startsWith("/apivtwo/clock")) {
                val jsonUrl = "https://allanime.day" + decoded.replace("/clock?", "/clock.json?").replace(Regex("/clock$"), "/clock.json")
                try {
                    val body = fetchText(jsonUrl, ALLANIME_REF)
                    val obj = org.json.JSONObject(body)
                    val links = obj.optJSONArray("links") ?: continue
                    for (j in 0 until links.length()) {
                        val lk = links.optJSONObject(j) ?: continue
                        val streamUrl = lk.optString("link", "").trim()
                        if (!streamUrl.startsWith("http")) continue
                        val subs = lk.optJSONArray("subtitles")
                        if (subs != null) {
                            for (k in 0 until subs.length()) {
                                val so = subs.optJSONObject(k) ?: continue
                                val lang = so.optString("lang", "").lowercase()
                                val su = so.optString("src", "").trim()
                                if (su.startsWith("http") && (lang.contains("en") || lang.isBlank() || lang.contains("fa"))) {
                                    lastResolvedSubUrl = su
                                    break
                                }
                            }
                        }
                        if (streamUrl.contains(".m3u8", true) || streamUrl.contains(".mp4", true) || lk.optBoolean("hls", false) || lk.optBoolean("mp4", false)) {
                            return Triple(streamUrl, streamUrl, ALLANIME_REF)
                        }
                        if (fallbackEmbed == null) fallbackEmbed = streamUrl
                    }
                } catch (_: Exception) {
                }
            } else if (decoded.startsWith("http")) {
                if (decoded.contains(".m3u8", true) || decoded.contains(".mp4", true)) {
                    return Triple(decoded, decoded, ALLANIME_REF)
                }
                if (fallbackEmbed == null) fallbackEmbed = decoded
            }
        }
        return Triple(null, fallbackEmbed ?: epUri, ALLANIME_REF)
    }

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

    private fun fetchTextFast(url: String, referer: String? = null): String {
        val b = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9")
        if (!referer.isNullOrBlank()) b.header("Referer", referer)
        fastHttp.newCall(b.build()).execute().use { resp ->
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
        val m = Regex("/(?:anime|category|watch|series)/([^/?#]+)", RegexOption.IGNORE_CASE).find(seriesUrl)
        return m?.groupValues?.get(1)?.trimEnd('/')?.lowercase()
    }

    private fun mergeInterleaved(lists: List<List<AnimeItem>>, limit: Int = 60): List<AnimeItem> {
        val seenKeys = HashSet<String>()
        val seenUrls = HashSet<String>()
        val out = ArrayList<AnimeItem>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxLen) {
            for (lst in lists) {
                if (idx >= lst.size) continue
                val item = lst[idx]
                val tk = normKey(item.title)
                if (item.url in seenUrls || (tk.isNotBlank() && tk in seenKeys)) continue
                seenUrls.add(item.url)
                if (tk.isNotBlank()) seenKeys.add(tk)
                out.add(item)
                if (out.size >= limit) return out
            }
        }
        return out
    }

    private fun parseSiteCards(html: String, baseUrl: String): List<AnimeItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val root = doc.selectFirst(".listupd, .postbody .listupd, .film_list-wrap, .last_episodes, .anime_list_body, main, #content") ?: doc
        val cards = root.select("article.bs, .bsx, .flw-item, ul.items li, .last_episodes li, .anime_list_body li, .list_anime li, .anime-card")
        val seen = HashSet<String>()
        val result = ArrayList<AnimeItem>()
        val skipParts = listOf(
            "/genre", "/filter", "/page/", "/az-list", "/schedule", "/bookmark",
            "/random", "/wp-content/", "/wp-includes/", "/wp-json/", "/themes/",
            "/assets/", ".woff", ".css", ".js", "javascript:", "#"
        )
        for (card in cards) {
            val img = card.selectFirst("img") ?: continue
            val a = card.selectFirst("a[href*=/anime/], a[href*=/category/], a[href*=/watch/], a[href*=-episode-], a[href]") ?: continue
            val rawHref = a.absUrl("href").trim()
            if (!rawHref.startsWith("http")) continue
            val lowHref = rawHref.lowercase()
            if (skipParts.any { lowHref.contains(it) }) continue

            val seriesHref = toSeriesUrl(rawHref)
            if (seen.contains(seriesHref)) continue

            val rawTitle = listOf(
                card.selectFirst(".film-name a")?.text(),
                card.selectFirst(".film-name")?.text(),
                card.selectFirst("p.name a")?.text(),
                card.selectFirst("p.name")?.text(),
                card.selectFirst("h2")?.text(),
                card.selectFirst("h3")?.text(),
                card.selectFirst(".tt")?.ownText(),
                card.selectFirst("a.dynamic-name")?.text(),
                a.attr("title"),
                img.attr("alt")
            ).firstOrNull { !it.isNullOrBlank() && it.trim().length >= 2 } ?: continue

            val title = cleanTitleText(rawTitle)
            if (title.length < 2) continue

            val poster = listOf(
                img.absUrl("data-src"),
                img.absUrl("data-lazy-src"),
                img.absUrl("data-original"),
                img.absUrl("src")
            ).firstOrNull { it.startsWith("http") && !it.startsWith("data:") } ?: continue
            val epBadge = card.selectFirst(".epx, .ep, .episode, .tick-eps, .tick-sub")?.text()?.trim() ?: ""
            seen.add(seriesHref)
            result.add(AnimeItem(url = seriesHref, title = title, poster = poster, episodesCount = epBadge))
        }
        return result.take(30)
    }

    private fun fetchCardsTryPaths(base: String, paths: List<String>): List<AnimeItem> {
        for (p in paths) {
            try {
                val cards = parseSiteCards(fetchTextFast("$base$p", "$base/"), base)
                if (cards.isNotEmpty()) return cards
            } catch (e: Exception) {
                // اگر سایت کلاً تایم‌اوت شد یا خطای اتصال داد، بقیه مسیرهای همین سایت را امتحان نکن
                val msg = (e.message ?: "").lowercase()
                if (!msg.contains("http 404") && !msg.contains("http 400")) {
                    return emptyList()
                }
            }
        }
        return emptyList()
    }

    suspend fun fetchHomeCatalog(): HomeCatalog = withContext(Dispatchers.IO) {
        val sourcesSnapshot = liveSources.toList()
        class SiteHome(
            val ongoing: List<AnimeItem>,
            val updated: List<AnimeItem>,
            val popular: List<AnimeItem>,
            val classics: List<AnimeItem>
        )

        val (perSite, aaClassics) = coroutineScope {
            val aaJob = async(Dispatchers.IO) {
                withTimeoutOrNull(6500L) {
                    try { searchAllAnime("", page = 2, limit = 18, sortBy = "Top") } catch (_: Exception) { emptyList() }
                } ?: emptyList()
            }

            val siteJobs = sourcesSnapshot.map { base ->
                async(Dispatchers.IO) {
                    // سقف کل زمان هر سایت ۷ ثانیه است تا یک سایت کند/بسته هرگز کل اپ را معطل نکند
                    withTimeoutOrNull(7500L) {
                        val ongoing = fetchCardsTryPaths(
                            base,
                            listOf("/anime/?status=ongoing&order=update", "/")
                        )
                        // اگر سایت در همین اولین درخواست جواب نداد، بلافاصله رد شو و ۳ درخواست اضافه نفرست
                        if (ongoing.isEmpty()) {
                            return@withTimeoutOrNull SiteHome(emptyList(), emptyList(), emptyList(), emptyList())
                        }
                        coroutineScope {
                            val updJob = async(Dispatchers.IO) {
                                fetchCardsTryPaths(base, listOf("/anime/?order=update"))
                            }
                            val popJob = async(Dispatchers.IO) {
                                fetchCardsTryPaths(base, listOf("/anime/?order=popular"))
                            }
                            val clsJob = async(Dispatchers.IO) {
                                fetchCardsTryPaths(base, listOf("/anime/?status=completed&order=popular&page=3"))
                            }
                            val upd = updJob.await().ifEmpty { ongoing }
                            val pop = popJob.await().ifEmpty { ongoing.reversed() }
                            val cls = clsJob.await()
                            SiteHome(ongoing, upd, pop, cls)
                        }
                    } ?: SiteHome(emptyList(), emptyList(), emptyList(), emptyList())
                }
            }

            siteJobs.awaitAll() to aaJob.await()
        }

        // ادغام همزمان انیمه‌های تمام سایت‌های پاسخ‌گو
        val airingAll = mergeInterleaved(perSite.map { it.ongoing }, limit = 30)
        val seasonalAll = mergeInterleaved(perSite.map { it.updated }, limit = 30)
        val popularAll = mergeInterleaved(perSite.map { it.popular }, limit = 30)
        val classicsAll = mergeInterleaved(listOf(aaClassics) + perSite.map { it.classics }, limit = 30)

        val fallbackBase = airingAll.ifEmpty { seasonalAll }.ifEmpty { popularAll }.ifEmpty { aaClassics }
        if (fallbackBase.isNotEmpty()) {
            return@withContext HomeCatalog(
                airing = airingAll.ifEmpty { fallbackBase }.take(24),
                seasonal = seasonalAll.ifEmpty { fallbackBase.drop(4).ifEmpty { fallbackBase } }.take(24),
                popular = popularAll.ifEmpty { fallbackBase.reversed() }.take(24),
                classics = classicsAll.ifEmpty { fallbackBase.reversed() }.take(24)
            )
        }
        throw Exception("اتصال به سرور انیمه‌ها برقرار نشد. اینترنت یا فیلترشکن خود را بررسی کنید.")
    }

    private fun normKey(title: String): String =
        title.lowercase().replace(Regex("[^a-z0-9]"), "")

    suspend fun searchAdvanced(
        query: String,
        genreName: String,
        status: String,
        type: String,
        orderBy: String,
        page: Int = 1,
        excludeUrls: Set<String> = emptySet(),
        excludeTitleKeys: Set<String> = emptySet()
    ): List<AnimeItem> = withContext(Dispatchers.IO) {
        val qTrim = query.trim()
        val qEnc = URLEncoder.encode(qTrim, "UTF-8")
        val hasFilters = genreName.isNotBlank() || status.isNotBlank() || type.isNotBlank() || orderBy.isNotBlank()

        fun filterFresh(cards: List<AnimeItem>): List<AnimeItem> {
            val seenLocal = HashSet<String>()
            val out = ArrayList<AnimeItem>()
            for (c in cards) {
                val tk = normKey(c.title)
                if (c.url in excludeUrls || (tk.isNotBlank() && tk in excludeTitleKeys)) continue
                if (tk.isNotBlank() && !seenLocal.add(tk)) continue
                if (qTrim.isNotBlank() && !c.title.contains(qTrim, ignoreCase = true)) continue
                out.add(c)
            }
            return out
        }

        if (!hasFilters && qTrim.isBlank() && page <= 1) {
            return@withContext fetchHomeCatalog().airing
        }

        val sourcesSnapshot = liveSources.toList()

        if (qTrim.isNotBlank() && genreName.isBlank() && status.isBlank() && type.isBlank()) {
            val lists: List<List<AnimeItem>> = coroutineScope {
                val aaJob = async(Dispatchers.IO) {
                    withTimeoutOrNull(6500L) {
                        try { searchAllAnime(qTrim, page = page, limit = 24) } catch (_: Exception) { emptyList() }
                    } ?: emptyList()
                }
                val siteJobs = sourcesSnapshot.map { base ->
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(6500L) {
                            val paths = if (page <= 1) {
                                listOf("/?s=$qEnc", "/search.html?keyword=$qEnc")
                            } else {
                                listOf("/page/$page/?s=$qEnc", "/search.html?keyword=$qEnc&page=$page")
                            }
                            fetchCardsTryPaths(base, paths)
                        } ?: emptyList()
                    }
                }
                listOf(aaJob.await()) + siteJobs.awaitAll()
            }
            val merged = filterFresh(mergeInterleaved(lists, limit = 40))
            return@withContext if (orderBy == "oldest") merged.reversed() else merged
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

        val perSiteLists: List<List<AnimeItem>> = coroutineScope {
            val aaJob = async(Dispatchers.IO) {
                if (genreVal.isBlank() && typeVal.isBlank()) {
                    withTimeoutOrNull(6500L) {
                        try {
                            val aaSort = if (orderBy == "popular" || isOldest) "Top" else "Recent"
                            val aaPg = if (isOldest) page + 1 else page
                            searchAllAnime(qTrim, page = aaPg, limit = 18, sortBy = aaSort)
                        } catch (_: Exception) {
                            emptyList()
                        }
                    } ?: emptyList()
                } else emptyList()
            }
            val siteJobs = sourcesSnapshot.map { primaryBase ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(7000L) {
                        val targetPg = if (isOldest) (10 + page) else page
                        val candidateUrls = if (targetPg <= 1) {
                            listOf("$primaryBase/anime/?$queryStr")
                        } else {
                            listOf(
                                "$primaryBase/anime/page/$targetPg/?$queryStr",
                                "$primaryBase/anime/?page=$targetPg&$queryStr"
                            )
                        }
                        var foundList = emptyList<AnimeItem>()
                        for (url in candidateUrls) {
                            try {
                                var cards = parseSiteCards(fetchTextFast(url, "$primaryBase/"), primaryBase)
                                if (isOldest) cards = cards.reversed()
                                val fresh = filterFresh(cards)
                                if (fresh.isNotEmpty()) {
                                    foundList = fresh
                                    break
                                }
                            } catch (e: Exception) {
                                val msg = (e.message ?: "").lowercase()
                                if (!msg.contains("http 404") && !msg.contains("http 400")) break
                            }
                        }
                        foundList
                    } ?: emptyList()
                }
            }
            siteJobs.awaitAll() + listOf(aaJob.await())
        }

        val combined = filterFresh(mergeInterleaved(perSiteLists, limit = 40))
        if (combined.isNotEmpty()) return@withContext combined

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
            for (a in cleanDoc.select(".eplister ul li a, .episodelist ul li a, #episode_related li a, .episodes a, .ss-list a, .ep-item")) {
                val epUrl = a.absUrl("href").trim()
                if (!epUrl.startsWith("http")) continue
                val m = Regex("-episode-(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).find(epUrl)
                    ?: Regex("\\d+(?:\\.\\d+)?").find(a.attr("data-number").ifBlank { a.selectFirst(".epl-num, .name")?.text() ?: a.text() })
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
        if (item.url.startsWith("allanime://")) {
            return@withContext getAllAnimeDetail(item.url.removePrefix("allanime://"), item)
        }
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
        lastResolvedSubUrl = null
        if (epUrl.startsWith("allanime-ep://")) {
            return@withContext resolveAllAnimeEpisode(epUrl)
        }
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
