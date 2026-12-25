package com.neoanime.app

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
        .readTimeout(7, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    private val directHttp = OkHttpClient.Builder()
        .connectTimeout(2200, TimeUnit.MILLISECONDS)
        .readTimeout(2800, TimeUnit.MILLISECONDS)
        .writeTimeout(2200, TimeUnit.MILLISECONDS)
        .callTimeout(3500, TimeUnit.MILLISECONDS)
        .build()

    private val msHttp = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1800, TimeUnit.MILLISECONDS)
        .writeTimeout(1500, TimeUnit.MILLISECONDS)
        .callTimeout(2200, TimeUnit.MILLISECONDS)
        .build()

    private val batchHttp = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private const val EDGE_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"

    @Volatile private var edgeToken: String = ""
    @Volatile private var edgeTokenExp: Long = 0L
    @Volatile private var msFailCount: Int = 0
    @Volatile private var msBlockedUntilMs: Long = 0L
    @Volatile private var directFailCount: Int = 0
    @Volatile private var directBlockedUntilMs: Long = 0L

    fun warmup() {
        try {
            if (System.currentTimeMillis() >= msBlockedUntilMs) {
                getEdgeToken()
            }
        } catch (_: Exception) {
        }
    }

    val ENGINES = listOf(
        "fast_1" to "مترجم سریع ۱ (روان و محاوره‌ای)",
        "fast_2" to "مترجم سریع ۲ (عمومی و دقیق)"
    )

    fun normalizeEngineKey(raw: String?): String {
        return when ((raw ?: "fast_1").trim().lowercase()) {
            "google", "fast_2" -> "fast_2"
            else -> "fast_1"
        }
    }

    fun engineLabel(key: String): String {
        if (key.trim().lowercase() == "native_fa") return "زیرنویس فارسی آماده"
        val norm = normalizeEngineKey(key)
        return ENGINES.firstOrNull { it.first == norm }?.second ?: "مترجم سریع ۱ (روان و محاوره‌ای)"
    }

    // دریافت و ترجمه دسته‌ای زیرنویس اصلی قسمت (VTT/SRT/ASS) با سینک دقیق 0ms
    fun fetchSyncedPersianCues(
        animeTitle: String,
        episodeNum: String,
        subUrl: String?,
        engine: String = "fast_1",
        streamUrl: String? = null,
        referer: String? = null
    ): Pair<List<SubtitleCue>, String> {
        return try {
            val effectiveEngine = normalizeEngineKey(engine)
            val body = JSONObject()
                .put("anime_title", animeTitle)
                .put("episode_num", episodeNum)
                .put("sub_url", subUrl ?: "")
                .put("stream_url", streamUrl ?: "")
                .put("referer", referer ?: "")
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
                val rawEng = obj.optString("engine", effectiveEngine).substringAfter(":")
                val used = if (rawEng.equals("native_fa", true)) "native_fa" else normalizeEngineKey(rawEng)
                out to used
            }
        } catch (_: Exception) {
            emptyList<SubtitleCue>() to "error"
        }
    }

    fun translateLiveLine(sourceText: String, engine: String = "fast_1"): Pair<String, String> {
        val cleaned = sourceText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isBlank()) return "" to "none"
        val eng = normalizeEngineKey(engine)
        val wantColloquial = (eng == "fast_1")
        val now = System.currentTimeMillis()

        // اگر مسیر مستقیم روی این شبکه مسدود/کند است، بدون اتلاف وقت مستقیم از سرور ترجمه کن
        if (now < directBlockedUntilMs) {
            val srvFast = translateViaPanelServer(cleaned, eng, wantColloquial)
            if (srvFast != null && srvFast.first.isNotBlank()) return srvFast
        }

        if (eng == "fast_1") {
            // اولویت با Microsoft Edge (فقط اگر روی این شبکه مسدود/کند نباشد)
            if (now >= msBlockedUntilMs) {
                val msRes = translateMicrosoft(cleaned)
                if (!msRes.isNullOrBlank()) {
                    msFailCount = 0
                    directFailCount = 0
                    return polishPersian(msRes, colloquial = true) to "fast_1"
                }
                msFailCount++
                if (msFailCount >= 2) {
                    msBlockedUntilMs = now + 120_000L
                }
            }
            // جایگزین فوری بدون مکث برای مترجم ۱ با لحن محاوره‌ای
            val gRes = translateGoogle(cleaned)
            if (!gRes.isNullOrBlank()) {
                directFailCount = 0
                return polishPersian(gRes, colloquial = true) to "fast_1"
            }
        } else {
            val gRes = translateGoogle(cleaned)
            if (!gRes.isNullOrBlank()) {
                directFailCount = 0
                return polishPersian(gRes, colloquial = false) to "fast_2"
            }
            if (now >= msBlockedUntilMs) {
                val msRes = translateMicrosoft(cleaned)
                if (!msRes.isNullOrBlank()) {
                    msFailCount = 0
                    directFailCount = 0
                    return polishPersian(msRes, colloquial = false) to "fast_2"
                }
            }
        }

        directFailCount++
        if (directFailCount >= 2) {
            directBlockedUntilMs = now + 90_000L
        }

        // پشتیبان سرور در صورت اختلال مستقیم شبکه
        val srvFallback = translateViaPanelServer(cleaned, eng, wantColloquial)
        if (srvFallback != null && srvFallback.first.isNotBlank()) return srvFallback

        return "" to "failed"
    }

    private fun translateViaPanelServer(text: String, engine: String, colloquial: Boolean): Pair<String, String>? {
        return try {
            val body = JSONObject()
                .put("text", text)
                .put("engine", normalizeEngineKey(engine))
            val req = Request.Builder()
                .url("${RemoteConfig.panelBaseUrl()}/api/translate-line")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", AnimeScraper.UA)
                .build()
            fastHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: "{}")
                val tr = obj.optString("translated", "").trim()
                val rawUsed = obj.optString("engine", engine).trim().substringAfter(":")
                val normUsed = normalizeEngineKey(rawUsed)
                if (tr.isNotBlank() && tr.any { it in '\u0600'..'\u06FF' }) {
                    polishPersian(tr, colloquial = colloquial) to normUsed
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
                .header("User-Agent", EDGE_UA)
                .build()
            msHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    edgeToken = ""
                    edgeTokenExp = 0L
                    return null
                }
                val tok = resp.body?.string()?.trim() ?: return null
                if (tok.isNotBlank()) {
                    edgeToken = tok
                    edgeTokenExp = now + 420_000L
                    tok
                } else null
            }
        } catch (_: Exception) {
            edgeToken = ""
            edgeTokenExp = 0L
            null
        }
    }

    private fun translateMicrosoft(line: String): String? {
        return try {
            val tok = getEdgeToken() ?: return null
            val arr = JSONArray().put(JSONObject().put("Text", line))
            val req = Request.Builder()
                .url("https://api-edge.cognitive.microsofttranslator.com/translate?to=fa&api-version=3.0")
                .post(arr.toString().toRequestBody(JSON_MEDIA))
                .header("Authorization", "Bearer $tok")
                .header("User-Agent", EDGE_UA)
                .build()
            msHttp.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    edgeToken = ""
                    edgeTokenExp = 0L
                    return null
                }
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
            directHttp.newCall(req).execute().use { resp ->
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
                "لطفا ترک میکنی؟" to "بی‌زحمت می‌ری بیرون؟", "لطفاً ترک می‌کنی؟" to "بی‌زحمت می‌ری بیرون؟",
                "ترک می‌کنی؟" to "می‌ری بیرون؟", "ترک میکنی؟" to "می‌ری بیرون؟",
                "مرا تنها بگذار" to "تنهام بذار", "من را تنها بگذار" to "تنهام بذار",
                "مرا ببخش" to "ببخشید", "مرا ببخشید" to "ببخشید",
                "چه خبر است" to "چه خبره", "چطور هستی" to "چطوری", "حالت چطور است" to "حالت چطوره",
                "من متاسفم" to "ببخشید", "من متأسفم" to "ببخشید", "خیلی متاسفم" to "خیلی ببخشید", "خیلی متأسفم" to "خیلی ببخشید",
                "ممنون هستم" to "ممنونم", "تشکر می‌کنم" to "ممنونم", "خداحافظی می‌کنم" to "خداحافظ",
                "درست است" to "درسته", "واقعاً؟" to "جدی؟", "عجله کن" to "زود باش",
                "مراقب باش" to "حواست باشه", "نگران نباش" to "غصه نخور", "مشکلی نیست" to "اشکالی نداره",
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