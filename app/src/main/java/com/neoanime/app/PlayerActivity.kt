package com.neoanime.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.*
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

class PlayerActivity : ComponentActivity() {
    private var exoPlayer: ExoPlayer? = null
    private var snifferWebView: WebView? = null
    private val streamCaptured = AtomicBoolean(false)
    @Volatile
    private var capturedSubtitleUrl: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val epUrl = intent.getStringExtra("ep_url") ?: return finish()
        val title = intent.getStringExtra("title") ?: "KuroStream"
        val subtitlesEnabled = intent.getBooleanExtra("subtitles_enabled", true)

        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        val sniffer = WebView(this).apply {
            alpha = 0.01f
            visibility = View.VISIBLE
            webChromeClient = WebChromeClient()
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString = AnimeScraper.UA
            }
        }.also { snifferWebView = it }
        root.addView(sniffer, FrameLayout.LayoutParams(1, 1))

        val playerView = PlayerView(this).apply {
            useController = true
            setShowSubtitleButton(true)
        }
        root.addView(playerView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val loadingBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#FF0B0E14"))
        }
        val spinner = ProgressBar(this)
        val statusTxt = TextView(this).apply {
            text = "در حال استخراج استریم مستقیم ویدیو..."
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, 24, 0, 0)
        }
        loadingBox.addView(spinner)
        loadingBox.addView(statusTxt)
        root.addView(loadingBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        setContentView(root)

        fun startNativePlayback(streamUrl: String, headers: Map<String, String>) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                snifferWebView?.stopLoading()
                snifferWebView?.destroy()
                snifferWebView = null

                val safeHeaders = HashMap<String, String>()
                headers["Referer"]?.let { safeHeaders["Referer"] = it }
                headers["Origin"]?.let { safeHeaders["Origin"] = it }

                val dsFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(AnimeScraper.UA)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(safeHeaders)

                val player = ExoPlayer.Builder(this@PlayerActivity)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
                    .build()
                    .also { exoPlayer = it }
                playerView.player = player

                lifecycleScope.launch {
                    val subUrl = capturedSubtitleUrl
                    val subFile = if (subtitlesEnabled && !subUrl.isNullOrBlank()) {
                        withContext(Dispatchers.IO) {
                            SubtitleTranslator.translateUrlSync(applicationContext, subUrl, safeHeaders["Referer"] ?: epUrl)
                        }
                    } else null

                    if (isFinishing || isDestroyed) return@launch
                    val itemBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
                    if (subFile != null && subFile.exists()) {
                        val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
                            .setMimeType(MimeTypes.TEXT_VTT)
                            .setLanguage("fa")
                            .setLabel("فارسی")
                            .build()
                        itemBuilder.setSubtitleConfigurations(listOf(subConfig))
                    }
                    player.setMediaItem(itemBuilder.build())
                    player.prepare()
                    player.playWhenReady = true
                    loadingBox.visibility = View.GONE

                    val dlBtn = Button(this@PlayerActivity).apply {
                        text = "⬇ دانلود"
                        setBackgroundColor(Color.parseColor("#C81047"))
                        setTextColor(Color.WHITE)
                        setOnClickListener {
                            val safe = title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                            val req = DownloadManager.Request(Uri.parse(streamUrl))
                                .setTitle("$safe.mp4")
                                .addRequestHeader("Referer", safeHeaders["Referer"] ?: epUrl)
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$safe.mp4")
                            dm.enqueue(req)
                            Toast.makeText(this@PlayerActivity, "دانلود شروع شد", Toast.LENGTH_SHORT).show()
                        }
                    }
                    root.addView(dlBtn, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END
                    ).apply { setMargins(0, 24, 24, 0) })
                }
            }
        }

        sniffer.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val u = request?.url?.toString() ?: return null
                val low = u.lowercase()
                if (listOf("doubleclick", "popads", "adsterra", "exoclick", "mgid", "google-analytics").any { low.contains(it) }) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                if ((low.contains(".vtt") || low.contains(".srt")) && capturedSubtitleUrl == null) {
                    capturedSubtitleUrl = u
                }
                val isVideoStream = (low.contains(".m3u8") || low.contains(".mp4")) && !low.contains(".ts") && !low.contains("ads")
                if (isVideoStream && streamCaptured.compareAndSet(false, true)) {
                    val hdrs = request.requestHeaders ?: emptyMap()
                    startNativePlayback(u, hdrs)
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript(
                    "(function(){try{var b=document.querySelector('video,.play-btn,.jw-icon-display,.plyr__control--overlaid,button');if(b)b.click();}catch(e){}})();",
                    null
                )
            }
        }

        lifecycleScope.launch {
            val (directHint, embedUrl, ref) = AnimeScraper.getEmbedAndDirectHints(epUrl)
            if (!directHint.isNullOrBlank() && streamCaptured.compareAndSet(false, true)) {
                startNativePlayback(directHint, mapOf("Referer" to ref))
                return@launch
            }
            sniffer.loadUrl(embedUrl, mapOf("Referer" to ref))

            mainHandler.postDelayed({
                if (!streamCaptured.get() && !isFinishing && !isDestroyed) {
                    statusTxt.text = "استریم مستقیم از سرور فعلی پیدا نشد. لطفاً دوباره امتحان کنید."
                    spinner.visibility = View.GONE
                }
            }, 16000)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        exoPlayer?.release()
        snifferWebView?.destroy()
        super.onDestroy()
    }
}
