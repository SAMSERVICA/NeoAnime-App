package com.neoanime.app

import okhttp3.ConnectionPool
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
    private val sharedPool = ConnectionPool(6, 5, TimeUnit.MINUTES)

    private val fastHttp = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val directHttp = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .writeTimeout(3500, TimeUnit.MILLISECONDS)
        .callTimeout(6000, TimeUnit.MILLISECONDS)
        .build()

    private val msHttp = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .callTimeout(4000, TimeUnit.MILLISECONDS)
        .build()

    private val batchHttp = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private const val EDGE_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"

    @Volatile private var edgeToken: String = ""
    @Volatile private var edgeTokenExp: Long = 0L

    fun warmup() {
        try {
            translateGoogleGtx("hello")
        } catch (_: Exception) {
        }
    }

    val ENGINES = listOf(
        "fast_1" to "مترجم سریع ۱ (روان و محاوره‌ای)",
        "fast_2" to "مترجم سریع ۲ (عمومی و طبیعی)"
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

    // دریافت و ترجمه دسته‌ای زیرنویس مستقیم استریم (VTT/SRT/ASS) با سینک دقیق 0ms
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

    // اصطلاحات کوتاه و پرتکرار انیمه‌ای برای ترجمه فوری (0ms) و کاملاً طبیعی
    private fun quickIdiomMatch(cleaned: String): String? {
        val k = cleaned.lowercase().replace(Regex("[^a-z0-9\\s']"), "").replace(Regex("\\s+"), " ").trim()
        return when (k) {
            "what", "huh", "eh" -> "چی؟"
            "what the hell", "what the heck", "the hell" -> "این دیگه چه وضعیه؟"
            "no way", "impossible" -> "امکان نداره!"
            "are you serious", "you serious", "for real", "really" -> "جدی می‌گی؟"
            "you're kidding", "you are kidding", "you're kidding me", "are you kidding me" -> "شوخیت گرفته؟"
            "shut up", "be quiet", "quiet" -> "ساکت شو!"
            "wait", "wait a minute", "wait a second", "hold on", "hang on" -> "یه لحظه صبر کن!"
            "come on", "lets go", "let's go" -> "بزن بریم!"
            "hurry up", "hurry" -> "زود باش!"
            "watch out", "look out", "be careful" -> "مواظب باش!"
            "never mind", "forget it", "forget about it" -> "بی‌خیال!"
            "i see", "got it", "understood", "i got it" -> "فهمیدم."
            "of course", "obviously" -> "معلومه!"
            "damn it", "dammit", "damn", "crap", "shit" -> "لعنتی!"
            "stop it", "cut it out", "knock it off" -> "بسه دیگه!"
            "leave it to me" -> "بسپارش به من!"
            "don't mess with me", "dont mess with me" -> "با من درنیفت!"
            "are you okay", "are you alright", "you okay" -> "حالت خوبه؟"
            "i'm fine", "im fine", "i'm okay", "i am fine" -> "من خوبم."
            "i'm sorry", "im sorry", "sorry", "my bad" -> "ببخشید."
            "thank you", "thanks", "thanks a lot" -> "ممنون."
            "you idiot", "idiot", "moron", "stupid" -> "احمق!"
            "hang in there" -> "دووم بیار!"
            "long time no see" -> "چه عجب، خیلی وقته ندیدمت!"
            "what's going on", "whats going on", "what is happening", "what's happening" -> "چه خبره؟"
            "how dare you" -> "به چه جرأتی؟"
            "it can't be", "it cant be" -> "نمی‌تونه باشه!"
            "give me a break" -> "بی‌خیال شو بابا!"
            "what a pain", "what a drag" -> "چه دردسری!"
            "that's right", "thats right", "exactly" -> "دقیقاً!"
            "not at all", "no problem" -> "اصلاً مشکلی نیست."
            "who are you" -> "تو کی هستی؟"
            "where am i" -> "اینجا کجاست؟"
            "run", "run away" -> "فرار کن!"
            else -> null
        }
    }

    fun translateLiveLine(sourceText: String, engine: String = "fast_1"): Pair<String, String> {
        val cleaned = sourceText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isBlank()) return "" to "none"
        val eng = normalizeEngineKey(engine)
        val deepColloquial = (eng == "fast_1")

        // اصطلاحات کوتاه انیمه‌ای در 0ms
        quickIdiomMatch(cleaned)?.let { return it to eng }

        // 1. موتور اصلی سریع و پایدار (Google GTX مستقیم با ConnectionPool)
        val gtx = translateGoogleGtx(cleaned)
        if (!gtx.isNullOrBlank()) {
            return polishPersian(gtx, deepColloquial = deepColloquial) to eng
        }

        // 2. پشتیبان اول: سرور پنل (اگر گوگل مستقیم روی شبکه کاربر اختلال داشت)
        val srv = translateViaPanelServer(cleaned, eng, deepColloquial = deepColloquial)
        if (srv != null && srv.first.isNotBlank()) {
            return srv.first to eng
        }

        // 3. پشتیبان دوم: Microsoft Edge Translator
        val ms = translateMicrosoft(cleaned)
        if (!ms.isNullOrBlank()) {
            return polishPersian(ms, deepColloquial = deepColloquial) to eng
        }

        return "" to "failed"
    }

    private fun translateViaPanelServer(text: String, engine: String, deepColloquial: Boolean): Pair<String, String>? {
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
                if (tr.isNotBlank() && tr.any { it in '\u0600'..'\u06FF' }) {
                    polishPersian(tr, deepColloquial = deepColloquial) to normalizeEngineKey(engine)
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

    private fun translateGoogleGtx(line: String): String? {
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

    private fun polishPersian(input: String, deepColloquial: Boolean): String {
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

        // حذف لحن دستوری و خشک برای هر دو موتور (طبیعی‌سازی پایه)
        s = s.replace(Regex("^آیا\\s+"), "")
        s = s.replace(Regex("\\s+آیا\\s+"), " ")
        val naturalBase = listOf(
            "با آن، مرد" to "ولش کن بابا", "آسیب ناپذیر" to "آسیب‌ناپذیر",
            "لطفا ترک میکنی؟" to "بی‌زحمت می‌ری بیرون؟", "لطفاً ترک می‌کنی؟" to "بی‌زحمت می‌ری بیرون؟",
            "ترک می‌کنی؟" to "می‌ری بیرون؟", "ترک میکنی؟" to "می‌ری بیرون؟",
            "مرا تنها بگذار" to "تنهام بذار", "من را تنها بگذار" to "تنهام بذار",
            "مرا ببخش" to "ببخشید", "مرا ببخشید" to "ببخشید",
            "من متاسفم" to "ببخشید", "من متأسفم" to "ببخشید",
            "خیلی متاسفم" to "خیلی ببخشید", "خیلی متأسفم" to "خیلی ببخشید",
            "ممنون هستم" to "ممنونم", "تشکر می‌کنم" to "ممنونم", "خداحافظی می‌کنم" to "خداحافظ",
            "چه خبر است" to "چه خبره", "چطور هستی" to "چطوری", "حالت چطور است" to "حالت چطوره",
            "خوب هستی؟" to "خوبی؟", "خوب هستم" to "خوبم", "آماده هستی؟" to "آماده‌ای؟", "آماده هستم" to "آماده‌ام",
            "کجا هستی" to "کجایی", "کجا هستید" to "کجایید",
            "درست است" to "درسته", "ممکن است" to "ممکنه", "لازم است" to "لازمه",
            "کافی است" to "کافیه", "مشخص است" to "مشخصه", "واضح است" to "واضحه",
            "عجله کن" to "زود باش", "مراقب باش" to "حواست باشه",
            "مشکلی نیست" to "اشکالی نداره",
            "می‌باشد" to "هست", "نمی‌باشد" to "نیست",
            "در حال حاضر" to "الان", "هم‌اکنون" to "الان", "اکنون" to "الان",
            "تا به حال" to "تاحالا", "زیرا که" to "چون", "چرا که" to "چون", "زیرا " to "چون ",
            "بسیار " to "خیلی ", "نیز " to "هم ", "اگرچه " to "با اینکه ",
            "چه چیزی" to "چی", "چه کسی" to "کی", "هیچ چیز" to "هیچی", "همه چیز" to "همه‌چی",
            "چگونه" to "چطوری", "چیست" to "چیه", "کیست" to "کیه",
            "شده است" to "شده", "کرده است" to "کرده", "رفته است" to "رفته",
            "آمده است" to "اومده", "گفته است" to "گفته", "دیده است" to "دیده",
            "مرده است" to "مرده", "مانده است" to "مونده", "خورده است" to "خورده",
            "داده است" to "داده", "گرفته است" to "گرفته", "نشسته است" to "نشسته",
            "این است" to "اینه", "آن است" to "اونه",
            "به نظر می‌رسد" to "به نظر میاد", "به نظر می‌آید" to "به نظر میاد",
            "اما اگر" to "ولی اگه", "در مورد " to "دربارهٔ "
        )
        for ((from, to) in naturalBase) {
            s = s.replace(from, to)
        }

        // محاوره‌سازی کامل و روان برای مترجم ۱
        if (deepColloquial) {
            val colloquialPhrases = listOf(
                "مرا " to "منو ", " مرا" to " منو",
                "به من " to "بهم ", "به تو " to "بهت ", "به او " to "بهش ",
                "به ما " to "بهمون ", "به شما " to "بهتون ", "به آن‌ها " to "بهشون ", "به آنها " to "بهشون ",
                "از من " to "ازم ", "از تو " to "ازت ", "از او " to "ازش ", "از آن‌ها " to "ازشون ", "از آنها " to "ازشون ",
                "با من " to "بهام ", "با او " to "باهاش ", "با تو " to "باهات ", "با آن‌ها " to "باهاشون ", "با آنها " to "باهاشون ",
                "برای من " to "واسم ", "برای تو " to "واست ", "برای او " to "واسش ",
                "به خاطر " to "واسه ", "برای چه " to "واسه چی ", "برای این" to "واسه این",
                "آن را" to "اونو", "این را" to "اینو", "او را" to "اونو", "تو را" to "تورو",
                "ما را" to "مارو", "شما را" to "شمارو", "آن‌ها را" to "اونارو", "این‌ها را" to "اینارو",
                "خود را" to "خودشو", "آن‌ها" to "اونا", "این‌ها" to "اینا", "آنها" to "اونا", "اینها" to "اینا",
                "او " to "اون ", "اگر " to "اگه ", "دیگر " to "دیگه ", "آنجا" to "اونجا", "واقعاً؟" to "جدی؟",
                "برگرداند" to "برگردوند", "می‌رساند" to "می‌رسونه", "رساند" to "رسوند",
                "بماند" to "بمونه", "می‌ماند" to "می‌مونه", "بخواند" to "بخونه", "می‌خواند" to "می‌خونه",
                "بتواند" to "بتونه", "نتواند" to "نتونه", "بخواهد" to "بخواد", "نخواهد" to "نخواد",
                "بگوید" to "بگه", "نگوید" to "نگه", "برود" to "بره", "نرود" to "نره",
                "بیاید" to "بیاد", "نیاید" to "نیاد", "بدهد" to "بده", "می‌دهد" to "می‌ده", "می‌دهند" to "می‌دن",
                "بگیرد" to "بگیره", "می‌گیرد" to "می‌گیره", "ببیند" to "ببینه", "می‌بیند" to "می‌بینه",
                "بشنود" to "بشنوه", "می‌شنود" to "می‌شنوه", "بفهمد" to "بفهمه", "می‌فهمد" to "می‌فهمه",
                "بداند" to "بدونه", "نداند" to "ندونه", "بشود" to "بشه", "نشود" to "نشه",
                "بکند" to "بکنه", "نکند" to "نکنه", "بزند" to "بزنه", "می‌زند" to "می‌زنه",
                "بکشد" to "بکشه", "می‌کشد" to "می‌کشه", "بنشیند" to "بشینه", "می‌نشیند" to "می‌شینه",
                "می‌خواهم" to "می‌خوام", "می‌خواهی" to "می‌خوای", "می‌خواهد" to "می‌خواد", "می‌خواهند" to "می‌خوان",
                "نمی‌خواهم" to "نمی‌خوام", "نمی‌خواهی" to "نمی‌خوای", "نمی‌خواهد" to "نمی‌خواد", "نمی‌خواهند" to "نمی‌خوان",
                "می‌توانم" to "می‌تونم", "می‌توانی" to "می‌تونی", "می‌تواند" to "می‌تونه", "می‌توانند" to "می‌تونن",
                "نمی‌توانم" to "نمی‌تونم", "نمی‌توانی" to "نمی‌تونی", "نمی‌تواند" to "نمی‌تونه", "نمی‌توانند" to "نمی‌تونن",
                "می‌دانم" to "می‌دونم", "می‌دانی" to "می‌دونی", "می‌داند" to "می‌دونه", "می‌دانند" to "می‌دونن",
                "نمی‌دانم" to "نمی‌دونم", "نمی‌دانی" to "نمی‌دونی", "نمی‌داند" to "نمی‌دونه", "نمی‌دانند" to "نمی‌دونن",
                "می‌شود" to "می‌شه", "می‌شوند" to "می‌شن", "نمی‌شود" to "نمی‌شه",
                "می‌کند" to "می‌کنه", "می‌کنند" to "می‌کنن", "نمی‌کند" to "نمی‌کنه",
                "می‌گویم" to "می‌گم", "می‌گویی" to "می‌گی", "می‌گوید" to "می‌گه", "می‌گویند" to "می‌گن",
                "می‌روم" to "می‌رم", "می‌روی" to "می‌ری", "می‌رود" to "می‌ره", "می‌روند" to "می‌رن",
                "می‌آیم" to "میام", "می‌آیی" to "میای", "می‌آید" to "میاد", "می‌آیند" to "میان",
                "می‌گذارم" to "می‌ذارم", "می‌گذارد" to "می‌ذاره", "بگذار" to "بذار", "بگذارید" to "بذارید",
                "می‌برد" to "می‌بره", "می‌آورد" to "میاره",
                "دارد" to "داره", "ندارد" to "نداره", "دارند" to "دارن", "ندارند" to "ندارن",
                "صدق کند" to "صدق کنه", "صدق می‌کند" to "صدق می‌کنه",
                "ادعا می‌کنند که" to "ادعا می‌کنن که", "تلاش می‌کنند" to "سعی می‌کنن",
                " را " to " رو "
            )
            for ((from, to) in colloquialPhrases) {
                s = s.replace(from, to)
            }
            s = Regex("([\\u0600-\\u06FF])\\s+است([؟!.،]*)$").replace(s) { m ->
                val ch = m.groupValues[1]
                val punc = m.groupValues[2]
                if (ch == "ه" || ch == "ا" || ch == "و") "${ch}\u200Cست$punc" else "${ch}ه$punc"
            }
        }
        return s.replace(Regex("[ \\t]+"), " ").trim()
    }
}