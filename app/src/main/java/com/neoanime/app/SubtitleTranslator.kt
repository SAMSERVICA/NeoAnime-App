package com.neoanime.app

import android.content.Context
import android.net.Uri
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
    enum class SubEngine { GOOGLE, MYMEMORY }

    private data class Cue(
        val startTs: String,
        val endTs: String,
        val startMs: Long,
        val endMs: Long,
        var text: String
    )

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val aiHttp = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile private var aiDisabledForSession = false
    @Volatile private var myMemoryExhausted = false

    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }

    fun translateUrlSync(
        context: Context,
        subUrl: String,
        referer: String,
        engine: SubEngine = SubEngine.GOOGLE
    ): Pair<File?, String> {
        val cacheTag = if (engine == SubEngine.MYMEMORY) "mm" else "gg"
        val cached = File(context.cacheDir, "sub_fa_${cacheTag}_${md5(subUrl)}.vtt")
        if (cached.exists() && cached.length() > 20) return cached to cacheTag

        val req = Request.Builder().url(subUrl).header("User-Agent", AnimeScraper.UA).header("Referer", referer).build()
        val raw = AnimeScraper.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null to "err"
            resp.body?.string() ?: return null to "err"
        }
        return translateRawToFile(context, raw, subUrl, engine)
    }

    fun translateLocalUriSync(
        context: Context,
        uri: Uri,
        engine: SubEngine = SubEngine.GOOGLE
    ): Pair<File?, String> {
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        } ?: return null to "err"
        return translateRawToFile(context, raw, uri.toString() + "_" + raw.length, engine)
    }

    private fun translateRawToFile(
        context: Context,
        raw: String,
        keySeed: String,
        engine: SubEngine
    ): Pair<File?, String> {
        val parsed = parseCues(raw)
        if (parsed.isEmpty()) return null to "err"
        val cues = mergeBrokenCues(parsed)

        var usedAiCount = 0
        var usedMmCount = 0
        val prevBuffer = ArrayList<String>()

        val maxLines = if (engine == SubEngine.MYMEMORY) 4 else 12
        val maxChars = if (engine == SubEngine.MYMEMORY) 350 else 750

        var i = 0
        while (i < cues.size) {
            val chunk = ArrayList<Cue>()
            var chars = 0
            while (i < cues.size && chunk.size < maxLines) {
                val len = cues[i].text.length + 1
                if (chunk.isNotEmpty() && chars + len > maxChars) break
                chunk.add(cues[i])
                chars += len
                i++
            }
            val srcLines = chunk.map { it.text }

            val aiLines = translateBatchViaAi(srcLines, prevBuffer.takeLast(5))
            val finalLines = when {
                aiLines != null -> {
                    usedAiCount++
                    aiLines
                }
                engine == SubEngine.MYMEMORY -> {
                    val mmLines = translateBatchMyMemory(srcLines)
                    if (mmLines != null) {
                        usedMmCount++
                        mmLines.map { polishPersian(it, colloquial = true) }
                    } else {
                        translateBatchGoogle(srcLines).map { polishPersian(it, colloquial = true) }
                    }
                }
                else -> {
                    translateBatchGoogle(srcLines).map { polishPersian(it, colloquial = true) }
                }
            }

            for (k in chunk.indices) {
                chunk[k].text = finalLines.getOrElse(k) { chunk[k].text }
            }
            prevBuffer.addAll(srcLines)
        }

        val usedTag = when {
            usedAiCount > 0 -> "ai"
            usedMmCount > 0 -> "mymemory"
            else -> "google"
        }
        val outFile = File(context.cacheDir, "sub_fa_${usedTag}_${md5(keySeed)}.vtt")
        val sb = StringBuilder("WEBVTT\n\n")
        cues.forEachIndexed { idx, cue ->
            sb.append("${idx + 1}\n${cue.startTs} --> ${cue.endTs}\n\u200F${cue.text}\n\n")
        }
        outFile.writeText(sb.toString(), Charsets.UTF_8)
        return outFile to usedTag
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
            val rules = listOf(
                "می\u200Cخواهم" to "می\u200Cخوام",
                "می\u200Cخواهی" to "می\u200Cخوای",
                "می\u200Cخواهد" to "می\u200Cخواد",
                "می\u200Cخواهیم" to "می\u200Cخوایم",
                "می\u200Cخواهید" to "می\u200Cخواید",
                "می\u200Cخواهند" to "می\u200Cخوان",
                "نمی\u200Cخواهم" to "نمی\u200Cخوام",
                "نمی\u200Cخواهی" to "نمی\u200Cخوای",
                "نمی\u200Cخواهد" to "نمی\u200Cخواد",
                "می\u200Cتوانم" to "می\u200Cتونم",
                "می\u200Cتوانی" to "می\u200Cتونی",
                "می\u200Cتواند" to "می\u200Cتونه",
                "می\u200Cتوانیم" to "می\u200Cتونیم",
                "می\u200Cتوانند" to "می\u200Cتونن",
                "نمی\u200Cتوانم" to "نمی\u200Cتونم",
                "نمی\u200Cتوانی" to "نمی\u200Cتونی",
                "نمی\u200Cتواند" to "نمی\u200Cتونه",
                "نمی\u200Cتوانیم" to "نمی\u200Cتونیم",
                "نمی\u200Cتوانند" to "نمی\u200Cتونن",
                "می\u200Cدانم" to "می\u200Cدونم",
                "می\u200Cدانی" to "می\u200Cدونی",
                "می\u200Cداند" to "می\u200Cدونه",
                "می\u200Cدانیم" to "می\u200Cدونیم",
                "می\u200Cدانند" to "می\u200Cدونن",
                "نمی\u200Cدانم" to "نمی\u200Cدونم",
                "نمی\u200Cدانی" to "نمی\u200Cدونی",
                "نمی\u200Cداند" to "نمی\u200Cدونه",
                "نمی\u200Cدانیم" to "نمی\u200Cدونیم",
                "نمی\u200Cدانند" to "نمی\u200Cدونن",
                "می\u200Cروم" to "می\u200Cرم",
                "می\u200Cروی" to "می\u200Cری",
                "می\u200Cرود" to "می\u200Cره",
                "می\u200Cرویم" to "می\u200Cریم",
                "می\u200Cروید" to "می\u200Cرید",
                "می\u200Cروند" to "می\u200Cرن",
                "می\u200Cآیم" to "میام",
                "می\u200Cآیی" to "میای",
                "می\u200Cآید" to "میاد",
                "نمی\u200Cآیم" to "نمیام",
                "نمی\u200Cآیی" to "نمیای",
                "نمی\u200Cآید" to "نمیاد",
                "می\u200Cگویم" to "می\u200Cگم",
                "می\u200Cگویی" to "می\u200Cگی",
                "می\u200Cگوید" to "می\u200Cگه",
                "می\u200Cگویند" to "می\u200Cگن",
                "می\u200Cشود" to "می\u200Cشه",
                "می\u200Cشوند" to "می\u200Cشن",
                "نمی\u200Cشود" to "نمی\u200Cشه",
                "نمی\u200Cشوند" to "نمی\u200Cشن",
                "می\u200Cکند" to "می\u200Cکنه",
                "می\u200Cکنند" to "می\u200Cکنن",
                "نمی\u200Cکند" to "نمی\u200Cکنه",
                "بیایم" to "بیام",
                "بیایی" to "بیای",
                "بیاید" to "بیاد",
                "بروم" to "برم",
                "بروی" to "بری",
                "برود" to "بره",
                "برویم" to "بریم",
                "بگذار" to "بذار",
                "بگذارم" to "بذارم",
                "بگذارد" to "بذاره",
                "آن\u200Cها" to "اونا",
                "این\u200Cها" to "اینا",
                "آنها" to "اونا",
                "اینها" to "اینا",
                "چیست" to "چیه",
                "کیست" to "کیه",
                "آنجا" to "اونجا",
                "اگر" to "اگه",
                "دیگر" to "دیگه"
            )
            for ((from, to) in rules) {
                s = Regex("(?<![\\u0600-\\u06FF\\u200C])${Regex.escape(from)}(?![\\u0600-\\u06FF\\u200C])")
                    .replace(s, to)
            }
        }
        return s.replace(Regex("[ \\t]+"), " ").trim()
    }

    private fun translateBatchViaAi(lines: List<String>, prevContext: List<String>): List<String>? {
        if (aiDisabledForSession) return null
        return try {
            val url = "${RemoteConfig.panelBaseUrl()}/api/translate-subs"
            val body = JSONObject()
                .put("lines", JSONArray(lines))
                .put("context", JSONArray(prevContext))
            val req = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", AnimeScraper.UA)
                .build()
            aiHttp.newCall(req).execute().use { resp ->
                if (resp.code == 404 || resp.code == 503) {
                    aiDisabledForSession = true
                    return null
                }
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: "{}")
                val arr = obj.optJSONArray("lines") ?: return null
                if (arr.length() != lines.size) return null
                (0 until arr.length()).map { arr.optString(it, lines[it]) }
            }
        } catch (_: Exception) {
            aiDisabledForSession = true
            null
        }
    }

    private fun translateBatchMyMemory(lines: List<String>): List<String>? {
        if (myMemoryExhausted || lines.isEmpty()) return null
        return try {
            val joined = lines.joinToString("\n")
            if (joined.length > 420) return null
            val q = URLEncoder.encode(joined, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$q&langpair=en|fa"
            val req = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA).build()
            val body = AnimeScraper.http.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    myMemoryExhausted = true
                    return null
                }
                if (!resp.isSuccessful) return null
                resp.body?.string() ?: return null
            }
            val obj = JSONObject(body)
            if (obj.optBoolean("quotaFinished", false)) {
                myMemoryExhausted = true
                return null
            }
            if (obj.optInt("responseStatus", 0) != 200) return null
            val txt = obj.optJSONObject("responseData")?.optString("translatedText", "") ?: return null
            if (txt.isBlank() || txt.contains("MYMEMORY WARNING", ignoreCase = true)) {
                myMemoryExhausted = true
                return null
            }
            val out = txt.trim().split("\n").map { it.trim() }
            if (out.size == lines.size) out else null
        } catch (_: Exception) {
            null
        }
    }

    private fun translateSingleGoogle(line: String): String = try {
        val q = URLEncoder.encode(line, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=fa&dt=t&q=$q"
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
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=fa&dt=t&q=$q"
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
