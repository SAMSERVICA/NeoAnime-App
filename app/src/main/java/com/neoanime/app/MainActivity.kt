package com.neoanime.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch

private val BgDark = Color(0xFF05070E)
private val CardDark = Color(0xFF0D1322)
private val NeonBlue = Color(0xFF00E5FF)
private val IceBlue = Color(0xFFA5F3FC)
private val TextWhite = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDark,
                    surface = CardDark,
                    primary = NeonBlue,
                    secondary = IceBlue,
                    onBackground = TextWhite,
                    onSurface = TextWhite
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    CyberAnimeApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CyberAnimeApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var liveConfig by remember { mutableStateOf<LiveConfig?>(null) }
    var syncLoading by remember { mutableStateOf(true) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var showNotice by remember { mutableStateOf(false) }

    var sourceIndex by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedDetail by remember { mutableStateOf<AnimeDetail?>(null) }

    fun loadHome(idx: Int = sourceIndex) {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                items = AnimeScraper.getHome(idx)
            } catch (e: Exception) {
                errorMsg = "خطا در دریافت لیست انیمه‌ها. اتصال اینترنت یا فیلترشکن را بررسی کنید.\n(${e.message})"
            } finally {
                loading = false
            }
        }
    }

    fun syncAndStart() {
        scope.launch {
            syncLoading = true
            syncError = null
            try {
                val cfg = RemoteConfig.fetch()
                liveConfig = cfg
                if (cfg.noticeEnabled && cfg.noticeText.isNotBlank()) {
                    showNotice = true
                }
                if (!cfg.maintenanceMode && !(cfg.forceUpdate && cfg.latestVersion > RemoteConfig.CURRENT_VERSION_CODE)) {
                    sourceIndex = 0
                    loadHome(0)
                }
            } catch (e: Exception) {
                syncError = "خطا در اتصال به سرور مرکزی.\nلطفاً اینترنت خود را بررسی کنید.\n(${e.message})"
            } finally {
                syncLoading = false
            }
        }
    }

    fun doSearch() {
        if (searchQuery.isBlank()) {
            loadHome()
            return
        }
        scope.launch {
            loading = true
            errorMsg = null
            try {
                val res = AnimeScraper.search(searchQuery, sourceIndex)
                items = res
                if (res.isEmpty()) errorMsg = "انیمه‌ای با این نام پیدا نشد."
            } catch (e: Exception) {
                errorMsg = "خطا در جستجو: ${e.message}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { syncAndStart() }

    if (syncLoading) {
        Box(
            modifier = Modifier.fillMaxSize().background(BgDark),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("KUROSTREAM", color = NeonBlue, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Spacer(modifier = Modifier.height(16.dp))
                CircularProgressIndicator(color = NeonBlue, trackColor = CardDark)
            }
        }
        return
    }

    if (syncError != null || liveConfig == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(BgDark).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(syncError ?: "خطا در دریافت تنظیمات", color = IceBlue, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { syncAndStart() },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = BgDark)
                ) {
                    Text("تلاش مجدد", fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    val cfg = liveConfig!!

    if (cfg.maintenanceMode) {
        Box(
            modifier = Modifier.fillMaxSize().background(BgDark).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardDark)
                    .border(1.dp, NeonBlue.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("حالت تعمیرات", color = NeonBlue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                Text(cfg.maintenanceMessage, color = TextWhite, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = { syncAndStart() },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = BgDark)
                ) {
                    Text("بررسی مجدد", fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    if (cfg.forceUpdate && cfg.latestVersion > RemoteConfig.CURRENT_VERSION_CODE) {
        Box(
            modifier = Modifier.fillMaxSize().background(BgDark).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardDark)
                    .border(1.dp, NeonBlue.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("نسخه جدید منتشر شد", color = NeonBlue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                Text("برای ادامه استفاده، لطفاً نسخه جدید KuroStream را دانلود و نصب کنید.", color = TextWhite, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        if (cfg.updateUrl.startsWith("http")) {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cfg.updateUrl)))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = BgDark)
                ) {
                    Text("دانلود نسخه جدید", fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    if (showNotice) {
        AlertDialog(
            onDismissRequest = { showNotice = false },
            containerColor = CardDark,
            title = { Text(cfg.noticeTitle, color = NeonBlue, fontWeight = FontWeight.Bold) },
            text = { Text(cfg.noticeText, color = TextWhite) },
            confirmButton = {
                Button(
                    onClick = { showNotice = false },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = BgDark)
                ) {
                    Text("متوجه شدم", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    val detail = selectedDetail
    if (detail != null) {
        DetailScreen(
            detail = detail,
            onBack = { selectedDetail = null },
            onPlayEpisode = { ep ->
                scope.launch {
                    loading = true
                    try {
                        val target = AnimeScraper.getWatchTarget(ep.url)
                        val intent = Intent(ctx, PlayerActivity::class.java).apply {
                            putExtra("embed_url", target.embedUrl)
                            putExtra("referer", target.referer)
                            putExtra("title", "${detail.title} - Ep ${ep.number}")
                            putExtra("subtitles_enabled", cfg.subtitlesEnabled)
                        }
                        ctx.startActivity(intent)
                    } catch (e: Exception) {
                        errorMsg = "خطا در باز کردن پلیر: ${e.message}"
                    } finally {
                        loading = false
                    }
                }
            }
        )
        return
    }

    val serverLabels = (1..cfg.sources.size.coerceAtLeast(1)).map { "سرور $it" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDark, Color(0xFF070C18), BgDark)))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "KUROSTREAM",
                    color = NeonBlue,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp
                )
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(2.dp)
                        .background(Brush.horizontalGradient(listOf(NeonBlue, IceBlue, Color.Transparent)))
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                serverLabels.forEachIndexed { idx, label ->
                    val selected = sourceIndex == idx
                    FilterChip(
                        selected = selected,
                        onClick = {
                            sourceIndex = idx
                            loadHome(idx)
                        },
                        label = {
                            Text(
                                label,
                                fontSize = 11.sp,
                                color = if (selected) BgDark else IceBlue,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonBlue,
                            containerColor = CardDark
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = NeonBlue.copy(alpha = 0.4f),
                            selectedBorderColor = IceBlue
                        ),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
                IconButton(onClick = { syncAndStart() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = IceBlue)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("جستجوی انیمه (قدیمی و جدید)...", color = TextMuted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonBlue,
                    unfocusedBorderColor = IceBlue.copy(alpha = 0.35f),
                    focusedTextColor = TextWhite,
                    unfocusedTextColor = TextWhite,
                    cursorColor = NeonBlue,
                    focusedContainerColor = CardDark,
                    unfocusedContainerColor = CardDark
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            FilledIconButton(
                onClick = { doSearch() },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = NeonBlue)
            ) {
                Icon(Icons.Default.Search, contentDescription = "Search", tint = BgDark)
            }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NeonBlue, trackColor = CardDark)
            }
        } else if (errorMsg != null) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(errorMsg!!, color = IceBlue, textAlign = TextAlign.Center)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items) { anime ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardDark)
                            .border(
                                BorderStroke(1.dp, Brush.verticalGradient(listOf(NeonBlue.copy(alpha = 0.7f), IceBlue.copy(alpha = 0.15f)))),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable {
                                scope.launch {
                                    loading = true
                                    try {
                                        selectedDetail = AnimeScraper.getDetails(anime.url)
                                    } catch (e: Exception) {
                                        errorMsg = "خطا در دریافت قسمت‌ها: ${e.message}"
                                    } finally {
                                        loading = false
                                    }
                                }
                            }
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(ctx)
                                .data(anime.poster)
                                .addHeader("User-Agent", AnimeScraper.UA)
                                .crossfade(true)
                                .build(),
                            contentDescription = anime.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(215.dp)
                        )
                        Text(
                            text = anime.title,
                            color = TextWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DetailScreen(detail: AnimeDetail, onBack: () -> Unit, onPlayEpisode: (EpisodeItem) -> Unit) {
    val ctx = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = NeonBlue)
            }
            Text(
                text = detail.title,
                color = TextWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = ImageRequest.Builder(ctx)
                    .data(detail.poster)
                    .addHeader("User-Agent", AnimeScraper.UA)
                    .build(),
                contentDescription = detail.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(120.dp)
                    .height(175.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, NeonBlue.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = detail.description.ifBlank { "برای پخش با زیرنویس فارسی، یکی از قسمت‌های زیر را انتخاب کنید." },
                color = IceBlue.copy(alpha = 0.85f),
                fontSize = 13.sp,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text("قسمت‌ها (${detail.episodes.size})", color = NeonBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(8.dp))

        detail.episodes.forEach { ep ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardDark)
                    .border(1.dp, IceBlue.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                    .clickable { onPlayEpisode(ep) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("قسمت ${ep.number}", color = TextWhite, fontWeight = FontWeight.SemiBold)
                    if (ep.title.isNotBlank()) {
                        Text(ep.title, color = IceBlue.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = NeonBlue)
            }
        }
    }
}
