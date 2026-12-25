package com.neoanime.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.webkit.*
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private var exoPlayer: ExoPlayer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var mpSurface: Surface? = null
    private var embedWebView: WebView? = null

    private var playerViewRef: PlayerView? = null
    private var mpTextureViewRef: TextureView? = null
    private var loadingOverlayRef: View? = null
    private var rootFrameRef: FrameLayout? = null
    private var topBarRef: LinearLayout? = null
    private var drawerHandleRef: TextView? = null
    private var drawerOpen = false
    private var drawerPanelWidthPx = 0f
    private var subToggleBtnRef: TextView? = null

    // استخراج زنده صدا از ExoPlayer برای تشخیص زبان ژاپنی/انگلیسی ← زیرنویس فارسی
    private val audioBufLock = Any()
    private val audioPcmOut = ByteArrayOutputStream()
    @Volatile private var audioSampleRate = 48000
    @Volatile private var audioChannels = 2
    @Volatile private var audioEncoding = C.ENCODING_PCM_16BIT
    private var audioHasSpeech = false
    private var audioSilenceSamples = 0
    private val audioReqBusy = AtomicBoolean(false)
    @Volatile private var audioBusySinceMs = 0L
    @Volatile private var pendingAudioClip: Pair<ByteArray, Int>? = null
    private var audioTransJob: Job? = null
    private var liveSubBoxRef: TextView? = null

    private var mpControlsOverlay: LinearLayout? = null
    private var mpSeekBar: SeekBar? = null
    private var mpTimeNow: TextView? = null
    private var mpTimeTotal: TextView? = null
    private var mpPlayPauseBtn: TextView? = null

    private val streamCaptured = AtomicBoolean(false)
    private val ocrBusy = AtomicBoolean(false)
    @Volatile private var mpPrepared = false
    private var isUserSeeking = false
    private var activePlayerMode = 0

    // سیستم ترجمه زنده زیرنویس و تشخیص صدای ویدیو
    @Volatile private var persianSubEnabled = true
    @Volatile private var selectedEngine = "auto"
    @Volatile private var activeEngineStatus = "در حال جستجوی زیرنویس سینک‌شده..."
    @Volatile private var syncedCues: List<SubtitleCue> = emptyList()
    @Volatile private var interceptedSubUrl: String? = null
    @Volatile private var subOffsetMs: Long = 0L
    private val syncedFetchStarted = AtomicBoolean(false)
    private var syncedFetchJob: Job? = null

    @Volatile private var capturedStreamUrl: String? = null
    @Volatile private var capturedReferer: String? = null
    @Volatile private var capturedOrigin: String? = null
    @Volatile private var currentEmbedUrl: String? = null
    private val failedStreamUrls = ConcurrentHashMap.newKeySet<String>()
    private val backupStreamQueue = ArrayDeque<StreamCandidate>()
    private val triedAllAnimeBackup = AtomicBoolean(false)
    private val triedEmbedWebFallback = AtomicBoolean(false)
    private var playNativeCallback: ((String, Map<String, String>) -> Unit)? = null
    private var exoStallWatchdog: Runnable? = null

    private var textRecognizer: TextRecognizer? = null
    private var activeTransJob: Job? = null
    private var previewTransJob: Job? = null
    private val liveTransCache = ConcurrentHashMap<String, String>()
    @Volatile private var lastOcrNorm = ""
    @Volatile private var pendingOcrNorm = ""
    private var emptyOcrTicks = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private val adDomains = listOf(
        "doubleclick", "popads", "adsterra", "exoclick", "mgid", "zamiaboort",
        "google-analytics", "histats", "googlesyndication", "popcash", "propellerads", "adskeeper"
    )

    private val hideMpControlsRunnable = Runnable {
        if (mediaPlayer?.isPlaying == true) {
            mpControlsOverlay?.visibility = View.GONE
        }
    }

    private val autoCloseDrawerRunnable = Runnable {
        setDrawerOpen(false)
    }

    private val hideAudioSubRunnable = Runnable {
        if (selectedEngine == "audio_ai") {
            liveSubBoxRef?.visibility = View.GONE
        }
    }

    private fun setDrawerOpen(open: Boolean) {
        drawerOpen = open
        val wrap = topBarRef ?: return
        val targetX = if (open) 0f else drawerPanelWidthPx
        wrap.animate().cancel()
        wrap.animate().translationX(targetX).setDuration(220).start()
        drawerHandleRef?.apply {
            text = if (open) "›" else "‹"
            alpha = if (open) 1f else 0.78f
        }
        mainHandler.removeCallbacks(autoCloseDrawerRunnable)
        if (open) {
            mainHandler.postDelayed(autoCloseDrawerRunnable, 6000)
        }
    }

    private fun buildWavBytes(pcm16Mono: ByteArray, sampleRate: Int): ByteArray {
        val dataSize = pcm16Mono.size
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // BlockAlign
            putShort(16) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        val out = ByteArray(44 + dataSize)
        System.arraycopy(header, 0, out, 0, 44)
        System.arraycopy(pcm16Mono, 0, out, 44, dataSize)
        return out
    }

    private fun dispatchAudioClipForTranslation(pcmData: ByteArray, outSampleRate: Int) {
        if (!persianSubEnabled || selectedEngine != "audio_ai") return
        if (pcmData.size < outSampleRate) return

        // نگهبان ضد-هنگ: اگر درخواست قبلی بیش از ۱۲ ثانیه طول کشید، قفل را آزاد کن
        if (audioReqBusy.get() && (System.currentTimeMillis() - audioBusySinceMs) > 12_000L) {
            audioTransJob?.cancel()
            audioReqBusy.set(false)
        }

        // اگر الان در حال ترجمه کلیپ قبلی هستیم، جدیدترین کلیپ را در صف نگه دار تا بلافاصله بعدش ارسال شود
        if (!audioReqBusy.compareAndSet(false, true)) {
            pendingAudioClip = pcmData to outSampleRate
            return
        }

        audioBusySinceMs = System.currentTimeMillis()
        activeEngineStatus = "تشخیص صدا: در حال ترجمه..."
        val wavBytes = buildWavBytes(pcmData, outSampleRate)
        audioTransJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                val (fa, used) = SubtitleTranslator.translateAudioWav(wavBytes)
                if (fa.isNotBlank() && persianSubEnabled && selectedEngine == "audio_ai") {
                    activeEngineStatus = "تشخیص صدای خودکار فعال ✓"
                    withContext(Dispatchers.Main) {
                        if (!isFinishing && !isDestroyed && persianSubEnabled && selectedEngine == "audio_ai") {
                            showLivePersianSub(fa)
                            mainHandler.removeCallbacks(hideAudioSubRunnable)
                            mainHandler.postDelayed(hideAudioSubRunnable, 4200)
                        }
                    }
                } else if (used.startsWith("err:")) {
                    val errTxt = used.removePrefix("err:").take(60)
                    activeEngineStatus = "خطا: $errTxt"
                } else if (persianSubEnabled && selectedEngine == "audio_ai") {
                    activeEngineStatus = "تشخیص صدا فعال ✓ (در حال گوش دادن...)"
                }
            } finally {
                audioReqBusy.set(false)
                val next = pendingAudioClip
                pendingAudioClip = null
                if (next != null && !isFinishing && !isDestroyed && persianSubEnabled && selectedEngine == "audio_ai") {
                    dispatchAudioClipForTranslation(next.first, next.second)
                }
            }
        }
    }

    private fun createAudioTeeProcessor(): TeeAudioProcessor {
        return TeeAudioProcessor(object : TeeAudioProcessor.AudioBufferSink {
            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
                synchronized(audioBufLock) {
                    audioSampleRate = sampleRateHz.coerceAtLeast(8000)
                    audioChannels = channelCount.coerceAtLeast(1)
                    audioEncoding = encoding
                    audioPcmOut.reset()
                    audioHasSpeech = false
                    audioSilenceSamples = 0
                }
                pendingAudioClip = null
            }

            override fun handleBuffer(buffer: ByteBuffer) {
                if (!persianSubEnabled || selectedEngine != "audio_ai") return
                val is16 = audioEncoding == C.ENCODING_PCM_16BIT
                val isFloat = audioEncoding == C.ENCODING_PCM_FLOAT
                if (!is16 && !isFloat) return

                val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val remaining = dup.remaining()
                val bytesPerSample = if (isFloat) 4 else 2
                val ch = audioChannels.coerceAtLeast(1)
                val frameBytes = ch * bytesPerSample
                val totalFrames = remaining / frameBytes
                if (totalFrames <= 0) return

                val srcSr = audioSampleRate.coerceAtLeast(8000)
                val step = (srcSr / 16000).coerceAtLeast(1)
                val outSr = srcSr / step

                var sumSq = 0.0
                var outCount = 0
                val localOut = ByteArray((totalFrames / step + 2) * 2)
                var pos = 0

                var fIdx = 0
                while (fIdx < totalFrames) {
                    val baseOffset = dup.position() + fIdx * frameBytes
                    val mono: Int = if (isFloat) {
                        var accF = 0f
                        for (c in 0 until ch) {
                            accF += dup.getFloat(baseOffset + c * 4)
                        }
                        ((accF / ch) * 32767f).toInt().coerceIn(-32768, 32767)
                    } else {
                        var acc = 0
                        for (c in 0 until ch) {
                            acc += dup.getShort(baseOffset + c * 2).toInt()
                        }
                        (acc / ch).coerceIn(-32768, 32767)
                    }
                    sumSq += mono.toDouble() * mono.toDouble()
                    localOut[pos++] = (mono and 0xFF).toByte()
                    localOut[pos++] = ((mono shr 8) and 0xFF).toByte()
                    outCount++
                    fIdx += step
                }
                if (outCount == 0) return

                val rms = kotlin.math.sqrt(sumSq / outCount)
                val isVoice = rms > 140.0
                var clipToSend: ByteArray? = null

                synchronized(audioBufLock) {
                    if (isVoice) {
                        audioHasSpeech = true
                        audioSilenceSamples = 0
                        audioPcmOut.write(localOut, 0, pos)
                    } else if (audioHasSpeech) {
                        audioSilenceSamples += outCount
                        audioPcmOut.write(localOut, 0, pos)
                    }

                    val curBytes = audioPcmOut.size()
                    val minPauseBytes = (outSr * 2 * 1.1).toInt()
                    val maxClipBytes = (outSr * 2 * 2.6).toInt()
                    val overlapBytes = (outSr * 2 * 0.25).toInt()
                    val pauseLimitSamples = (outSr * 0.30).toInt()

                    if (audioHasSpeech && ((curBytes >= minPauseBytes && audioSilenceSamples >= pauseLimitSamples) || curBytes >= maxClipBytes)) {
                        val fullClip = audioPcmOut.toByteArray()
                        clipToSend = fullClip
                        audioPcmOut.reset()
                        // نگه داشتن ۰٫۲۵ ثانیه همپوشانی در برش پیوسته تا کلمات وسط جمله قطع نشوند
                        if (curBytes >= maxClipBytes && fullClip.size > overlapBytes) {
                            audioPcmOut.write(fullClip, fullClip.size - overlapBytes, overlapBytes)
                        } else {
                            audioHasSpeech = false
                        }
                        audioSilenceSamples = 0
                    } else if (curBytes > outSr * 2 * 4) {
                        audioPcmOut.reset()
                        audioHasSpeech = false
                        audioSilenceSamples = 0
                    }
                }

                clipToSend?.let { dispatchAudioClipForTranslation(it, outSr) }
            }
        })
    }

    private val mpProgressRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer
            val tv = mpTextureViewRef
            if (mp != null && mpPrepared && tv?.visibility == View.VISIBLE && !isUserSeeking) {
                try {
                    val dur = mp.duration.coerceAtLeast(0)
                    val pos = mp.currentPosition.coerceIn(0, dur.coerceAtLeast(1))
                    mpSeekBar?.max = dur
                    mpSeekBar?.progress = pos
                    mpTimeNow?.text = formatMs(pos)
                    mpTimeTotal?.text = formatMs(dur)
                    mpPlayPauseBtn?.text = if (mp.isPlaying) "❚❚" else "▶"
                } catch (_: Exception) {
                }
            }
            mainHandler.postDelayed(this, 500)
        }
    }

    private val syncedSubTicker = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                val cues = syncedCues
                if (persianSubEnabled && selectedEngine != "audio_ai" && cues.isNotEmpty()) {
                    val posMs: Long = when {
                        playerViewRef?.visibility == View.VISIBLE && exoPlayer != null -> exoPlayer?.currentPosition ?: -1L
                        mpTextureViewRef?.visibility == View.VISIBLE && mpPrepared && mediaPlayer != null -> (mediaPlayer?.currentPosition ?: -1).toLong()
                        else -> -1L
                    }
                    if (posMs >= 0L) {
                        val adj = posMs + subOffsetMs
                        val active = cues.lastOrNull { adj >= it.startMs && adj <= it.endMs }
                        if (active != null) {
                            showLivePersianSub(active.text)
                        } else {
                            liveSubBoxRef?.visibility = View.GONE
                        }
                    }
                }
                mainHandler.postDelayed(this, 100)
            }
        }
    }

    private fun startSyncedSubtitleLoad(subUrlOverride: String? = null, forceReload: Boolean = false) {
        val eng = selectedEngine
        if (eng == "audio_ai") {
            syncedFetchJob?.cancel()
            syncedCues = emptyList()
            synchronized(audioBufLock) {
                audioPcmOut.reset()
                audioHasSpeech = false
                audioSilenceSamples = 0
            }
            activeEngineStatus = if (activePlayerMode == 0) {
                "تشخیص صدای ژاپنی/انگلیسی فعال ✓ (در حال گوش دادن...)"
            } else {
                "تشخیص صدا روی پلیر داخلی ۱ (ExoPlayer) فعال است"
            }
            return
        }
        if (!forceReload && !syncedFetchStarted.compareAndSet(false, true)) return
        val animeTitle = intent.getStringExtra("anime_title") ?: intent.getStringExtra("title") ?: ""
        val epNum = intent.getStringExtra("episode_num") ?: "1"
        val targetSubUrl = subUrlOverride ?: interceptedSubUrl ?: AnimeScraper.lastResolvedSubUrl
        syncedFetchJob?.cancel()
        val curStream = capturedStreamUrl
        val curRef = capturedReferer
        syncedFetchJob = lifecycleScope.launch(Dispatchers.IO) {
            val (cues, used) = SubtitleTranslator.fetchSyncedPersianCues(animeTitle, epNum, targetSubUrl, eng, curStream, curRef)
            if (cues.isNotEmpty()) {
                syncedCues = cues
                activeEngineStatus = if (used == "native_fa") {
                    "زیرنویس فارسی آماده (${cues.size} خط · سینک 0ms) ✓"
                } else {
                    "زیرنویس سینک دقیق (${cues.size} خط · ${SubtitleTranslator.engineLabel(used.substringAfter(":"))}) ✓"
                }
                withContext(Dispatchers.Main) {
                    mainHandler.removeCallbacks(syncedSubTicker)
                    mainHandler.post(syncedSubTicker)
                }
            } else {
                activeEngineStatus = "حالت پشتیبان OCR (${SubtitleTranslator.engineLabel(eng)})"
            }
        }
    }

    private val liveOcrTicker = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                // فقط زمانی که زیرنویس سینک‌شده موجود نباشد از OCR پشتیبان استفاده کن
                if (persianSubEnabled && selectedEngine != "audio_ai" && syncedCues.isEmpty()) {
                    captureAndTranslateFrame()
                }
                mainHandler.postDelayed(this, 100)
            }
        }
    }

    private val storagePermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        startVideoDownload(usePublicDir = granted)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatMs(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun extractOrigin(url: String): String =
        Regex("^https?://[^/]+").find(url)?.value ?: ""

    private fun isPackageInstalled(packageName: String): Boolean = try {
        packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Exception) {
        false
    }

    private fun isSimilar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val maxLen = maxOf(a.length, b.length)
        if (kotlin.math.abs(a.length - b.length) > maxLen * 0.32) return false
        val aWords = a.split(" ").filter { it.length >= 2 }.toSet()
        val bWords = b.split(" ").filter { it.length >= 2 }.toSet()
        if (aWords.isEmpty() || bWords.isEmpty()) return a == b
        val common = aWords.intersect(bWords).size
        return common.toFloat() / maxOf(aWords.size, bWords.size) >= 0.80f
    }

    private fun captureAndTranslateFrame() {
        val pv = playerViewRef
        val mpTv = mpTextureViewRef
        val activeTv: TextureView? = when {
            pv?.visibility == View.VISIBLE && exoPlayer?.isPlaying == true -> pv.videoSurfaceView as? TextureView
            mpTv?.visibility == View.VISIBLE && mpPrepared && mediaPlayer?.isPlaying == true -> mpTv
            else -> null
        }
        if (activeTv == null || !activeTv.isAvailable) return
        if (!ocrBusy.compareAndSet(false, true)) return

        val full: Bitmap? = try {
            activeTv.getBitmap(768, 432)
        } catch (_: Exception) {
            null
        }
        if (full == null || full.width < 48 || full.height < 48) {
            ocrBusy.set(false)
            return
        }

        val cropTop = (full.height * 0.65f).toInt().coerceIn(0, full.height - 20)
        val cropHeight = (full.height - cropTop).coerceAtLeast(20)
        val cropW = full.width
        val cropped: Bitmap = try {
            Bitmap.createBitmap(full, 0, cropTop, cropW, cropHeight)
        } catch (_: Exception) {
            full.recycle()
            ocrBusy.set(false)
            return
        }
        full.recycle()

        val recognizer = textRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
            textRecognizer = it
        }
        recognizer.process(InputImage.fromBitmap(cropped, 0))
            .addOnSuccessListener { result ->
                val validLines = result.textBlocks
                    .flatMap { it.lines }
                    .filter { ln ->
                        val box = ln.boundingBox
                        if (box == null) true
                        else {
                            val h = box.height()
                            val centerX = (box.left + box.right) / 2f
                            h >= 8 && centerX > cropW * 0.03f && centerX < cropW * 0.97f
                        }
                    }
                    .sortedBy { it.boundingBox?.top ?: 0 }
                    .map { it.text.trim() }
                    .filter { it.isNotEmpty() }

                val joined = validLines.joinToString(" ").replace(Regex("\\s+"), " ").trim()
                val letterCount = joined.count { it in 'a'..'z' || it in 'A'..'Z' }

                if (letterCount < 3) {
                    emptyOcrTicks++
                    if (emptyOcrTicks >= 1) {
                        lastOcrNorm = ""
                        liveSubBoxRef?.visibility = View.GONE
                    }
                    return@addOnSuccessListener
                }

                emptyOcrTicks = 0
                val norm = joined.lowercase().replace(Regex("[^a-z0-9\\s']"), " ").replace(Regex("\\s+"), " ").trim()
                if (norm.length < 3 || isSimilar(norm, lastOcrNorm)) {
                    return@addOnSuccessListener
                }

                lastOcrNorm = norm
                activeTransJob?.cancel()
                previewTransJob?.cancel()

                val engSnapshot = SubtitleTranslator.normalizeEngineKey(selectedEngine)
                val cacheKey = "$engSnapshot:$norm"
                val cached = liveTransCache[cacheKey]
                if (cached != null) {
                    showLivePersianSub(cached)
                    return@addOnSuccessListener
                }

                val targetNorm = norm
                val answeredByMain = AtomicBoolean(false)

                // اگر مترجم هوشمند انتخاب شده و بیش از 450ms طول کشید، پیش‌نمایش فوری نشان بده و سپس جایگزین کن
                if (engSnapshot == "smart_ai") {
                    previewTransJob = lifecycleScope.launch(Dispatchers.IO) {
                        delay(160)
                        if (answeredByMain.get() || lastOcrNorm != targetNorm) return@launch
                        val fast = SubtitleTranslator.translateFastPreview(joined)
                        if (fast != null && fast.first.isNotBlank() && !answeredByMain.get()) {
                            withContext(Dispatchers.Main) {
                                if (persianSubEnabled && lastOcrNorm == targetNorm && !answeredByMain.get()) {
                                    showLivePersianSub(fast.first)
                                }
                            }
                        }
                    }
                }

                activeTransJob = lifecycleScope.launch(Dispatchers.IO) {
                    val (fa, usedEng) = SubtitleTranslator.translateLiveLine(joined, engSnapshot)
                    if (fa.isNotBlank()) {
                        answeredByMain.set(true)
                        if (liveTransCache.size > 600) liveTransCache.clear()
                        liveTransCache[cacheKey] = fa
                        val cleanEng = SubtitleTranslator.normalizeEngineKey(usedEng.substringAfter(":"))
                        activeEngineStatus = "مترجم فعال: ${SubtitleTranslator.engineLabel(cleanEng)} ✓"
                        withContext(Dispatchers.Main) {
                            if (persianSubEnabled && lastOcrNorm == targetNorm) {
                                showLivePersianSub(fa)
                            }
                        }
                    }
                }
            }
            .addOnCompleteListener {
                cropped.recycle()
                ocrBusy.set(false)
            }
    }

    private fun showLivePersianSub(faText: String) {
        val box = liveSubBoxRef ?: return
        if (!persianSubEnabled) {
            box.visibility = View.GONE
            return
        }
        box.text = "\u200F$faText"
        box.visibility = View.VISIBLE
        box.bringToFront()
        topBarRef?.bringToFront()
    }

    private fun styleTopButton(btn: TextView, bgHex: String) {
        btn.background = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#CCFF6B1A"))
        }
    }

    private fun makeUniformTopButton(label: String, bgHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(14), 0, dp(14), 0)
            styleTopButton(this, bgHex)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun updateSubToggleUi() {
        val btn = subToggleBtnRef ?: return
        if (persianSubEnabled) {
            btn.text = "مترجم فارسی ✓"
            styleTopButton(btn, "#D9228B4E")
        } else {
            btn.text = "مترجم: خاموش"
            styleTopButton(btn, "#B8141824")
            liveSubBoxRef?.visibility = View.GONE
            lastOcrNorm = ""
        }
    }

    // منوی شیشه‌ای انتخاب دستی بین ۵ موتور ترجمه (ترجمه زنده از روی ویدیو بدون نیاز به فایل زیرنویس)
    private fun showSubtitleGlassDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val scroll = ScrollView(this)
        val glassBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#E0171C2A"), Color.parseColor("#D80E121D"))
        ).apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), 0, dp(4), dp(6))
        }
        headerRow.addView(TextView(this).apply {
            text = "مترجم زنده فارسی ویدیو"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#B8C6DA"))
            textSize = 14f
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { dialog.dismiss() }
        })
        box.addView(headerRow)

        box.addView(TextView(this).apply {
            text = activeEngineStatus
            setTextColor(Color.parseColor("#FFD02E"))
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })

        box.addView(TextView(this).apply {
            text = "انتخاب موتور ترجمه زنده:"
            setTextColor(Color.parseColor("#C9BFA4"))
            textSize = 11.5f
            gravity = Gravity.END
            setPadding(0, 0, dp(4), dp(6))
        })

        SubtitleTranslator.ENGINES.forEach { (key, label) ->
            val active = selectedEngine == key
            val rowBtn = TextView(this).apply {
                text = if (active) "✓  $label" else label
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (active) "#44FF6B1A" else "#1FFFFFFF"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor(if (active) "#CCFF6B1A" else "#26FFFFFF"))
                }
                isClickable = true
                setOnClickListener {
                    selectedEngine = key
                    getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE).edit().putString("sub_engine", key).apply()
                    persianSubEnabled = true
                    lastOcrNorm = ""
                    syncedCues = emptyList()
                    activeEngineStatus = "در حال بارگذاری با $label..."
                    updateSubToggleUi()
                    startSyncedSubtitleLoad(forceReload = true)
                    Toast.makeText(this@PlayerActivity, "مترجم روی $label تنظیم شد", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
            box.addView(rowBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(5)
            })
        }

        val toggleBtn = TextView(this).apply {
            text = if (persianSubEnabled) "خاموش کردن مترجم زنده" else "روشن کردن مترجم زنده"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (persianSubEnabled) "#38FF4B3E" else "#38228B4E"))
                cornerRadius = dp(11).toFloat()
                setStroke(dp(1), Color.parseColor(if (persianSubEnabled) "#CCFF4B3E" else "#CC35C759"))
            }
            setPadding(dp(10), dp(9), dp(10), dp(9))
            isClickable = true
            setOnClickListener {
                persianSubEnabled = !persianSubEnabled
                updateSubToggleUi()
                dialog.dismiss()
            }
        }
        val syncRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
        val offsetLabel = TextView(this).apply {
            text = "تنظیم زمان: ${subOffsetMs / 1000f}s"
            setTextColor(Color.parseColor("#FFD02E"))
            textSize = 11.5f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun offsetBtn(txt: String, delta: Long): TextView = TextView(this).apply {
            text = txt
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#33FFFFFF"))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener {
                subOffsetMs = if (delta == 0L) 0L else subOffsetMs + delta
                offsetLabel.text = "تنظیم زمان: ${subOffsetMs / 1000f}s"
            }
        }
        syncRow.addView(offsetBtn("-0.5s", -500L))
        syncRow.addView(offsetLabel)
        syncRow.addView(offsetBtn("+0.5s", 500L))
        box.addView(syncRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        box.addView(toggleBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        scroll.addView(box)
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.45f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    attributes = attributes.apply { blurBehindRadius = 24 }
                } catch (_: Exception) {
                }
            }
        }
        dialog.show()
        dialog.window?.setLayout(dp(300), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun seekMediaPlayerTo(targetMs: Int) {
        val mp = mediaPlayer ?: return
        if (!mpPrepared) return
        try {
            val clamped = targetMs.coerceIn(0, mp.duration.coerceAtLeast(0))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                mp.seekTo(clamped.toLong(), MediaPlayer.SEEK_CLOSEST)
            } else {
                mp.seekTo(clamped)
            }
            mpSeekBar?.progress = clamped
            mpTimeNow?.text = formatMs(clamped)
            scheduleHideMpControls()
        } catch (_: Exception) {
        }
    }

    private fun scheduleHideMpControls() {
        mainHandler.removeCallbacks(hideMpControlsRunnable)
        mainHandler.postDelayed(hideMpControlsRunnable, 4000)
    }

    private fun triggerDownloadFlow() {
        val url = capturedStreamUrl
        if (url.isNullOrBlank()) {
            Toast.makeText(this, "ویدیو هنوز آماده دانلود نیست", Toast.LENGTH_SHORT).show()
            return
        }
        if (url.lowercase().contains(".m3u8")) {
            Toast.makeText(this, "این سرور دانلود مستقیم ندارد", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            startVideoDownload(usePublicDir = true)
        }
    }

    private fun startVideoDownload(usePublicDir: Boolean) {
        val url = capturedStreamUrl ?: return
        val rawTitle = intent.getStringExtra("title") ?: "Anime_Episode"
        val safeName = rawTitle.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_').ifBlank { "Anime_Episode" }
        val fileName = if (safeName.lowercase().endsWith(".mp4")) safeName else "$safeName.mp4"
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setDescription("در حال دانلود...")
                .addRequestHeader("User-Agent", AnimeScraper.UA)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            val ref = capturedReferer ?: currentEmbedUrl
            if (!ref.isNullOrBlank()) req.addRequestHeader("Referer", ref)
            val orig = capturedOrigin
            if (!orig.isNullOrBlank()) req.addRequestHeader("Origin", orig)

            if (usePublicDir) {
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "KuroStream/$fileName")
            } else {
                req.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            dm.enqueue(req)
            Toast.makeText(this, "دانلود شروع شد: $fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "خطا در شروع دانلود: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openInExternalPlayer(
        context: Context,
        streamUrl: String,
        preferredPackage: String? = null,
        useChooser: Boolean = false
    ) {
        val uri = Uri.parse(streamUrl)
        val mime = when {
            streamUrl.lowercase().contains(".m3u8") -> "application/x-mpegURL"
            streamUrl.lowercase().contains(".mp4") -> "video/mp4"
            else -> "video/*"
        }
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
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
                startActivity(Intent(baseIntent).setPackage(preferredPackage))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }

        try {
            if (useChooser) {
                startActivity(Intent.createChooser(baseIntent, "انتخاب پلیر ویدیو"))
            } else {
                startActivity(baseIntent)
            }
        } catch (_: Exception) {
            try {
                val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "video/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(fallbackIntent, "انتخاب پلیر ویدیو"))
            } catch (_: Exception) {
                Toast.makeText(context, "پلیر مناسبی روی گوشی پیدا نشد", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun switchToBuiltInWebPlayer(embedTarget: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            exoStallWatchdog?.let { mainHandler.removeCallbacks(it) }
            activePlayerMode = 2
            exoPlayer?.playWhenReady = false
            releaseMediaPlayer()
            mpControlsOverlay?.visibility = View.GONE
            playerViewRef?.visibility = View.GONE
            mpTextureViewRef?.visibility = View.GONE
            loadingOverlayRef?.visibility = View.GONE
            embedWebView?.apply {
                visibility = View.VISIBLE
                val ref = intent.getStringExtra("ep_url") ?: embedTarget
                loadUrl(embedTarget, mapOf("Referer" to ref))
            }
            topBarRef?.bringToFront()
            Toast.makeText(this, "پخش با پلیر وب داخلی فعال شد", Toast.LENGTH_SHORT).show()
        }
    }

    private fun triggerAutoPlaybackRecovery(failedUrl: String?) {
        if (!failedUrl.isNullOrBlank()) failedStreamUrls.add(failedUrl)

        // 1. اگر لینک مستقیم بعدی در صف پشتیبان هست، بلافاصله پخش کن
        val nextQueued = synchronized(backupStreamQueue) {
            var picked: StreamCandidate? = null
            while (backupStreamQueue.isNotEmpty()) {
                val c = backupStreamQueue.removeFirst()
                if (c.isDirect && c.url !in failedStreamUrls) {
                    picked = c
                    break
                }
            }
            picked
        }
        if (nextQueued != null) {
            playNativeCallback?.invoke(nextQueued.url, mapOf("Referer" to nextQueued.referer))
            return
        }

        // 2. اگر هنوز سرور پشتیبان AllAnime امتحان نشده، خودکار از روی نام انیمه و شماره قسمت سرور سالم پیدا کن
        if (triedAllAnimeBackup.compareAndSet(false, true)) {
            val animeTitle = intent.getStringExtra("anime_title") ?: intent.getStringExtra("title") ?: ""
            val epNum = intent.getStringExtra("episode_num") ?: "1"
            runOnUiThread {
                Toast.makeText(this, "در حال تغییر خودکار به سرور پخش پشتیبان...", Toast.LENGTH_SHORT).show()
            }
            lifecycleScope.launch(Dispatchers.IO) {
                val backups = AnimeScraper.resolveFallbackStreamsFromAllAnime(animeTitle, epNum)
                    .filter { it.isDirect && it.url !in failedStreamUrls }
                if (backups.isNotEmpty()) {
                    synchronized(backupStreamQueue) {
                        backups.drop(1).forEach { backupStreamQueue.addLast(it) }
                    }
                    val first = backups.first()
                    playNativeCallback?.invoke(first.url, mapOf("Referer" to first.referer))
                    return@launch
                }
                // اگر AllAnime هم لینک مستقیم نداشت، برو سراغ پلیر وب داخلی
                val emb = currentEmbedUrl
                if (!emb.isNullOrBlank() && emb.startsWith("http") && triedEmbedWebFallback.compareAndSet(false, true)) {
                    switchToBuiltInWebPlayer(emb)
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@PlayerActivity, "پخش این قسمت از سرورهای موجود ناموفق بود", Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }

        // 3. آخرین پشتیبان: پخش مستقیم داخل پلیر وب داخلی (WebView)
        val emb = currentEmbedUrl
        if (!emb.isNullOrBlank() && emb.startsWith("http") && triedEmbedWebFallback.compareAndSet(false, true)) {
            switchToBuiltInWebPlayer(emb)
        } else {
            runOnUiThread {
                Toast.makeText(this, "پخش این ویدیو ناموفق بود؛ از منوی پلیرها گزینه دیگری را امتحان کنید", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun switchToSecondaryInternalPlayer(
        streamUrl: String,
        playerView: PlayerView,
        mpTextureView: TextureView,
        loadingOverlay: View
    ) {
        activePlayerMode = 1
        exoPlayer?.playWhenReady = false
        embedWebView?.visibility = View.GONE
        playerView.visibility = View.GONE
        mpTextureView.visibility = View.VISIBLE
        mpControlsOverlay?.visibility = View.VISIBLE
        loadingOverlay.visibility = View.GONE
        liveSubBoxRef?.bringToFront()
        mpControlsOverlay?.bringToFront()
        topBarRef?.bringToFront()

        releaseMediaPlayer()
        mpPrepared = false

        val headers = HashMap<String, String>().apply {
            put("User-Agent", AnimeScraper.UA)
            capturedReferer?.let { put("Referer", it) }
            capturedOrigin?.let { put("Origin", it) }
        }

        fun prepareOnSurface(st: SurfaceTexture) {
            try {
                mpSurface?.release()
                val surf = Surface(st).also { mpSurface = it }
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setSurface(surf)
                    setDataSource(this@PlayerActivity, Uri.parse(streamUrl), headers)
                    setOnPreparedListener { readyMp ->
                        mpPrepared = true
                        val vw = readyMp.videoWidth
                        val vh = readyMp.videoHeight
                        val root = rootFrameRef
                        if (vw > 0 && vh > 0 && root != null) {
                            val pw = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                            val ph = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
                            val scale = minOf(pw.toFloat() / vw, ph.toFloat() / vh)
                            mpTextureView.layoutParams = FrameLayout.LayoutParams(
                                (vw * scale).toInt(),
                                (vh * scale).toInt(),
                                Gravity.CENTER
                            )
                        }
                        mpSeekBar?.max = readyMp.duration.coerceAtLeast(0)
                        mpTimeTotal?.text = formatMs(readyMp.duration)
                        readyMp.start()
                        mpPlayPauseBtn?.text = "❚❚"
                        mainHandler.removeCallbacks(mpProgressRunnable)
                        mainHandler.post(mpProgressRunnable)
                        scheduleHideMpControls()
                    }
                    setOnErrorListener { _, _, _ ->
                        mpPrepared = false
                        triggerAutoPlaybackRecovery(streamUrl)
                        true
                    }
                    prepareAsync()
                }
                mediaPlayer = mp
            } catch (_: Exception) {
                Toast.makeText(this, "خطا در راه‌اندازی پلیر داخلی ۲", Toast.LENGTH_SHORT).show()
            }
        }

        val existingSt = mpTextureView.surfaceTexture
        if (mpTextureView.isAvailable && existingSt != null) {
            prepareOnSurface(existingSt)
        } else {
            mpTextureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    prepareOnSurface(st)
                }
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
    }

    private fun showPlayerPickerDialog(
        playerView: PlayerView,
        mpTextureView: TextureView,
        loadingOverlay: View
    ) {
        val currentUrl = capturedStreamUrl
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val glassBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#D6171C2A"), Color.parseColor("#CC0E121D"))
        ).apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        headerRow.addView(TextView(this).apply {
            text = "انتخاب پلیر پخش"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#B8C6DA"))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { dialog.dismiss() }
        })
        box.addView(headerRow)

        val items = listOf(
            Triple("پلیر داخلی ۱ (ExoPlayer)", "▶", 0),
            Triple("پلیر داخلی ۲ (MediaPlayer)", "◉", 1),
            Triple("پلیر وب داخلی (پشتیبان)", "WEB", 6),
            Triple("پلیر پیش‌فرض گوشی", "★", 2),
            Triple("MX Player", "MX", 3),
            Triple("VLC Player", "VLC", 4),
            Triple("سایر پلیرهای گوشی", "⋯", 5)
        )

        items.forEach { (label, badgeText, code) ->
            val isActive = (code == 0 && activePlayerMode == 0) || (code == 1 && activePlayerMode == 1)
            val rowBg = GradientDrawable().apply {
                setColor(Color.parseColor(if (isActive) "#38FF6B1A" else "#1FFFFFFF"))
                cornerRadius = dp(11).toFloat()
                setStroke(dp(1), Color.parseColor(if (isActive) "#CCFF6B1A" else "#26FFFFFF"))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = rowBg
                setPadding(dp(11), dp(8), dp(11), dp(8))
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    when (code) {
                        0 -> {
                            if (!currentUrl.isNullOrBlank()) {
                                activePlayerMode = 0
                                releaseMediaPlayer()
                                mpControlsOverlay?.visibility = View.GONE
                                embedWebView?.visibility = View.GONE
                                mpTextureView.visibility = View.GONE
                                loadingOverlay.visibility = View.GONE
                                playerView.visibility = View.VISIBLE
                                exoPlayer?.playWhenReady = true
                                liveSubBoxRef?.bringToFront()
                                topBarRef?.bringToFront()
                            } else {
                                Toast.makeText(this@PlayerActivity, "لطفاً چند ثانیه صبر کنید", Toast.LENGTH_SHORT).show()
                            }
                        }
                        1 -> {
                            if (!currentUrl.isNullOrBlank()) {
                                switchToSecondaryInternalPlayer(currentUrl, playerView, mpTextureView, loadingOverlay)
                            } else {
                                Toast.makeText(this@PlayerActivity, "لطفاً چند ثانیه صبر کنید", Toast.LENGTH_SHORT).show()
                            }
                        }
                        2 -> if (!currentUrl.isNullOrBlank()) openInExternalPlayer(this@PlayerActivity, currentUrl)
                        3 -> if (!currentUrl.isNullOrBlank()) {
                            val pkg = if (isPackageInstalled("com.mxtech.videoplayer.pro")) "com.mxtech.videoplayer.pro" else "com.mxtech.videoplayer.ad"
                            openInExternalPlayer(this@PlayerActivity, currentUrl, preferredPackage = pkg)
                        }
                        4 -> if (!currentUrl.isNullOrBlank()) openInExternalPlayer(this@PlayerActivity, currentUrl, preferredPackage = "org.videolan.vlc")
                        5 -> if (!currentUrl.isNullOrBlank()) openInExternalPlayer(this@PlayerActivity, currentUrl, useChooser = true)
                        6 -> {
                            val target = currentEmbedUrl ?: intent.getStringExtra("ep_url")
                            if (!target.isNullOrBlank() && target.startsWith("http")) {
                                switchToBuiltInWebPlayer(target)
                            } else {
                                Toast.makeText(this@PlayerActivity, "لینک وب برای این قسمت در دسترس نیست", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            val badge = TextView(this).apply {
                text = badgeText
                setTextColor(if (isActive) Color.WHITE else Color.parseColor("#FFD02E"))
                textSize = if (badgeText.length > 1) 9.5f else 11.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (isActive) "#E6FF6B1A" else "#33000000"))
                    cornerRadius = dp(7).toFloat()
                }
            }
            val labelTxt = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setTypeface(typeface, if (isActive) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                textDirection = View.TEXT_DIRECTION_RTL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(10)
                }
            }
            row.addView(badge, LinearLayout.LayoutParams(dp(30), dp(24)))
            row.addView(labelTxt)

            box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            })
        }

        dialog.setContentView(box)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.45f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    attributes = attributes.apply { blurBehindRadius = 24 }
                } catch (_: Exception) {
                }
            }
        }
        dialog.show()
        dialog.window?.setLayout(dp(280), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // قفل قطعی پخش ویدیو برای کاربران مهمان (بدون ورود/ثبت‌نام هرگز پخش نشود)
        val sp = getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE)
        val savedToken = sp.getString("auth_token", "") ?: ""
        if (savedToken.isBlank()) {
            Toast.makeText(this, "برای تماشای ویدیو ابتدا باید وارد حساب کاربری شوید یا ثبت‌نام کنید", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val epUrl = intent.getStringExtra("ep_url") ?: return finish()
        val subtitlesEnabled = intent.getBooleanExtra("subtitles_enabled", true) && sp.getBoolean("auto_fa_sub", true)
        persianSubEnabled = subtitlesEnabled
        selectedEngine = SubtitleTranslator.normalizeEngineKey(sp.getString("sub_engine", intent.getStringExtra("default_engine") ?: "auto"))
        activeEngineStatus = "موتور فعال: ${SubtitleTranslator.engineLabel(selectedEngine)} ✓"

        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
            .also { rootFrameRef = it }

        val wv = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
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
        root.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val playerView = (layoutInflater.inflate(R.layout.player_view_texture, root, false) as PlayerView).apply {
            useController = true
            setShowSubtitleButton(false)
            subtitleView?.visibility = View.GONE
            visibility = View.GONE
        }.also { playerViewRef = it }
        root.addView(playerView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val mpTextureView = TextureView(this).apply {
            visibility = View.GONE
            setOnClickListener {
                val c = mpControlsOverlay ?: return@setOnClickListener
                if (c.visibility == View.VISIBLE) {
                    c.visibility = View.GONE
                } else {
                    c.visibility = View.VISIBLE
                    scheduleHideMpControls()
                }
            }
        }.also { mpTextureViewRef = it }
        root.addView(mpTextureView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        val liveSubBox = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            maxLines = 3
            visibility = View.GONE
            isClickable = false
            isFocusable = false
            setPadding(dp(22), dp(9), dp(22), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F20A0D14"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
        }.also { liveSubBoxRef = it }
        root.addView(
            liveSubBox,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(dp(24), 0, dp(24), dp(14))
            }
        )

        val mpOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#66000000"))
            setPadding(dp(20), dp(14), dp(20), dp(18))
            setOnClickListener { visibility = View.GONE }
        }.also { mpControlsOverlay = it }

        val mpButtonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }
        fun ctrlCircle(textLabel: String, sizeDp: Int, action: () -> Unit): TextView {
            val gd = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#AA191C26"))
                setStroke(dp(1), Color.parseColor("#55FFFFFF"))
            }
            return TextView(this).apply {
                text = textLabel
                setTextColor(Color.WHITE)
                textSize = if (sizeDp >= 56) 20f else 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                background = gd
                isClickable = true
                setOnClickListener { action() }
            }
        }
        val rewindBtn = ctrlCircle("-10", 48) { seekMediaPlayerTo((mediaPlayer?.currentPosition ?: 0) - 10_000) }
        val playPauseBtn = ctrlCircle("❚❚", 60) {
            val mp = mediaPlayer ?: return@ctrlCircle
            if (!mpPrepared) return@ctrlCircle
            if (mp.isPlaying) {
                mp.pause()
                mpPlayPauseBtn?.text = "▶"
                mainHandler.removeCallbacks(hideMpControlsRunnable)
            } else {
                mp.start()
                mpPlayPauseBtn?.text = "❚❚"
                scheduleHideMpControls()
            }
        }.also { mpPlayPauseBtn = it }
        val forwardBtn = ctrlCircle("+10", 48) { seekMediaPlayerTo((mediaPlayer?.currentPosition ?: 0) + 10_000) }

        mpButtonsRow.addView(rewindBtn, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(24) })
        mpButtonsRow.addView(playPauseBtn, LinearLayout.LayoutParams(dp(60), dp(60)))
        mpButtonsRow.addView(forwardBtn, LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(24) })

        val mpSeekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(Color.parseColor("#AA0B0E14"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val timeNowTxt = TextView(this).apply {
            text = "00:00"
            setTextColor(Color.WHITE)
            textSize = 12f
        }.also { mpTimeNow = it }
        val seekBar = SeekBar(this).apply {
            progressTintList = ColorStateList.valueOf(Color.parseColor("#FF6B1A"))
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#FFD02E"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#66FFFFFF"))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = true
                    mainHandler.removeCallbacks(hideMpControlsRunnable)
                }
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) mpTimeNow?.text = formatMs(progress)
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = false
                    seekMediaPlayerTo(sb?.progress ?: 0)
                }
            })
        }.also { mpSeekBar = it }
        val timeTotalTxt = TextView(this).apply {
            text = "00:00"
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 12f
        }.also { mpTimeTotal = it }

        mpSeekRow.addView(timeNowTxt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        mpSeekRow.addView(seekBar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        mpSeekRow.addView(timeTotalTxt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })

        mpOverlay.addView(mpButtonsRow)
        mpOverlay.addView(mpSeekRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(mpOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val loadingOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#FF0B0E14"))
        }.also { loadingOverlayRef = it }
        loadingOverlay.addView(
            ProgressBar(this),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )
        root.addView(loadingOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // منوی کشویی کناری (به جای دکمه‌های ثابت روی تصویر) با پشتیبانی از کشیدن (Swipe) و لمس
        val panelWidthDp = 162
        drawerPanelWidthPx = dp(panelWidthDp).toFloat()

        val drawerWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            translationX = drawerPanelWidthPx
        }.also { topBarRef = it }

        val drawerHandle = TextView(this).apply {
            text = "‹"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            alpha = 0.78f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B8141824"))
                cornerRadii = floatArrayOf(
                    dp(14).toFloat(), dp(14).toFloat(),
                    0f, 0f,
                    0f, 0f,
                    dp(14).toFloat(), dp(14).toFloat()
                )
                setStroke(dp(1), Color.parseColor("#55FFFFFF"))
            }
            isClickable = true
            isFocusable = true
        }.also { drawerHandleRef = it }

        val drawerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#E6171C2A"), Color.parseColor("#DE0E121D"))
            ).apply {
                cornerRadii = floatArrayOf(
                    dp(16).toFloat(), dp(16).toFloat(),
                    0f, 0f,
                    0f, 0f,
                    dp(16).toFloat(), dp(16).toFloat()
                )
                setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
            }
        }

        val pickerBtn = makeUniformTopButton("پلیرها", "#E6FF6B1A") {
            setDrawerOpen(false)
            showPlayerPickerDialog(playerView, mpTextureView, loadingOverlay)
        }
        val subToggleBtn = makeUniformTopButton("مترجم فارسی ✓", "#D9228B4E") {
            setDrawerOpen(false)
            showSubtitleGlassDialog()
        }.also { subToggleBtnRef = it }
        val dlBtn = makeUniformTopButton("⬇ دانلود", "#CC1E2436") {
            setDrawerOpen(false)
            triggerDownloadFlow()
        }

        drawerPanel.addView(pickerBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(8) })
        drawerPanel.addView(subToggleBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(8) })
        drawerPanel.addView(dlBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)))
        updateSubToggleUi()

        var dragDownRawX = 0f
        var dragStartTransX = 0f
        var dragMoved = false
        val drawerTouchListener = View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragDownRawX = ev.rawX
                    dragStartTransX = drawerWrapper.translationX
                    dragMoved = false
                    drawerWrapper.animate().cancel()
                    mainHandler.removeCallbacks(autoCloseDrawerRunnable)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - dragDownRawX
                    if (kotlin.math.abs(dx) > dp(6)) dragMoved = true
                    val nextX = (dragStartTransX + dx).coerceIn(0f, drawerPanelWidthPx)
                    drawerWrapper.translationX = nextX
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragMoved) {
                        setDrawerOpen(!drawerOpen)
                    } else {
                        val shouldOpen = drawerWrapper.translationX < drawerPanelWidthPx * 0.55f
                        setDrawerOpen(shouldOpen)
                    }
                    true
                }
                else -> false
            }
        }
        drawerHandle.setOnTouchListener(drawerTouchListener)

        drawerWrapper.addView(drawerHandle, LinearLayout.LayoutParams(dp(28), dp(72)))
        drawerWrapper.addView(drawerPanel, LinearLayout.LayoutParams(dp(panelWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT))

        root.addView(
            drawerWrapper,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.RIGHT)
        )

        setContentView(root)

        fun startNativePlayback(streamUrl: String, reqHeaders: Map<String, String>) {
            val iframeOrigin = extractOrigin(currentEmbedUrl ?: epUrl)
            val refHeader = reqHeaders.entries.firstOrNull { it.key.equals("referer", ignoreCase = true) }?.value
                ?: (currentEmbedUrl ?: epUrl)
            val origHeader = reqHeaders.entries.firstOrNull { it.key.equals("origin", ignoreCase = true) }?.value
                ?: iframeOrigin
            val cookieHeader = try { CookieManager.getInstance().getCookie(streamUrl) } catch (_: Exception) { null }

            capturedStreamUrl = streamUrl
            capturedReferer = refHeader
            capturedOrigin = origHeader

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                activePlayerMode = 0
                embedWebView?.stopLoading()
                embedWebView?.visibility = View.GONE
                playerView.visibility = View.VISIBLE

                val safeHeaders = HashMap<String, String>()
                if (refHeader.isNotBlank()) safeHeaders["Referer"] = refHeader
                if (origHeader.isNotBlank()) safeHeaders["Origin"] = origHeader
                if (!cookieHeader.isNullOrBlank()) safeHeaders["Cookie"] = cookieHeader

                val dsFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(AnimeScraper.UA)
                    .setConnectTimeoutMs(5500)
                    .setReadTimeoutMs(6500)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(safeHeaders)

                val audioTee = createAudioTeeProcessor()
                val renderersFactory = object : DefaultRenderersFactory(this@PlayerActivity) {
                    override fun buildAudioSink(
                        context: Context,
                        enableFloatOutput: Boolean,
                        enableAudioTrackPlaybackParams: Boolean
                    ): AudioSink {
                        return DefaultAudioSink.Builder(context)
                            .setEnableFloatOutput(false)
                            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                            .setAudioProcessorChain(DefaultAudioSink.DefaultAudioProcessorChain(audioTee))
                            .build()
                    }
                }
                exoPlayer?.release()
                val player = ExoPlayer.Builder(this@PlayerActivity, renderersFactory)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
                    .build()
                    .also { exoPlayer = it }
                playerView.player = player

                exoStallWatchdog?.let { mainHandler.removeCallbacks(it) }
                val watchdog = Runnable {
                    if (!isFinishing && !isDestroyed && activePlayerMode == 0 && capturedStreamUrl == streamUrl) {
                        val st = exoPlayer?.playbackState ?: Player.STATE_IDLE
                        if (st != Player.STATE_READY) {
                            exoPlayer?.stop()
                            triggerAutoPlaybackRecovery(streamUrl)
                        }
                    }
                }.also { exoStallWatchdog = it }

                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            mainHandler.removeCallbacks(watchdog)
                        }
                    }
                    override fun onCues(cueGroup: CueGroup) {
                        // اگر ویدیو خودش زیرنویس داخلی (سافت‌ساب) دارد و زیرنویس سینک‌شده هنوز نیامده، بدون OCR و در 0ms ترجمه کن!
                        if (!persianSubEnabled || selectedEngine == "audio_ai" || syncedCues.isNotEmpty()) return
                        val rawLine = cueGroup.cues
                            .mapNotNull { it.text?.toString()?.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                        if (rawLine.isBlank()) {
                            liveSubBoxRef?.visibility = View.GONE
                            return
                        }
                        if (rawLine.any { it in '\u0600'..'\u06FF' }) {
                            showLivePersianSub(rawLine)
                            return
                        }
                        val norm = rawLine.lowercase()
                        val engSnap = SubtitleTranslator.normalizeEngineKey(selectedEngine)
                        val key = "$engSnap:$norm"
                        val cached = liveTransCache[key]
                        if (cached != null) {
                            showLivePersianSub(cached)
                            return
                        }
                        activeTransJob?.cancel()
                        activeTransJob = lifecycleScope.launch(Dispatchers.IO) {
                            val (fa, _) = SubtitleTranslator.translateLiveLine(rawLine, engSnap)
                            if (fa.isNotBlank()) {
                                liveTransCache[key] = fa
                                withContext(Dispatchers.Main) {
                                    if (persianSubEnabled && syncedCues.isEmpty()) showLivePersianSub(fa)
                                }
                            }
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        mainHandler.removeCallbacks(watchdog)
                        triggerAutoPlaybackRecovery(streamUrl)
                    }
                })

                player.setMediaItem(MediaItem.fromUri(Uri.parse(streamUrl)))
                player.prepare()
                player.playWhenReady = true
                mainHandler.postDelayed(watchdog, 7500L)
                loadingOverlay.visibility = View.GONE
                liveSubBoxRef?.bringToFront()
                topBarRef?.bringToFront()
                mainHandler.removeCallbacks(syncedSubTicker)
                mainHandler.post(syncedSubTicker)
                startSyncedSubtitleLoad()
                mainHandler.removeCallbacks(liveOcrTicker)
                mainHandler.postDelayed(liveOcrTicker, 400)
            }
        }

        playNativeCallback = { u, h -> startNativePlayback(u, h) }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString() ?: return false
                val low = u.lowercase()
                if (adDomains.any { low.contains(it) }) return true
                if ((low.contains(".m3u8") || low.contains(".mp4") || low.contains("/stream/")) && !low.contains(".ts")) {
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
                if ((low.contains(".vtt") || low.contains(".srt")) && !low.contains("thumb") && !low.contains("sprite")) {
                    if (interceptedSubUrl == null) {
                        interceptedSubUrl = u
                        startSyncedSubtitleLoad(subUrlOverride = u, forceReload = true)
                    }
                }
                val isVideoStream = (low.contains(".m3u8") || low.contains(".mp4") || low.contains("/stream/")) && !low.contains(".ts") && !low.contains("ads")
                if (isVideoStream && activePlayerMode != 2 && u !in failedStreamUrls && streamCaptured.compareAndSet(false, true)) {
                    startNativePlayback(u, request.requestHeaders ?: emptyMap())
                }
                return super.shouldInterceptRequest(view, request)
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
            wv.visibility = View.VISIBLE
            wv.loadUrl(embedUrl, mapOf("Referer" to epUrl))
            topBarRef?.bringToFront()

            mainHandler.postDelayed({
                if (!streamCaptured.get() && !isFinishing && !isDestroyed) {
                    loadingOverlay.visibility = View.GONE
                    topBarRef?.bringToFront()
                }
            }, 7000)
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(liveOcrTicker)
        mainHandler.removeCallbacks(syncedSubTicker)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (streamCaptured.get()) {
            mainHandler.removeCallbacks(liveOcrTicker)
            mainHandler.removeCallbacks(syncedSubTicker)
            mainHandler.post(syncedSubTicker)
            mainHandler.postDelayed(liveOcrTicker, 250)
        }
    }

    private fun releaseMediaPlayer() {
        mpPrepared = false
        mainHandler.removeCallbacks(mpProgressRunnable)
        mainHandler.removeCallbacks(hideMpControlsRunnable)
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        mediaPlayer?.release()
        mediaPlayer = null
        mpSurface?.release()
        mpSurface = null
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        textRecognizer?.close()
        textRecognizer = null
        exoPlayer?.release()
        releaseMediaPlayer()
        embedWebView?.destroy()
        super.onDestroy()
    }
}
