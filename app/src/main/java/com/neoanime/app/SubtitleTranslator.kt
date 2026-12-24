package com.neoanime.app

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

object SubtitleTranslator {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val fastHttp = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    @Volatile private var edgeToken: String = ""
    @Volatile private var edgeTokenExp: Long = 0L

    val ENGINES = listOf(
        "auto" to "خودکار (سریع و تمیز — بدون تاخیر)",
        "audio_ai" to "تشخیص صدای ژاپنی/انگلیسی ← فارسی (جدید)",
        "gemini" to "Gemini AI (هوش مصنوعی از پنل)",
        "microsoft" to "Microsoft / Edge (رایگان و روان)",
        "google" to "Google Translate (رایگان)",
        "lingva" to "Lingva (اوپن‌سورس رایگان)",
        "mymemory" to "MyMemory (رایگان)"
    )

    fun engineLabel(key: String): String {
        return ENGINES.firstOrNull { it.first == key }?.second ?: "خودکار"
    }

    private val batchHttp = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    // ارسال کلیپ صوتی استخراج‌شده از پلیر (WAV) برای تشخیص زبان ژاپنی/انگلیسی و ترجمه مستقیم به فارسی
    fun translateAudioWav(wavBytes: ByteArray): Pair<String, String> {
        return try {
            val b64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
            val body = JSONObject().put("audio_b64", b64)
            val req = Request.Builder()
                .url("${RemoteConfig.panelBaseUrl()}/api/translate-audio")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", AnimeScraper.UA)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: "{}"
                val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                if (!resp.isSuccessful) {
                    return "" to ("err:" + obj.optString("detail", "HTTP ${resp.code}"))
                }
                val tr = obj.optString("translated", "").trim()
                val used = obj.optString("engine", "audio_ai").trim()
                tr to used
            }
        } catch (e: Exception) {
            "" to ("err:" + (e.message ?: "network"))
        }
    }

    // دریافت و ترجمه دسته‌ای زیرنویس اصلی قسمت (VTT/SRT/ASS) با سینک دقیق 0ms
    fun fetchSyncedPersianCues(
        animeTitle: String,
        episodeNum: String,
        subUrl: String?,
        engine: String = "auto"
    ): Pair<List<SubtitleCue>, String> {
        return try {
            val effectiveEngine = engine.trim().lowercase().ifBlank { "auto" }
            val body = JSONObject()
                .put("anime_title", animeTitle)
                .put("episode_num", episodeNum)
                .put("sub_url", subUrl ?: "")
                .put("engine", effectiveEngine)
            val req = Request.Builder()
                .url("${RemoteConfig.panelBaseUrl()}/api/subtitles/fetch-and-translate")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", AnimeScraper.UA)
                .build()
            batchHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList<SubtitleCue>() to "http_${resp.code}"
                val obj = JSONObject(resp.body?.string() ?: "{}")
                val arr = obj.optJSONArray("cues") ?: return emptyList<SubtitleCue>() to "empty"
                val out = ArrayList<SubtitleCue>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val t = o.optString("t", "").trim()
                    if (t.isNotBlank()) {
                        out.add(SubtitleCue(o.optLong("s", 0L), o.optLong("e", 0L), t))
                    }
                }
                out to obj.optString("engine", engine)
            }
        } catch (_: Exception) {
            emptyList<SubtitleCue>() to "error"
        }
    }

    // ترجمه فوری (~200ms) برای جلوگیری از عقب‌ماندگی زیرنویس هنگام کار با جمینای
    fun translateFastPreview(sourceText: String): Pair<String, String>? {
        val cleaned = sourceText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isBlank()) return null
        translateMicrosoft(cleaned)?.let { return polishPersian(it, colloquial = true) to "microsoft" }
        translateGoogle(cleaned)?.let { return polishPersian(it, colloquial = true) to "google" }
        return null
    }

    fun translateLiveLine(sourceText: String, engine: String = "auto"): Pair<String, String> {
        val cleaned = sourceText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isBlank()) return "" to "none"
        val eng = engine.trim().lowercase().ifBlank { "auto" }

        // فقط در صورت انتخاب مستقیم Gemini به سرور درخواست بده؛ حالت خودکار مستقیماً از موتورهای سریع (~180ms) استفاده می‌کند
        if (eng == "gemini") {
            val srv = translateViaPanelServer(cleaned, eng)
            if (srv != null && srv.first.isNotBlank()) {
                return srv
            }
        }

        val order = when (eng) {
            "microsoft" -> listOf("microsoft", "google", "lingva", "mymemory")
            "google" -> listOf("google", "microsoft", "lingva", "mymemory")
            "lingva" -> listOf("lingva", "google", "microsoft", "mymemory")
            "mymemory" -> listOf("mymemory", "google", "microsoft", "lingva")
            else -> listOf("microsoft", "google", "lingva", "mymemory")
        }

        for (item in order) {
            val res = when (item) {
                "microsoft" -> translateMicrosoft(cleaned)
                "google" -> translateGoogle(cleaned)
                "lingva" -> translateLingva(cleaned)
                "mymemory" -> translateMyMemory(cleaned)
                else -> null
            }
            if (!res.isNullOrBlank()) {
                return polishPersian(res, colloquial = true) to item
            }
        }
        return "" to "failed"
    }

    private fun translateViaPanelServer(text: String, engine: String): Pair<String, String>? {
        return try {
            val body = JSONObject()
                .put("text", text)
                .put("engine", engine)
            val req = Request.Builder()
                .url("${RemoteConfig.panelBaseUrl()}/api/translate-line")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", AnimeScraper.UA)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: "{}")
                val tr = obj.optString("translated", "").trim()
                val used = obj.optString("engine", engine).trim()
                if (tr.isNotBlank() && tr.any { it in '\u0600'..'\u06FF' }) {
                    val isAi = used.contains("gemini", true)
                    polishPersian(tr, colloquial = !isAi) to used
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getEdgeToken(): String? {
        val now = System.currentTimeMillis()
        if (edgeToken.isNotBlank() && now < edgeTokenExp) return edgeToken
        return try {
            val req = Request.Builder()
                .url("https://edge.microsoft.com/translate/auth")
                .header("User-Agent", AnimeScraper.UA)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val tok = resp.body?.string()?.trim() ?: return null
                if (tok.isNotBlank()) {
                    edgeToken = tok
                    edgeTokenExp = now + 480_000L
                    tok
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun translateMicrosoft(line: String): String? {
        return try {
            val tok = getEdgeToken() ?: return null
            val arr = JSONArray().put(JSONObject().put("Text", line))
            val req = Request.Builder()
                .url("https://api-edge.cognitive.microsofttranslator.com/translate?from=&to=fa&api-version=3.0")
                .post(arr.toString().toRequestBody(JSON_MEDIA))
                .header("Authorization", "Bearer $tok")
                .header("User-Agent", AnimeScraper.UA)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val tr = JSONArray(body)
                    .optJSONObject(0)
                    ?.optJSONArray("translations")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim()
                if (!tr.isNullOrBlank() && tr.any { it in '\u0600'..'\u06FF' }) tr else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun translateGoogle(line: String): String? {
        return try {
            val q = URLEncoder.encode(line, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=fa&dt=t&q=$q"
            val req = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA).build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val sents = JSONArray(body).getJSONArray(0)
                val sb = StringBuilder()
                for (i in 0 until sents.length()) {
                    sb.append(sents.optJSONArray(i)?.optString(0, "") ?: "")
                }
                val out = sb.toString().trim()
                if (out.isNotBlank() && out.any { it in '\u0600'..'\u06FF' }) out else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun translateLingva(line: String): String? {
        val q = URLEncoder.encode(line, "UTF-8").replace("+", "%20")
        val hosts = listOf("https://lingva.ml", "https://lingva.lunar.icu", "https://translate.plausibility.cloud")
        for (host in hosts) {
            try {
                val req = Request.Builder().url("$host/api/v1/auto/fa/$q").header("User-Agent", AnimeScraper.UA).build()
                fastHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val tr = JSONObject(resp.body?.string() ?: "{}").optString("translation", "").trim()
                    if (tr.isNotBlank() && tr.any { it in '\u0600'..'\u06FF' }) return tr
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun translateMyMemory(line: String): String? {
        return try {
            val q = URLEncoder.encode(line.take(400), "UTF-8")
            val req = Request.Builder()
                .url("https://api.mymemory.translated.net/get?q=$q&langpair=en|fa")
                .header("User-Agent", AnimeScraper.UA)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: "{}")
                if (obj.optInt("responseStatus", 0) != 200) return null
                val txt = obj.optJSONObject("responseData")?.optString("translatedText", "")?.trim() ?: return null
                if (txt.isNotBlank() && !txt.contains("MYMEMORY WARNING", true) && txt.any { it in '\u0600'..'\u06FF' }) txt else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun polishPersian(input: String, colloquial: Boolean): String {
        var s = input
            .replace("\u064A", "\u06CC")
            .replace("\u0643", "\u06A9")
            .replace("\u200B", "")
            .replace("?", "؟")
            .replace(";", "؛")
            .replace(Regex("(?<=[\\u0600-\\u06FF]),"), "،")
            .replace(Regex("\\s+([؟،.!؛:])")) { m -> m.groupValues[1] }
            .replace(Regex("[ \\t]+"), " ")
            .trim()

        s = Regex("(?<![\\u0600-\\u06FF])(ن?می)\\s+(?=[\\u0600-\\u06FF])")
            .replace(s) { m -> "${m.groupValues[1]}\u200C" }
        s = Regex("([\\u0600-\\u06FF])\\s+(ها(?:ی|یی|یم|یت|یش|یمان|یتان|یشان)?)(?![\\u0600-\\u06FF])")
            .replace(s) { m -> "${m.groupValues[1]}\u200C${m.groupValues[2]}" }

        if (colloquial) {
            s = s.replace(Regex("^آیا\\s+"), "")
            s = s.replace(Regex("\\s+آیا\\s+"), " ")
            val phrases = listOf(
                "با آن، مرد" to "ولش کن بابا", "آسیب ناپذیر" to "آسیب‌ناپذیر",
                "مرا " to "منو ", " مرا" to " منو",
                "به من " to "بهم ", "به تو " to "بهت ", "به او " to "بهش ",
                "به ما " to "بهمون ", "به شما " to "بهتون ", "به آن‌ها " to "بهشون ", "به آنها " to "بهشون ",
                "از من " to "ازم ", "از تو " to "ازت ", "از او " to "ازش ", "از آن‌ها " to "ازشون ",
                "با من " to "بهام ", "با او " to "باهاش ", "با تو " to "باهات ", "با آن‌ها " to "باهاشون ",
                "در مورد " to "دربارهٔ ", "به خاطر " to "واسه ", "برای چه " to "واسه چی ", "زیرا " to "چون ",
                "اگرچه " to "با اینکه ", "برگرداند" to "برگردوند", "می‌رساند" to "می‌رسونه", "رساند" to "رسوند",
                "بماند" to "بمونه", "می‌ماند" to "می‌مونه", "بخواند" to "بخونه", "می‌خواند" to "می‌خونه",
                "بتواند" to "بتونه", "نتواند" to "نتونه", "بخواهد" to "بخواد", "نخواهد" to "نخواد",
                "بگوید" to "بگه", "نگوید" to "نگه", "برود" to "بره", "نرود" to "نره",
                "بیاید" to "بیاد", "نیاید" to "نیاد", "بدهد" to "بده", "می‌دهد" to "می‌ده", "می‌دهند" to "می‌دن",
                "بگیرد" to "بگیره", "می‌گیرد" to "می‌گیره", "ببیند" to "ببینه", "می‌بیند" to "می‌بینه",
                "بشنود" to "بشنوه", "می‌شنود" to "می‌شنوه", "بفهمد" to "بفهمه", "می‌فهمد" to "می‌فهمه",
                "بداند" to "بدونه", "نداند" to "ندونه", "بشود" to "بشه", "نشود" to "نشه",
                "بکند" to "بکنه", "نکند" to "نکنه",
                "شده است" to "شده", "کرده است" to "کرده", "رفته است" to "رفته", "آمده است" to "اومده",
                "گفته است" to "گفته", "دیده است" to "دیده", "مرده است" to "مرده",
                "این است" to "اینه", "آن است" to "اونه", "او " to "اون ",
                "صدق کند" to "صدق کنه", "صدق می‌کند" to "صدق می‌کنه",
                "ادعا می‌کنند که" to "ادعا می‌کنن که", "تلاش می‌کنند" to "سعی می‌کنن",
                "به نظر می‌رسد" to "به نظر میاد", "به نظر می‌آید" to "به نظر میاد",
                "اما اگر" to "ولی اگه", "زیرا که" to "چون", "چرا که" to "چون",
                "در حال حاضر" to "الان", "هم‌اکنون" to "الان", "تا به حال" to "تاحالا",
                "چه چیزی" to "چی", "چه کسی" to "کی", "هیچ چیز" to "هیچی", "همه چیز" to "همه‌چی",
                "آن را" to "اونو", "این را" to "اینو", "او را" to "اونو", "تو را" to "تورو",
                "ما را" to "مارو", "شما را" to "شمارو", "آن‌ها را" to "اونارو", "این‌ها را" to "اینارو",
                "می‌خواهم" to "می‌خوام", "می‌خواهی" to "می‌خوای", "می‌خواهد" to "می‌خواد", "می‌خواهند" to "می‌خوان",
                "نمی‌خواهم" to "نمی‌خوام", "نمی‌خواهد" to "نمی‌خواد",
                "می‌توانم" to "می‌تونم", "می‌توانی" to "می‌تونی", "می‌تواند" to "می‌تونه", "می‌توانند" to "می‌تونن",
                "نمی‌توانم" to "نمی‌تونم", "نمی‌تواند" to "نمی‌تونه",
                "می‌دانم" to "می‌دونم", "می‌دانی" to "می‌دونی", "می‌داند" to "می‌دونه", "می‌دانند" to "می‌دونن",
                "نمی‌دانم" to "نمی‌دونم", "نمی‌داند" to "نمی‌دونه",
                "می‌شود" to "می‌شه", "می‌شوند" to "می‌شن", "نمی‌شود" to "نمی‌شه",
                "می‌کند" to "می‌کنه", "می‌کنند" to "می‌کنن", "نمی‌کند" to "نمی‌کنه",
                "می‌گویم" to "می‌گم", "می‌گویی" to "می‌گی", "می‌گوید" to "می‌گه", "می‌گویند" to "می‌گن",
                "می‌روم" to "می‌رم", "می‌رود" to "می‌ره", "می‌روند" to "می‌رن",
                "می‌آیم" to "میام", "می‌آید" to "میاد", "می‌آیند" to "میان",
                "می‌باشد" to "هست", "نمی‌باشد" to "نیست",
                "آن‌ها" to "اونا", "این‌ها" to "اینا", "آنها" to "اونا", "اینها" to "اینا",
                "نیز " to "هم ", "بسیار " to "خیلی ", "اکنون" to "الان",
                "چگونه" to "چطوری", "اگر " to "اگه ", "دیگر " to "دیگه ",
                "چیست" to "چیه", "کیست" to "کیه", "آنجا" to "اونجا", "اینجا" to "اینجا"
            )
            for ((from, to) in phrases) {
                s = s.replace(from, to)
            }
        }
        return s.replace(Regex("[ \\t]+"), " ").trim()
    }
}
