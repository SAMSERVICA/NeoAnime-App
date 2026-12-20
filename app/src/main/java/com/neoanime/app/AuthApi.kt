package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class UserProfile(val username: String, val email: String, val isVip: Boolean)
data class HistoryItem(val url: String, val title: String, val poster: String, val episodeNum: String)
data class UserLibrary(val favorites: List<AnimeItem>, val history: List<HistoryItem>)

class UnauthorizedException(msg: String) : Exception(msg)

object AuthApi {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private fun postJson(path: String, payload: JSONObject, token: String? = null): JSONObject {
        val url = "${RemoteConfig.panelBaseUrl()}$path"
        val builder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", AnimeScraper.UA)
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        AnimeScraper.http.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string() ?: "{}"
            val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (resp.code == 401) throw UnauthorizedException(obj.optString("detail", "ایمیل یا رمز عبور اشتباه است"))
            if (!resp.isSuccessful) throw Exception(obj.optString("detail", "خطای سرور (${resp.code})"))
            return obj
        }
    }

    private fun getJson(path: String, token: String): JSONObject {
        val url = "${RemoteConfig.panelBaseUrl()}$path"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", AnimeScraper.UA)
            .build()
        AnimeScraper.http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string() ?: "{}"
            val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (resp.code == 401) throw UnauthorizedException(obj.optString("detail", "نشست کاربری منقضی شده است"))
            if (!resp.isSuccessful) throw Exception(obj.optString("detail", "خطای سرور (${resp.code})"))
            return obj
        }
    }

    private fun parseUser(u: JSONObject): UserProfile {
        val em = u.getString("email")
        val un = u.optString("username", "").ifBlank { em.substringBefore("@") }
        return UserProfile(un, em, u.optBoolean("is_vip", false))
    }

    suspend fun register(username: String, email: String, password: String): Pair<String, UserProfile> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("username", username.trim()).put("email", email.trim()).put("password", password)
        val res = postJson("/api/auth/register", body)
        res.getString("token") to parseUser(res.getJSONObject("user"))
    }

    suspend fun login(email: String, password: String): Pair<String, UserProfile> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val res = postJson("/api/auth/login", body)
        res.getString("token") to parseUser(res.getJSONObject("user"))
    }

    suspend fun me(token: String): UserProfile = withContext(Dispatchers.IO) {
        val res = getJson("/api/auth/me", token)
        parseUser(res.getJSONObject("user"))
    }

    suspend fun fetchLibrary(token: String): UserLibrary = withContext(Dispatchers.IO) {
        val res = getJson("/api/user/library", token)
        val favs = mutableListOf<AnimeItem>()
        val fArr = res.optJSONArray("favorites")
        if (fArr != null) {
            for (i in 0 until fArr.length()) {
                val o = fArr.getJSONObject(i)
                favs.add(AnimeItem(url = o.optString("url"), title = o.optString("title"), poster = o.optString("poster")))
            }
        }
        val hist = mutableListOf<HistoryItem>()
        val hArr = res.optJSONArray("history")
        if (hArr != null) {
            for (i in 0 until hArr.length()) {
                val o = hArr.getJSONObject(i)
                hist.add(HistoryItem(o.optString("url"), o.optString("title"), o.optString("poster"), o.optString("episode_num", "1")))
            }
        }
        UserLibrary(favs, hist)
    }

    suspend fun toggleFavorite(token: String, item: AnimeItem): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("url", item.url).put("title", item.title).put("poster", item.poster)
        val res = postJson("/api/user/favorites", body, token)
        res.optBoolean("added", true)
    }

    suspend fun saveHistory(token: String, item: AnimeItem, epNum: String) = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("url", item.url)
                .put("title", item.title)
                .put("poster", item.poster)
                .put("episode_num", epNum)
            postJson("/api/user/history", body, token)
        } catch (_: Exception) {
        }
    }
}
