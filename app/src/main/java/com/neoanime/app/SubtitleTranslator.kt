package com.neoanime.app

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object SubtitleTranslator {
    private data class Cue(
        val startTs: String,
        val endTs: String,
        val startMs: Long,
        val endMs: Long,
        var text: String
    )

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val llmHttp = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    @Volatile private var llmFailCount = 0
    @Volatile private var llmCooldownUntil = 0L

    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }

    fun translateLiveLine(englishText: String, useFreeLlm: Boolean = true): String {
        val cleaned = englishText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isBlank()) return ""

        if (useFreeLlm && System.currentTimeMillis() > llmCooldownUntil) {
            val llmOut = translateViaFreeLlm(cleaned)
            if (!llmOut.isNullOrBlank()) {
                llmFailCount = 0
                return polishPersian(llmOut, colloquial = false)
            } else {
                llmFailCount++
                if (llmFailCount >= 2) {
                    llmCooldownUntil = System.currentTimeMillis() + 60_000L
                    llmFailCount = 0
                }
            }
        }

        val translated = translateSingleGoogle(cleaned)
        return polishPersian(translated, colloquial = true)
    }

    private fun translateViaFreeLlm(englishLine: String): String? = try {
        val sys = "تو مترجم حرفه‌ای زیرنویس انیمه به فارسی هستی. دیالوگ انگلیسی را به فارسی کاملاً محاوره‌ای، طبیعی و خودمونی (مثل حرف زدن واقعی در تهران، نه کتابی و نه ماشینی) ترجمه کن. مثلاً به جای «ما هرگز پیش از این راه نرفته‌ایم» بنویس «ما تاحالا هیچ‌وقت راه نرفتیم». فقط خود جمله فارسی را برگردان، بدون توضیح و بدون گیومه."
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content", sys))
            .put(JSONObject().put("role", "user").put("content", englishLine))
        val body = JSONObject()
            .put("model", "openai")
            .put("temperature", 0.25)
            .put("messages", msgs)
        val req = Request.Builder()
            .url("https://text.pollinations.ai/openai")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", AnimeScraper.UA)
            .build()
        llmHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string() ?: return null
            val content = JSONObject(raw)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                ?.trim()
                ?.trim('"', '«', '»', '\'')
                ?.replace("\n", " ")
                ?: return null
            val hasPersian = content.any { it in '\u0600'..'\u06FF' }
            if (!hasPersian || content.length > englishLine.length * 4 + 45) return null
            content
        }
    } catch (_: Exception) {
        null
    }

    fun translateUrlSync(context: Context, subUrl: String, referer: String): File? {
        val cached = File(context.cacheDir, "sub_fa_auto_v6_${md5(subUrl)}.vtt")
        if (cached.exists() && cached.length() > 20) return cached

        val req = Request.Builder().url(subUrl).header("User-Agent", AnimeScraper.UA).header("Referer", referer).build()
        val raw = AnimeScraper.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string() ?: return null
        }
        val parsed = parseCues(raw)
        if (parsed.isEmpty()) return null
        val cues = mergeBrokenCues(parsed)

        var i = 0
        while (i < cues.size) {
            val chunk = ArrayList<Cue>()
            var chars = 0
            while (i < cues.size && chunk.size < 12) {
                val len = cues[i].text.length + 1
                if (chunk.isNotEmpty() && chars + len > 750) break
                chunk.add(cues[i])
                chars += len
                i++
            }
            val srcLines = chunk.map { it.text }
            val translated = translateBatchGoogle(srcLines).map { polishPersian(it, colloquial = true) }
            for (k in chunk.indices) {
                chunk[k].text = translated.getOrElse(k) { chunk[k].text }
            }
        }

        val sb = StringBuilder("WEBVTT\n\n")
        cues.forEachIndexed { idx, cue ->
            sb.append("${idx + 1}\n${cue.startTs} --> ${cue.endTs}\n\u200F${cue.text}\n\n")
        }
        cached.writeText(sb.toString(), Charsets.UTF_8)
        return cached
    }

    private fun parseTsMs(ts: String): Long = try {
        val clean = ts.trim().replace(",", ".")
        val parts = clean.split(":")
        val secParts = parts.last().split(".")
        val ms = secParts.getOrElse(1) { "0" }.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        val s = secParts[0].toLongOrNull() ?: 0L
        val m = if (parts.size >= 2) parts[parts.size - 2].toLongOrNull() ?: 0L else 0L
        val h = if (parts.size >= 3) parts[0].toLongOrNull() ?: 0L else 0L
        ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    } catch (_: Exception) {
        -1L
    }

    private fun parseCues(raw: String): MutableList<Cue> {
        val clean = raw.replace("\r\n", "\n").replace("\r", "\n").removePrefix("\uFEFF")
        val blocks = clean.trim().split(Regex("\n{2,}"))
        val list = ArrayList<Cue>()
        for (block in blocks) {
            val lines = block.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines[0].uppercase().startsWith("WEBVTT") || lines[0].uppercase().startsWith("NOTE")) continue
            val tsIdx = lines.indexOfFirst { it.contains("-->") }
            if (tsIdx == -1) continue
            val tsParts = lines[tsIdx].split("-->")
            if (tsParts.size < 2) continue
            val startTs = tsParts[0].trim().replace(",", ".")
            val endTs = tsParts[1].trim().split(Regex("\\s+")).first().replace(",", ".")
            val txt = lines.drop(tsIdx + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\{[^}]+\\}"), "")
                .replace(Regex("[ \\t]+"), " ")
                .trim()
            if (txt.isNotEmpty()) {
                list.add(Cue(startTs, endTs, parseTsMs(startTs), parseTsMs(endTs), txt))
            }
        }
        return list
    }

    private fun endsSentence(txt: String): Boolean {
        val t = txt.trimEnd()
        if (t.isEmpty()) return true
        val last = t.last()
        if (last == '.' || last == '!' || last == '?' || last == '…' || last == '؟' || last == '。') return true
        return t.endsWith(".\"") || t.endsWith("!\"") || t.endsWith("?\"") || t.endsWith(".)")
    }

    private fun mergeBrokenCues(cues: List<Cue>): MutableList<Cue> {
        val out = ArrayList<Cue>()
        var idx = 0
        while (idx < cues.size) {
            val first = cues[idx]
            var combined = first.text.trim()
            var endTs = first.endTs
            var endMs = first.endMs
            var count = 1

            while (idx + 1 < cues.size && count < 3 && !endsSentence(combined)) {
                val next = cues[idx + 1]
                if (next.text.trimStart().startsWith("-") || combined.trimStart().startsWith("-")) break
                val gap = if (endMs >= 0 && next.startMs >= 0) next.startMs - endMs else 9999L
                if (gap > 750L || gap < -200L) break
                if (combined.length + next.text.length > 130) break

                combined = "$combined ${next.text.trim()}"
                endTs = next.endTs
                endMs = next.endMs
                count++
                idx++
            }
            out.add(Cue(first.startTs, endTs, first.startMs, endMs, combined))
            idx++
        }
        return out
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
        s = Regex("([\\u0600-\\u06FF])\\s+(ترین)(?![\\u0600-\\u06FF])")
            .replace(s) { m -> "${m.groupValues[1]}\u200C${m.groupValues[2]}" }

        if (colloquial) {
            // حذف «آیا» از ابتدای جملات پرسشی و تبدیل عبارت‌های کتابی به گفتاری
            s = s.replace(Regex("^آیا\\s+"), "")
            val phrases = listOf(
                "هرگز پیش از این" to "تاحالا هیچ‌وقت",
                "پیش از این" to "تاحالا",
                "تا به حال" to "تاحالا",
                "دست در دست هم" to "دست تو دست هم",
                "دست در دست" to "دست تو دست",
                "به نظر می‌رسد" to "به نظر میاد",
                "به نظر می‌آید" to "به نظر میاد",
                "چه چیزی" to "چی",
                "چه کسی" to "کی",
                "هیچ چیز" to "هیچی",
                "همه چیز" to "همه‌چی",
                "چرا که" to "چون",
                "در حال حاضر" to "الان",
                "هم‌اکنون" to "الان",
                "به این دلیل" to "برای همین",
                "آن را" to "اونو",
                "این را" to "اینو",
                "او را" to "اونو",
                "تو را" to "تورو",
                "ما را" to "مارو",
                "شما را" to "شمارو",
                "آن‌ها را" to "اونارو",
                "این‌ها را" to "اینارو"
            )
            for ((from, to) in phrases) {
                s = s.replace(from, to)
            }

            // تبدیل ماضی نقلی کتابی (رفته ایم / نکرده ام / گفته است) به محاوره روان (رفتیم / نکردم / گفته)
            val stems = "ن?رفته|ن?آمده|ن?کرده|ن?شده|ن?دیده|ن?گفته|ن?خورده|ن?بوده|ن?داشته|ن?خواسته|ن?توانسته|ن?دانسته|ن?گرفته|ن?آورده|ن?مانده|ن?نشسته|ن?شنیده|ن?فهمیده|ن?رسیده|ن?کشیده|ن?زده|ن?داده|ن?برده|ن?گذاشته|ن?یافته"
            s = Regex("(?<![\\u0600-\\u06FF\\u200C])($stems)[\\s\\u200C]+(ام|ای|ایم|اید|اند|است)(?![\\u0600-\\u06FF\\u200C])")
                .replace(s) { m ->
                    val stem = m.groupValues[1]
                    val tail = m.groupValues[2]
                    val base = stem.dropLast(1)
                    when (tail) {
                        "ام" -> "${base}م"
                        "ای" -> "${base}ی"
                        "ایم" -> "${base}یم"
                        "اید" -> "${base}ید"
                        "اند" -> "${base}ن"
                        "است" -> stem
                        else -> m.value
                    }
                }

            val words = listOf(
                "می\u200Cخواهم" to "می\u200Cخوام", "می\u200Cخواهی" to "می\u200Cخوای", "می\u200Cخواهد" to "می\u200Cخواد",
                "می\u200Cخواهیم" to "می\u200Cخوایم", "می\u200Cخواهید" to "می\u200Cخواید", "می\u200Cخواهند" to "می\u200Cخوان",
                "نمی\u200Cخواهم" to "نمی\u200Cخوام", "نمی\u200Cخواهی" to "نمی\u200Cخوای", "نمی\u200Cخواهد" to "نمی\u200Cخواد",
                "می\u200Cتوانم" to "می\u200Cتونم", "می\u200Cتوانی" to "می\u200Cتونی", "می\u200Cتواند" to "می\u200Cتونه",
                "می\u200Cتوانیم" to "می\u200Cتونیم", "می\u200Cتوانند" to "می\u200Cتونن",
                "نمی\u200Cتوانم" to "نمی\u200Cتونم", "نمی\u200Cتوانی" to "نمی\u200Cتونی", "نمی\u200Cتواند" to "نمی\u200Cتونه",
                "نمی\u200Cتوانیم" to "نمی\u200Cتونیم", "نمی\u200Cتوانند" to "نمی\u200Cتونن",
                "می\u200Cدانم" to "می\u200Cدونم", "می\u200Cدانی" to "می\u200Cدونی", "می\u200Cداند" to "می\u200Cدونه",
                "می\u200Cدانیم" to "می\u200Cدونیم", "می\u200Cدانند" to "می\u200Cدونن",
                "نمی\u200Cدانم" to "نمی\u200Cدونم", "نمی\u200Cدانی" to "نمی\u200Cدونی", "نمی\u200Cداند" to "نمی\u200Cدونه",
                "می\u200Cروم" to "می\u200Cرم", "می\u200Cروی" to "می\u200Cری", "می\u200Cرود" to "می\u200Cره",
                "می\u200Cرویم" to "می\u200Cریم", "می\u200Cروید" to "می\u200Cرید", "می\u200Cروند" to "می\u200Cرن",
                "می\u200Cآیم" to "میام", "می\u200Cآیی" to "میای", "می\u200Cآید" to "میاد",
                "نمی\u200Cآیم" to "نمیام", "نمی\u200Cآیی" to "نمیای", "نمی\u200Cآید" to "نمیاد",
                "می\u200Cگویم" to "می\u200Cگم", "می\u200Cگویی" to "می\u200Cگی", "می\u200Cگوید" to "می\u200Cگه", "می\u200Cگویند" to "می\u200Cگن",
                "می\u200Cشود" to "می\u200Cشه", "می\u200Cشوند" to "می\u200Cشن", "نمی\u200Cشود" to "نمی\u200Cشه", "نمی\u200Cشوند" to "نمی\u200Cشن",
                "می\u200Cکند" to "می\u200Cکنه", "می\u200Cکنند" to "می\u200Cکنن", "نمی\u200Cکند" to "نمی\u200Cکنه",
                "بیایم" to "بیام", "بیایی" to "بیای", "بیاید" to "بیاد",
                "بروم" to "برم", "بروی" to "بری", "برود" to "بره", "برویم" to "بریم",
                "بگذار" to "بذار", "بگذارم" to "بذارم", "بگذارد" to "بذاره",
                "می\u200Cباشد" to "هست", "نمی\u200Cباشد" to "نیست", "می\u200Cباشم" to "هستم",
                "آن\u200Cها" to "اونا", "این\u200Cها" to "اینا", "آنها" to "اونا", "اینها" to "اینا",
                "چیست" to "چیه", "کیست" to "کیه", "آنجا" to "اونجا", "هرگز" to "هیچ‌وقت",
                "بسیار" to "خیلی", "اکنون" to "الان", "زیرا" to "چون", "بنابراین" to "پس",
                "چگونه" to "چطوری", "مرا" to "منو", "اگر" to "اگه", "دیگر" to "دیگه"
            )
            for ((from, to) in words) {
                s = Regex("(?<![\\u0600-\\u06FF\\u200C])${Regex.escape(from)}(?![\\u0600-\\u06FF\\u200C])")
                    .replace(s, to)
            }
        }
        return s.replace(Regex("[ \\t]+"), " ").trim()
    }

    private fun translateSingleGoogle(line: String): String = try {
        val q = URLEncoder.encode(line, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=fa&dt=t&q=$q"
        val req = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA).build()
        val body = AnimeScraper.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return line
            resp.body?.string() ?: return line
        }
        val sentences = JSONArray(body).getJSONArray(0)
        val sb = StringBuilder()
        for (i in 0 until sentences.length()) {
            val part = sentences.optJSONArray(i)?.optString(0, "") ?: ""
            sb.append(part)
        }
        sb.toString().trim().ifBlank { line }
    } catch (_: Exception) {
        line
    }

    private fun translateBatchGoogle(lines: List<String>): List<String> {
        if (lines.isEmpty()) return emptyList()
        if (lines.size == 1) return listOf(translateSingleGoogle(lines[0]))
        return try {
            val q = URLEncoder.encode(lines.joinToString("\n"), "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=fa&dt=t&q=$q"
            val req = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA).build()
            val body = AnimeScraper.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return lines
                resp.body?.string() ?: return lines
            }
            val sentences = JSONArray(body).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val part = sentences.optJSONArray(i)?.optString(0, "") ?: ""
                sb.append(part)
            }
            val out = sb.toString().trim().split("\n").map { it.trim() }
            if (out.size == lines.size) {
                out
            } else {
                val mid = lines.size / 2
                translateBatchGoogle(lines.subList(0, mid)) + translateBatchGoogle(lines.subList(mid, lines.size))
            }
        } catch (_: Exception) {
            lines
        }
    }
}
