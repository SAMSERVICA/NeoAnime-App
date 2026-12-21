package com.neoanime.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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
    private var mediaPlayer: MediaPlayer? = null
    private var embedWebView: WebView? = null
    private val streamCaptured = AtomicBoolean(false)

    @Volatile
    private var capturedStreamUrl: String? = null
    @Volatile
    private var capturedReferer: String? = null
    @Volatile
    private var capturedOrigin: String? = null
    @Volatile
    private var capturedSubtitleUrl: String? = null
    @Volatile
    private var currentEmbedUrl: String? = null
    @Volatile
    private var currentEpRef: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val adDomains = listOf(
        "doubleclick", "popads", "adsterra", "exoclick", "mgid",
        "google-analytics", "histats", "googlesyndication", "popcash", "propellerads", "adskeeper"
    )

    private fun extractOrigin(url: String): String {
        return Regex("^https?://[^/]+").find(url)?.value ?: ""
    }

    private fun isPackageInstalled(packageName: String): Boolean = try {
        packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Exception) {
        false
    }

    private fun openInExternalPlayer(context: Context, streamUrl: String, preferredPackage: String? = null) {
        val uri = Uri.parse(streamUrl)
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("title", intent.getStringExtra("title") ?: "Anime")
            val ref = capturedReferer ?: currentEmbedUrl ?: ""
            if (ref.isNotBlank()) {
                putExtra("headers", arrayOf("Referer", ref, "User-Agent", AnimeScraper.UA))
            }
        }

        if (preferredPackage != null) {
            if (!isPackageInstalled(preferredPackage)) {
                Toast.makeText(context, "این پلیر روی گوشی نصب نیست", Toast.LENGTH_SHORT).show()
                return
            }
            try {
                startActivity(baseIntent.setPackage(preferredPackage))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }

        try {
            startActivity(Intent.createChooser(baseIntent, "انتخاب پلیر ویدیو"))
        } catch (_: Exception) {
            Toast.makeText(context, "پلیر مناسبی روی گوشی پیدا نشد", Toast.LENGTH_SHORT).show()
        }
    }

    private fun switchToWebFallback(playerView: PlayerView, surfaceView: SurfaceView, loadingOverlay: View) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            exoPlayer?.playWhenReady = false
            releaseMediaPlayer()
            playerView.visibility = View.GONE
            surfaceView.visibility = View.GONE
            loadingOverlay.visibility = View.GONE
            embedWebView?.visibility = View.VISIBLE
            val emb = currentEmbedUrl
            if (!emb.isNullOrBlank() && embedWebView?.url.isNullOrBlank()) {
                embedWebView?.loadUrl(emb, mapOf("Referer" to (currentEpRef ?: emb)))
            }
        }
    }

    private fun switchToSecondaryInternalPlayer(
        streamUrl: String,
        playerView: PlayerView,
        surfaceView: SurfaceView,
        loadingOverlay: View
    ) {
        exoPlayer?.playWhenReady = false
        embedWebView?.visibility = View.GONE
        playerView.visibility = View.GONE
        surfaceView.visibility = View.VISIBLE
        loadingOverlay.visibility = View.GONE

        releaseMediaPlayer()

        val headers = HashMap<String, String>().apply {
            put("User-Agent", AnimeScraper.UA)
            capturedReferer?.let { put("Referer", it) }
            capturedOrigin?.let { put("Origin", it) }
        }

        fun prepareOnSurface(holder: SurfaceHolder) {
            try {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setDisplay(holder)
                    setDataSource(this@PlayerActivity, Uri.parse(streamUrl), headers)
                    setOnPreparedListener { it.start() }
                    setOnErrorListener { _, _, _ ->
                        Toast.makeText(this@PlayerActivity, "پلیر داخلی ۲ نتوانست این ویدیو را پخش کند", Toast.LENGTH_SHORT).show()
                        true
                    }
                    prepareAsync()
                }
                mediaPlayer = mp
            } catch (_: Exception) {
                Toast.makeText(this, "خطا در راه‌اندازی پلیر داخلی ۲", Toast.LENGTH_SHORT).show()
            }
        }

        val holder = surfaceView.holder
        if (holder.surface != null && holder.surface.isValid) {
            prepareOnSurface(holder)
        } else {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) {
                    holder.removeCallback(this)
                    prepareOnSurface(h)
                }
                override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {}
                override fun surfaceDestroyed(h: SurfaceHolder) {}
            })
        }
    }

    private fun showPlayerPickerDialog(
        playerView: PlayerView,
        surfaceView: SurfaceView,
        loadingOverlay: View
    ) {
        val currentUrl = capturedStreamUrl
        val options = arrayOf(
            "پلیر داخلی ۱ (ExoPlayer)",
            "پلیر داخلی ۲ (MediaPlayer)",
            "پلیر داخلی ۳ (پخش مستقیم بدون تبلیغ)",
            "MX Player",
            "VLC",
            "سایر پلیرهای گوشی"
        )

        AlertDialog.Builder(this)
            .setTitle("انتخاب پلیر پخش")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        if (!currentUrl.isNullOrBlank()) {
                            releaseMediaPlayer()
                            embedWebView?.visibility = View.GONE
                            surfaceView.visibility = View.GONE
                            loadingOverlay.visibility = View.GONE
                            playerView.visibility = View.VISIBLE
                            exoPlayer?.playWhenReady = true
                        } else {
                            Toast.makeText(this, "ویدیو در حال لود شدن است", Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> {
                        if (!currentUrl.isNullOrBlank()) {
                            switchToSecondaryInternalPlayer(currentUrl, playerView, surfaceView, loadingOverlay)
                        } else {
                            Toast.makeText(this, "ویدیو در حال لود شدن است", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> {
                        switchToWebFallback(playerView, surfaceView, loadingOverlay)
                    }
                    3 -> {
                        if (currentUrl.isNullOrBlank()) {
                            Toast.makeText(this, "لینک مستقیم این ویدیو هنوز آماده نیست", Toast.LENGTH_SHORT).show()
                        } else {
                            val pkg = if (isPackageInstalled("com.mxtech.videoplayer.pro")) {
                                "com.mxtech.videoplayer.pro"
                            } else {
                                "com.mxtech.videoplayer.ad"
                            }
                            openInExternalPlayer(this, currentUrl, pkg)
                        }
                    }
                    4 -> {
                        if (currentUrl.isNullOrBlank()) {
                            Toast.makeText(this, "لینک مستقیم این ویدیو هنوز آماده نیست", Toast.LENGTH_SHORT).show()
                        } else {
                            openInExternalPlayer(this, currentUrl, "org.videolan.vlc")
                        }
                    }
                    5 -> {
                        if (currentUrl.isNullOrBlank()) {
                            Toast.makeText(this, "لینک مستقیم این ویدیو هنوز آماده نیست", Toast.LENGTH_SHORT).show()
                        } else {
                            openInExternalPlayer(this, currentUrl, null)
                        }
                    }
                }
            }
            .show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val epUrl = intent.getStringExtra("ep_url") ?: return finish()
        val subtitlesEnabled = intent.getBooleanExtra("subtitles_enabled", true)
        currentEpRef = epUrl

        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        val wv = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            webChromeClient = WebChromeClient()
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString = AnimeScraper.UA
            }
        }.also { embedWebView = it }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        root.addView(
            wv,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        val playerView = PlayerView(this).apply {
            useController = true
            setShowSubtitleButton(true)
            visibility = View.GONE
        }
        root.addView(
            playerView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        val surfaceView = SurfaceView(this).apply { visibility = View.GONE }
        root.addView(
            surfaceView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        val loadingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#FF0B0E14"))
        }
        val spinner = ProgressBar(this)
        val loadingTxt = TextView(this).apply {
            text = "ویدیو در حال لود شدن است..."
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, 20, 0, 0)
        }
        loadingOverlay.addView(spinner)
        loadingOverlay.addView(loadingTxt)
        root.addView(
            loadingOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        val pickerBtn = Button(this).apply {
            text = "پلیرها"
            setBackgroundColor(Color.parseColor("#C81047"))
            setTextColor(Color.WHITE)
            setOnClickListener { showPlayerPickerDialog(playerView, surfaceView, loadingOverlay) }
        }
        root.addView(
            pickerBtn,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                setMargins(0, 24, 24, 0)
            }
        )

        setContentView(root)

        fun startNativePlayback(streamUrl: String, reqHeaders: Map<String, String>) {
            // خواندن کیس‌اینسنسیتیو هدرها + fallback به دامنه واقعی iframe (مثل https://my.1anime.site)
            val iframeOrigin = extractOrigin(currentEmbedUrl ?: epUrl)
            val refHeader = reqHeaders.entries.firstOrNull { it.key.equals("referer", ignoreCase = true) }?.value
                ?: (if (iframeOrigin.isNotBlank()) "$iframeOrigin/" else epUrl)
            val origHeader = reqHeaders.entries.firstOrNull { it.key.equals("origin", ignoreCase = true) }?.value
                ?: iframeOrigin
            val cookieHeader = try { CookieManager.getInstance().getCookie(streamUrl) } catch (_: Exception) { null }

            capturedStreamUrl = streamUrl
            capturedReferer = refHeader
            capturedOrigin = origHeader

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                embedWebView?.visibility = View.GONE
                playerView.visibility = View.VISIBLE

                val safeHeaders = HashMap<String, String>()
                if (refHeader.isNotBlank()) safeHeaders["Referer"] = refHeader
                if (origHeader.isNotBlank()) safeHeaders["Origin"] = origHeader
                if (!cookieHeader.isNullOrBlank()) safeHeaders["Cookie"] = cookieHeader

                val dsFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(AnimeScraper.UA)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(safeHeaders)

                val player = ExoPlayer.Builder(this@PlayerActivity)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
                    .build()
                    .also { exoPlayer = it }
                playerView.player = player

                // اگر ExoPlayer خطای 403 یا کدک گرفت، خودکار روی پلیر داخلی ۳ (iframe تمیز) سوییچ کن تا صفحه سیاه نماند
                player.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        switchToWebFallback(playerView, surfaceView, loadingOverlay)
                    }
                })

                lifecycleScope.launch {
                    val subUrl = capturedSubtitleUrl
                    val subFile = if (subtitlesEnabled && !subUrl.isNullOrBlank()) {
                        withContext(Dispatchers.IO) {
                            SubtitleTranslator.translateUrlSync(applicationContext, subUrl, refHeader)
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
                    loadingOverlay.visibility = View.GONE
                }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString() ?: return false
                val low = u.lowercase()
                if (adDomains.any { low.contains(it) }) return true
                if ((low.contains(".m3u8") || low.contains(".mp4")) && !low.contains(".ts")) {
                    if (streamCaptured.compareAndSet(false, true)) {
                        startNativePlayback(u, request.requestHeaders ?: emptyMap())
                        return true
                    }
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val u = request?.url?.toString() ?: return null
                val low = u.lowercase()
                if (adDomains.any { low.contains(it) }) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                if ((low.contains(".vtt") || low.contains(".srt")) && capturedSubtitleUrl == null) {
                    capturedSubtitleUrl = u
                }
                val isVideoStream = (low.contains(".m3u8") || low.contains(".mp4")) && !low.contains(".ts") && !low.contains("ads")
                if (isVideoStream && streamCaptured.compareAndSet(false, true)) {
                    startNativePlayback(u, request.requestHeaders ?: emptyMap())
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript(
                    "(function(){var s=document.createElement('style');s.innerHTML='header,footer,nav,aside,.sidebar,.ads,[class*=banner],[class*=popup]{display:none!important;}body{background:#000!important;margin:0!important;}';document.head.appendChild(s);try{var b=document.querySelector('video,.play-btn,.jw-icon-display,.plyr__control--overlaid');if(b)b.click();}catch(e){}})();",
                    null
                )
            }
        }

        lifecycleScope.launch {
            val (directHint, embedUrl, ref) = AnimeScraper.getEmbedAndDirectHints(epUrl)
            currentEmbedUrl = embedUrl
            capturedReferer = ref
            if (!directHint.isNullOrBlank() && streamCaptured.compareAndSet(false, true)) {
                startNativePlayback(directHint, mapOf("Referer" to ref))
                return@launch
            }
            wv.loadUrl(embedUrl, mapOf("Referer" to ref))

            mainHandler.postDelayed({
                if (!streamCaptured.get() && !isFinishing && !isDestroyed) {
                    loadingOverlay.visibility = View.GONE
                }
            }, 6500)
        }
    }

    private fun releaseMediaPlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        mediaPlayer?.release()
        mediaPlayer = null
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        exoPlayer?.release()
        releaseMediaPlayer()
        embedWebView?.destroy()
        super.onDestroy()
    }
}
