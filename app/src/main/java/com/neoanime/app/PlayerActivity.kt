package com.neoanime.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.webkit.*
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import java.io.ByteArrayInputStream

class PlayerActivity : ComponentActivity() {
    private lateinit var webView: WebView
    @Volatile private var detectedVideoUrl: String? = null

    private val adKeywords = listOf(
        "doubleclick", "googlesyndication", "popads", "popcash", "adsterra",
        "exoclick", "propellerads", "hilltopads", "mgid", "taboola", "adnxs",
        "outbrain", "juicyads", "trafficjunky", "acscdn", "onclickalgo"
    )

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val embedUrl = intent.getStringExtra("embed_url") ?: return finish()
        val referer = intent.getStringExtra("referer") ?: embedUrl
        val title = intent.getStringExtra("title") ?: "KuroStream"
        val subtitlesEnabled = intent.getBooleanExtra("subtitles_enabled", true)

        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        webView = WebView(this)
        root.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val dlBtn = Button(this).apply {
            text = "⬇ دانلود"
            setBackgroundColor(Color.parseColor("#CC00E5FF"))
            setTextColor(Color.parseColor("#05070E"))
            visibility = View.GONE
            setOnClickListener {
                val vid = detectedVideoUrl
                if (vid != null) {
                    val safeName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    enqueueDownload(vid, "$safeName.mp4", referer)
                    Toast.makeText(this@PlayerActivity, "دانلود ویدیو شروع شد", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val btnParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply { setMargins(0, 24, 24, 0) }
        root.addView(dlBtn, btnParams)
        setContentView(root)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString()?.lowercase() ?: return false
                if (adKeywords.any { u.contains(it) }) return true
                return false
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                val low = url.lowercase()

                if (adKeywords.any { low.contains(it) }) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }

                if (low.contains(".mp4") || low.contains(".m3u8")) {
                    detectedVideoUrl = url
                    runOnUiThread { dlBtn.visibility = View.VISIBLE }
                }

                if (subtitlesEnabled && (low.contains(".vtt") || low.contains(".srt"))) {
                    runOnUiThread {
                        Toast.makeText(this@PlayerActivity, "در حال ترجمه زیرنویس به فارسی...", Toast.LENGTH_SHORT).show()
                    }
                    try {
                        val faBytes = SubtitleTranslator.translateUrlSync(applicationContext, url, referer)
                        if (faBytes != null) {
                            val headers = mapOf("Access-Control-Allow-Origin" to "*")
                            return WebResourceResponse("text/vtt", "utf-8", 200, "OK", headers, ByteArrayInputStream(faBytes))
                        }
                    } catch (_: Exception) {
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val cleanJs = "(function(){var s=document.createElement('style');s.innerHTML='header,footer,.sidebar,.ads,[class*=banner],[id*=ads]{display:none!important;}';document.head.appendChild(s);window.open=function(){return null;};})();"
                view?.evaluateJavascript(cleanJs, null)
            }
        }

        webView.loadUrl(embedUrl, mapOf("Referer" to referer))
    }

    private fun enqueueDownload(url: String, fileName: String, referer: String) {
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .addRequestHeader("Referer", referer)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        dm.enqueue(req)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
