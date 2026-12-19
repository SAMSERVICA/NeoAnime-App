package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AnimeItem(val id: String, val title: String, val poster: String)
data class EpisodeItem(val id: String, val number: String, val title: String)
data class AnimeDetail(
    val id: String,
    val title: String,
    val poster: String,
    val description: String,
    val episodes: List<EpisodeItem>
)
data class WatchTarget(val embedUrl: String, val referer: String)

object ApiClient {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private suspend fun getJson(url: String): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            JSONObject(resp.body?.string() ?: "{}")
        }
    }

    suspend fun getHome(baseUrl: String): List<AnimeItem> {
        val json = getJson("${baseUrl.trimEnd('/')}/api/home")
        return parseAnimeList(json)
    }

    suspend fun search(baseUrl: String, query: String): List<AnimeItem> {
        val q = URLEncoder.encode(query, "UTF-8")
        val json = getJson("${baseUrl.trimEnd('/')}/api/search?q=$q")
        return parseAnimeList(json)
    }

    suspend fun getDetails(baseUrl: String, animeId: String): AnimeDetail {
        val json = getJson("${baseUrl.trimEnd('/')}/api/anime/$animeId")
        val eps = mutableListOf<EpisodeItem>()
        val arr = json.optJSONArray("episodes")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                eps.add(EpisodeItem(o.optString("id"), o.optString("number"), o.optString("title")))
            }
        }
        return AnimeDetail(
            id = json.optString("id"),
            title = json.optString("title"),
            poster = json.optString("poster"),
            description = json.optString("description"),
            episodes = eps
        )
    }

    suspend fun getWatchTarget(baseUrl: String, epId: String): WatchTarget {
        val json = getJson("${baseUrl.trimEnd('/')}/api/watch/$epId")
        return WatchTarget(json.optString("embed_url"), json.optString("referer"))
    }

    private fun parseAnimeList(json: JSONObject): List<AnimeItem> {
        val list = mutableListOf<AnimeItem>()
        val arr = json.optJSONArray("results") ?: return list
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(AnimeItem(o.optString("id"), o.optString("title"), o.optString("poster")))
        }
        return list
    }
}
