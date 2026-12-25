package com.neoanime.app

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class LiveConfig(
    val sources: List<String>,
    val subtitlesEnabled: Boolean,
    val defaultTranslator: String,
    val vipEnabled: Boolean,
    val maintenanceMode: Boolean,
    val maintenanceMessage: String,
    val noticeEnabled: Boolean,
    val noticeTitle: String,
    val noticeText: String,
    val forceUpdate: Boolean,
    val latestVersion: Int,
    val updateUrl: String
)

object RemoteConfig {
    const val CURRENT_VERSION_CODE = 39

    private const val ENC_BASE_URL = "aHR0cDovLzc4LjE1NC4xMDMuODoxMjcyNA=="
    private const val ENC_SYNC_URL = "aHR0cDovLzc4LjE1NC4xMDMuODoxMjcyNC9hcGkvc3luYw=="
    private const val ENC_CRYPTO_KEY = "S3Vyb1N0cmVhbS1FbmMtOTk="

    private val defaultSources = listOf(
        "https://gogoanimetv.at",
        "https://9anime.net.za",
        "https://gotaku.to"
    )

    private val blockedDeadDomains = setOf(
        "aniwaves.org",
        "9animespot.com",
        "gogoanime.forum",
        "gogoanime4.org",
        "hidive.com"
    )

    private val fastHttp = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private fun decodeStr(b64: String): String =
        String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)

    fun panelBaseUrl(): String = decodeStr(ENC_BASE_URL)

    fun fallbackConfig(): LiveConfig {
        AnimeScraper.updateSources(defaultSources)
        return LiveConfig(
            sources = defaultSources,
            subtitlesEnabled = true,
            defaultTranslator = "fast_1",
            vipEnabled = false,
            maintenanceMode = false,
            maintenanceMessage = "",
            noticeEnabled = false,
            noticeTitle = "اطلاعیه",
            noticeText = "",
            forceUpdate = false,
            latestVersion = CURRENT_VERSION_CODE,
            updateUrl = ""
        )
    }

    private fun decryptPayload(payloadB64: String): String {
        val xored = Base64.decode(payloadB64, Base64.URL_SAFE)
        val keyBytes = decodeStr(ENC_CRYPTO_KEY).toByteArray(Charsets.UTF_8)
        val shaKey = MessageDigest.getInstance("SHA-256").digest(keyBytes)
        val plain = ByteArray(xored.size) { i ->
            (xored[i].toInt() xor shaKey[i % shaKey.size].toInt()).toByte()
        }
        return String(plain, Charsets.UTF_8)
    }

    suspend fun fetchOrFallback(): LiveConfig = withContext(Dispatchers.IO) {
        try {
            val url = decodeStr(ENC_SYNC_URL)
            val req = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA).build()
            val body = fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw Exception("Sync HTTP ${resp.code}")
                resp.body?.string() ?: throw Exception("Empty response")
            }
            val wrapper = JSONObject(body)
            val obj = JSONObject(decryptPayload(wrapper.getString("d")))
            val sources = mutableListOf<String>()
            val arr = obj.optJSONArray("sources")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i).trim().trimEnd('/')
                    if (u.startsWith("http") && blockedDeadDomains.none { u.contains(it, ignoreCase = true) }) {
                        sources.add(u)
                    }
                }
            }
            val merged = (sources + defaultSources).distinct()
            AnimeScraper.updateSources(merged)
            LiveConfig(
                sources = merged,
                subtitlesEnabled = obj.optBoolean("subtitles_enabled", true),
                defaultTranslator = obj.optString("default_translator", "fast_1").ifBlank { "fast_1" },
                vipEnabled = obj.optBoolean("vip_enabled", false),
                maintenanceMode = obj.optBoolean("maintenance_mode", false),
                maintenanceMessage = obj.optString("maintenance_message", "اپلیکیشن در حال به‌روزرسانی است."),
                noticeEnabled = obj.optBoolean("notice_enabled", false),
                noticeTitle = obj.optString("notice_title", "اطلاعیه"),
                noticeText = obj.optString("notice_text", ""),
                forceUpdate = obj.optBoolean("force_update", false),
                latestVersion = obj.optInt("latest_version", CURRENT_VERSION_CODE),
                updateUrl = obj.optString("update_url", "")
            )
        } catch (_: Exception) {
            fallbackConfig()
        }
    }
}
