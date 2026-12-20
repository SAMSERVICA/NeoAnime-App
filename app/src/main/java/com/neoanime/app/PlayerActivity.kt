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
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

class PlayerActivity : ComponentActivity() {
    private var exoPlayer: ExoPlayer? = null
    private var fallbackWebView: WebView? = null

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
        val playerView = PlayerView(this).apply {
            useController = true
            setShowSubtitleButton(true)
        }
        root.addView(playerView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)

        val player = ExoPlayer.Builder(this).build().also { exoPlayer = it }
        playerView.player = player

        lifecycleScope.launch {
            val resolved = AnimeScraper.resolveStream(epUrl)
            val streamUrl = resolved.streamUrl

            if (!streamUrl.isNullOrBlank()) {
                val subFile = if (subtitlesEnabled && !resolved.subtitleUrl.isNullOrBlank()) {
                    withContext(Dispatchers.IO) {
                        SubtitleTranslator.translateUrlSync(applicationContext, resolved.subtitleUrl, resolved.referer)
                    }
                } else null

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

                val dlBtn = Button(this@PlayerActivity).apply {
                    text = "⬇ دانلود"
                    setBackgroundColor(Color.parseColor("#E85D0C"))
                    setTextColor(Color.WHITE)
                    setOnClickListener {
                        val safe = title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        val req = DownloadManager.Request(Uri.parse(streamUrl))
                            .setTitle("$safe.mp4")
                            .addRequestHeader("Referer", resolved.referer)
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
            } else {
                playerView.visibility = View.GONE
                val wv = WebView(this@PlayerActivity).also { fallbackWebView = it }
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                }
                wv.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val u = request?.url?.toString()?.lowercase() ?: return null
                        if (listOf("doubleclick", "popads", "adsterra", "exoclick", "mgid").any { u.contains(it) }) {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                        return super.shouldInterceptRequest(view, request)
                    }
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript("(function(){var s=document.createElement('style');s.innerHTML='header,footer,nav,.ads,[class*=banner]{display:none!important;}';document.head.appendChild(s);})();", null)
                    }
                }
                root.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                wv.loadUrl(resolved.embedFallback, mapOf("Referer" to resolved.referer))
            }
        }
    }

    override fun onDestroy() {
        exoPlayer?.release()
        fallbackWebView?.destroy()
        super.onDestroy()
    }
}
