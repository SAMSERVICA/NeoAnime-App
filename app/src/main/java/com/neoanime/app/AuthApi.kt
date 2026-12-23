package com.neoanime.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

data class UserProfile(val email: String, val isVip: Boolean)
data class HistoryItem(val url: String, val title: String, val poster: String, val episodeNum: String)
data class UserLibrary(val favorites: List<AnimeItem>, val history: List<HistoryItem>)

class UnauthorizedException(msg: String) : Exception(msg)

object AuthApi {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val authHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun postJson(path: String, payload: JSONObject, token: String? = null): JSONObject {
        val url = "${RemoteConfig.panelBaseUrl()}$path"
        val builder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", AnimeScraper.UA)
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")

        try {
            authHttp.newCall(builder.build()).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                if (resp.code == 401) throw UnauthorizedException(obj.optString("detail", "ایمیل یا رمز عبور اشتباه است"))
                if (!resp.isSuccessful) throw Exception(obj.optString("detail", "خطای سرور (${resp.code})"))
                return obj
            }
        } catch (_: SocketTimeoutException) {
            throw Exception("پاسخ سرور زمان‌بر شد (Timeout). لطفاً اتصال اینترنت یا وضعیت سرور را بررسی کنید.")
        }
    }

    private fun getJson(path: String, token: String): JSONObject {
        val url = "${RemoteConfig.panelBaseUrl()}$path"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", AnimeScraper.UA)
            .build()
        try {
            authHttp.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                if (resp.code == 401) throw UnauthorizedException(obj.optString("detail", "نشست کاربری منقضی شده است"))
                if (!resp.isSuccessful) throw Exception(obj.optString("detail", "خطای سرور (${resp.code})"))
                return obj
            }
        } catch (_: SocketTimeoutException) {
            throw Exception("پاسخ سرور زمان‌بر شد (Timeout).")
        }
    }

    private fun parseUser(u: JSONObject): UserProfile =
        UserProfile(u.getString("email"), u.optBoolean("is_vip", false))

    suspend fun register(email: String, password: String): Pair<String, UserProfile> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val res = postJson("/api/auth/register", body)
        res.getString("token") to parseUser(res.getJSONObject("user"))
    }

    suspend fun login(email: String, password: String): Pair<String, UserProfile> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val res = postJson("/api/auth/login", body)
        res.getString("token") to parseUser(res.getJSONObject("user"))
    }

    suspend fun requestPasswordReset(email: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim().lowercase())
        val res = postJson("/api/auth/forgot", body)
        res.optString("detail", "کد ۶ رقمی بازیابی ارسال شد")
    }

    suspend fun confirmPasswordReset(email: String, code: String, newPassword: String): Pair<String, UserProfile> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("email", email.trim().lowercase())
            .put("code", code.trim())
            .put("new_password", newPassword)
        val res = postJson("/api/auth/reset", body)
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
