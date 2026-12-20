package com.neoanime.app

import android.content.Context
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

object SubtitleTranslator {
    private data class Cue(val ts: String, var text: String)

    private fun md5(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun translateUrlSync(context: Context, subUrl: String, referer: String): ByteArray? {
        val cacheFile = File(context.cacheDir, "sub_fa_${md5(subUrl)}.vtt")
        if (cacheFile.exists() && cacheFile.length() > 20) {
            return cacheFile.readBytes()
        }

        val req = Request.Builder()
            .url(subUrl)
            .header("User-Agent", AnimeScraper.UA)
            .header("Referer", referer)
            .build()

        val raw = AnimeScraper.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string() ?: return null
        }

        val cues = parseCues(raw)
        if (cues.isEmpty()) return raw.toByteArray(Charsets.UTF_8)

        val batchSize = 25
        var i = 0
        while (i < cues.size) {
            val end = minOf(i + batchSize, cues.size)
            val chunk = cues.subList(i, end)
            val translated = translateBatch(chunk.map { it.text })
            for (k in chunk.indices) {
                chunk[k].text = translated.getOrElse(k) { chunk[k].text }
            }
            i = end
        }

        val vttFa = buildVtt(cues)
        cacheFile.writeText(vttFa, Charsets.UTF_8)
        return vttFa.toByteArray(Charsets.UTF_8)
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
            val ts = lines[tsIdx].replace(",", ".")
            val txt = lines.drop(tsIdx + 1).joinToString(" ").replace(Regex("<[^>]+>"), "").trim()
            if (txt.isNotEmpty()) list.add(Cue(ts, txt))
        }
        return list
    }

    private fun translateBatch(lines: List<String>): List<String> {
        return try {
            val joined = lines.joinToString("\n")
            val q = URLEncoder.encode(joined, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=fa&dt=t&q=$q"
            val req = Request.Builder().url(url).header("User-Agent", AnimeScraper.UA).build()
            val body = AnimeScraper.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return lines
                resp.body?.string() ?: return lines
            }
            val root = JSONArray(body)
            val sentences = root.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                sb.append(sentences.getJSONArray(i).getString(0))
            }
            val outLines = sb.toString().split("\n")
            if (outLines.size == lines.size) outLines else lines.indices.map { outLines.getOrElse(it) { lines[it] } }
        } catch (_: Exception) {
            lines
        }
    }

    private fun buildVtt(cues: List<Cue>): String {
        val sb = StringBuilder("WEBVTT\n\n")
        cues.forEachIndexed { idx, cue ->
            sb.append("${idx + 1}\n")
            sb.append("${cue.ts}\n")
            sb.append("\u202B${cue.text}\u202C\n\n")
        }
        return sb.toString()
    }
}
