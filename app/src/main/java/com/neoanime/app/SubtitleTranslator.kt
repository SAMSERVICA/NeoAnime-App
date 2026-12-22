package com.neoanime.app

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object SubtitleTranslator {
    data class TimedCue(
        val startMs: Long,
        val endMs: Long,
        val startTs: String,
        val endTs: String,
        var text: String
    )

    data class SyncedSubResult(
        val cues: List<TimedCue>,
        val sourceLabel: String
    )

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val subHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(65, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    val ENGINES = listOf(
        "auto" to "خودکار (فارسی آماده + جمینای + پشتیبان)",
        "gemini" to "Gemini AI (محاوره‌ای از پنل)",
        "microsoft" to "Microsoft / Edge (رایگان و روان)",
        "google" to "Google Translate (رایگان)",
        "lingva" to "Lingva (اوپن‌سورس رایگان)",
        "mymemory" to "MyMemory (رایگان)"
    )

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun decodeSmartBytes(raw: ByteArray): String {
        val data = if (raw.size >= 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) {
            try { GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() } } catch (_: Exception) { raw }
        } else raw
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString()
        } catch (_: Exception) {
            try { String(data, Charset.forName("windows-1256")) } catch (_: Exception) { String(data, Charsets.UTF_8) }
        }
    }

    private fun downloadText(url: String, referer: String? = null): String? = try {
        val b = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA)
        if (!referer.isNullOrBlank()) b.header("Referer", referer)
        AnimeScraper.http.newCall(b.build()).execute().use {
            if (!it.isSuccessful) null else it.body?.bytes()?.let { bytes -> decodeSmartBytes(bytes) }
        }
    } catch (_: Exception) {
        null
    }

    fun fetchSyncedPersianSubtitles(
        context: Context,
        animeTitle: String,
        episodeStr: String,
        directSubUrl: String? = null,
        referer: String? = null,
        engine: String = "auto",
        forceRefresh: Boolean = false
    ): SyncedSubResult? {
        val eng = engine.trim().lowercase().ifBlank { "auto" }
        val epInt = episodeStr.trim().toFloatOrNull()?.toInt()?.coerceAtLeast(1) ?: 1
        val seed = (if (!directSubUrl.isNullOrBlank()) directSubUrl else "${animeTitle.lowercase().trim()}_ep_$epInt") + "_$eng"
        val cacheFile = File(context.cacheDir, "sub_v63_${md5(seed)}.vtt")
        val metaFile = File(context.cacheDir, "sub_v63_${md5(seed)}.meta")

        if (!forceRefresh && cacheFile.exists() && cacheFile.length() > 30) {
            val cues = parseTimedCues(cacheFile.readText(Charsets.UTF_8))
            if (cues.isNotEmpty()) {
                val lbl = if (metaFile.exists()) metaFile.readText(Charsets.UTF_8).trim() else "زیرنویس فارسی کش‌شده ✓"
                return SyncedSubResult(cues, lbl)
            }
        }

        // اولویت ۱ و ۲: سرور مدیریت (فارسی آماده Wyzie/OpenSubtitles -> Gemini پنل -> 4 موتور رایگان)
        try {
            val body = JSONObject()
                .put("title", animeTitle)
                .put("episode", epInt)
                .put("season", 1)
                .put("engine", eng)
            if (!directSubUrl.isNullOrBlank()) body.put("sub_url", directSubUrl)
            val req = Request.Builder()
                .url("${RemoteConfig.panelBaseUrl()}/api/subtitles")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .header("User-Agent", AnimeScraper.UA)
                .build()
            subHttp.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string() ?: "{}")
                    val vtt = obj.optString("vtt", "")
                    val src = obj.optString("source", "server")
                    val cues = parseTimedCues(vtt)
                    if (cues.isNotEmpty()) {
                        val lbl = when {
                            src.contains("human_fa") -> "زیرنویس فارسی انسانی ✓"
                            src.contains("gemini") -> "ترجمه هوشمند جمینای (سینک) ✓"
                            src.contains("microsoft") -> "ترجمه Microsoft Edge (سینک) ✓"
                            src.contains("google") -> "ترجمه Google (سینک) ✓"
                            src.contains("lingva") -> "ترجمه Lingva (سینک) ✓"
                            src.contains("mymemory") -> "ترجمه MyMemory (سینک) ✓"
                            else -> "زیرنویس فارسی سینک‌شده ✓"
                        }
                        cacheFile.writeText(vtt, Charsets.UTF_8)
                        metaFile.writeText(lbl, Charsets.UTF_8)
                        return SyncedSubResult(cues, lbl)
                    }
                }
            }
        } catch (_: Exception) {
        }

        // اولویت ۳ (پشتیبان مستقیم داخل اپ): اگر فایل زیرنویس سایت موجود بود
        if (!directSubUrl.isNullOrBlank()) {
            downloadText(directSubUrl, referer)?.let { raw ->
                val parsed = parseTimedCues(raw)
                if (parsed.isNotEmpty()) {
                    val merged = mergeBrokenCues(parsed)
                    translateCuesFallback(merged)
                    saveCache(cacheFile, metaFile, merged, "ترجمه فارسی رایگان (سینک محلی) ✓")
                    return SyncedSubResult(merged, "ترجمه فارسی رایگان (سینک محلی) ✓")
                }
            }
        }
        return null
    }

    private fun saveCache(vttFile: File, metaFile: File, cues: List<TimedCue>, label: String) {
        try {
            val sb = StringBuilder("WEBVTT\n\n")
            cues.forEachIndexed { idx, c -> sb.append("${idx + 1}\n${c.startTs} --> ${c.endTs}\n${c.text}\n\n") }
            vttFile.writeText(sb.toString(), Charsets.UTF_8)
            metaFile.writeText(label, Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun translateCuesFallback(cues: MutableList<TimedCue>) {
        var i = 0
        while (i < cues.size) {
            val chunk = cues.subList(i, (i + 12).coerceAtMost(cues.size))
            val src = chunk.map { it.text }
            val tr = translateBatchGoogle(src) ?: translateMyMemory(src.take(4)) ?: src
            for (k in tr.indices) {
                if (k < chunk.size) chunk[k].text = polishPersian(tr[k])
            }
            i += 12
        }
    }

    private fun translateBatchGoogle(lines: List<String>): List<String>? {
        return try {
            val q = URLEncoder.encode(lines.joinToString("\n"), "UTF-8")
            val raw = downloadText("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=fa&dt=t&q=$q") ?: return null
            val sents = JSONArray(raw).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until sents.length()) sb.append(sents.optJSONArray(i)?.optString(0, "") ?: "")
            val out = sb.toString().trim().split("\n").map { it.trim() }
            if (out.size == lines.size) out else null
        } catch (_: Exception) {
            null
        }
    }

    private fun translateMyMemory(lines: List<String>): List<String>? {
        return try {
            val j = lines.joinToString("\n")
            if (j.length > 400) return null
            val raw = downloadText("https://api.mymemory.translated.net/get?q=${URLEncoder.encode(j, "UTF-8")}&langpair=en|fa") ?: return null
            val obj = JSONObject(raw)
            if (obj.optInt("responseStatus", 0) != 200) return null
            val txt = obj.optJSONObject("responseData")?.optString("translatedText", "") ?: return null
            val out = txt.trim().split("\n").map { it.trim() }
            if (out.size == lines.size) out else null
        } catch (_: Exception) {
            null
        }
    }

    private fun polishPersian(input: String): String {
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
        return s.trim()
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

    private fun parseTimedCues(raw: String): MutableList<TimedCue> {
        val clean = raw.replace("\r\n", "\n").replace("\r", "\n").removePrefix("\uFEFF")
        val blocks = clean.trim().split(Regex("\n{2,}"))
        val list = ArrayList<TimedCue>()
        for (block in blocks) {
            val lines = block.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines[0].uppercase().startsWith("WEBVTT") || lines[0].uppercase().startsWith("NOTE")) continue
            val tsIdx = lines.indexOfFirst { it.contains("-->") }
            if (tsIdx == -1) continue
            val tsParts = lines[tsIdx].split("-->")
            if (tsParts.size < 2) continue
            val startTs = tsParts[0].trim().replace(",", ".")
            val endTs = tsParts[1].trim().split(Regex("\\s+")).first().replace(",", ".")
            val startMs = parseTsMs(startTs)
            val endMs = parseTsMs(endTs)
            if (startMs < 0L || endMs <= startMs) continue
            val txt = lines.drop(tsIdx + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]+>|\\{[^}]+\\}"), "")
                .replace(Regex("[ \\t]+"), " ")
                .trim()
            if (txt.isNotEmpty()) {
                list.add(TimedCue(startMs, endMs, startTs, endTs, txt))
            }
        }
        list.sortBy { it.startMs }
        return list
    }

    private fun endsSentence(txt: String): Boolean {
        val t = txt.trimEnd()
        if (t.isEmpty()) return true
        val last = t.last()
        return last == '.' || last == '!' || last == '?' || last == '…' || last == '؟' || last == '。'
    }

    private fun mergeBrokenCues(cues: List<TimedCue>): MutableList<TimedCue> {
        val out = ArrayList<TimedCue>()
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
                val gap = next.startMs - endMs
                if (gap > 750L || gap < -200L || combined.length + next.text.length > 130) break
                combined = "$combined ${next.text.trim()}"
                endTs = next.endTs
                endMs = next.endMs
                count++
                idx++
            }
            out.add(TimedCue(first.startMs, endMs, first.startTs, endTs, combined))
            idx++
        }
        return out
    }
}
