package com.neoanime.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val IceGlass = Color(0xFFA5F3FC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LiquidGlassAnimeApp()
        }
    }
}

private fun loadLocalFavorites(ctx: Context): List<AnimeItem> {
    val sp = ctx.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE)
    val arr = JSONArray(sp.getString("favs", "[]") ?: "[]")
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        AnimeItem(o.optString("url"), o.optString("title"), o.optString("poster"))
    }
}

private fun toggleLocalFavorite(ctx: Context, item: AnimeItem): List<AnimeItem> {
    val sp = ctx.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE)
    val list = loadLocalFavorites(ctx).toMutableList()
    if (list.any { it.url == item.url }) list.removeAll { it.url == item.url } else list.add(0, item)
    val arr = JSONArray()
    list.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title).put("poster", it.poster)) }
    sp.edit().putString("favs", arr.toString()).apply()
    return list
}

@Composable
fun LiquidGlassAnimeApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE) }

    var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", true)) }
    var accentIdx by remember { mutableIntStateOf(prefs.getInt("accent_idx", 0)) }
    val accentColors = listOf(Color(0xFFE85D0C), Color(0xFF1D4FD7), Color(0xFF00806F), Color(0xFFD6336C))
    val accentColor = accentColors.getOrElse(accentIdx) { accentColors[0] }

    var activeTab by remember { mutableIntStateOf(0) } // 0: خانه, 1: جستجو, 2: لیست من, 3: حساب و تنظیمات
    var librarySubTab by remember { mutableIntStateOf(0) } // 0: علاقه‌مندی‌ها, 1: تاریخچه

    var authToken by remember { mutableStateOf(prefs.getString("auth_token", "") ?: "") }
    var userProfile by remember { mutableStateOf<UserProfile?>(null) }
    var emailInput by remember { mutableStateOf("") }
    var passInput by remember { mutableStateOf("") }
    var isRegisterMode by remember { mutableStateOf(false) }
    var authMsg by remember { mutableStateOf<String?>(null) }
    var authLoading by remember { mutableStateOf(false) }

    var liveConfig by remember { mutableStateOf<LiveConfig?>(null) }
    var syncLoading by remember { mutableStateOf(true) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var showNotice by remember { mutableStateOf(false) }

    var items by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
    var favorites by remember { mutableStateOf(loadLocalFavorites(ctx)) }
    var history by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedGenre by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("") }
    var selectedSort by remember { mutableStateOf("") }

    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedDetail by remember { mutableStateOf<AnimeDetail?>(null) }

    val bgBrush = if (darkMode) {
        Brush.linearGradient(listOf(Color(0xFF1A1420), Color(0xFF0D1626), Color(0xFF101C22)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFF6E9DC), Color(0xFFDFE9FB), Color(0xFFF3DFE9)))
    }
    val glassBg = if (darkMode) Color(0xFF182130).copy(alpha = 0.78f) else Color(0xFFFFFFFF).copy(alpha = 0.72f)
    val glassBorder = if (darkMode) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.65f)
    val textMain = if (darkMode) Color(0xFFF2F6FC) else Color(0xFF13202F)
    val textSub = if (darkMode) Color(0xFFC6D2E2) else Color(0xFF3C4C5F)

    fun refreshCloudLibrary(tok: String) {
        if (tok.isBlank()) return
        scope.launch {
            try {
                userProfile = AuthApi.me(tok)
                val lib = AuthApi.fetchLibrary(tok)
                favorites = lib.favorites
                history = lib.history
            } catch (_: Exception) {
            }
        }
    }

    fun loadHome() {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                items = AnimeScraper.getHomeSilentFailover()
            } catch (e: Exception) {
                errorMsg = "دریافت انیمه‌ها ناموفق بود: ${e.message}"
            } finally {
                loading = false
            }
        }
    }

    fun runSearch() {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                items = AnimeScraper.searchAdvancedSilentFailover(
                    query = searchQuery,
                    genre = selectedGenre,
                    status = selectedStatus,
                    type = selectedType,
                    sort = selectedSort
                )
            } catch (e: Exception) {
                errorMsg = "جستجو ناموفق بود: ${e.message}"
            } finally {
                loading = false
            }
        }
    }

    fun syncBoot() {
        scope.launch {
            syncLoading = true
            syncError = null
            try {
                val cfg = RemoteConfig.fetch()
                liveConfig = cfg
                if (cfg.noticeEnabled && cfg.noticeText.isNotBlank()) showNotice = true
                if (authToken.isNotBlank()) refreshCloudLibrary(authToken)
                if (!cfg.maintenanceMode && !(cfg.forceUpdate && cfg.latestVersion > RemoteConfig.CURRENT_VERSION_CODE)) {
                    loadHome()
                }
            } catch (e: Exception) {
                syncError = "خطا در اتصال به سرور: ${e.message}"
            } finally {
                syncLoading = false
            }
        }
    }

    LaunchedEffect(Unit) { syncBoot() }

    Box(modifier = Modifier.fillMaxSize().background(bgBrush)) {
        Box(
            modifier = Modifier
                .size(280.dp)
                .offset(x = (-70).dp, y = (-60).dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = if (darkMode) 0.25f else 0.32f))
        )
        Box(
            modifier = Modifier
                .size(300.dp)
                .align(Alignment.TopEnd)
                .offset(x = 90.dp, y = 110.dp)
                .clip(CircleShape)
                .background(IceGlass.copy(alpha = if (darkMode) 0.22f else 0.35f))
        )

        if (syncLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("KUROSTREAM", color = textMain, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(14.dp))
                    CircularProgressIndicator(color = accentColor)
                }
            }
            return@Box
        }

        if (syncError != null || liveConfig == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.clip(RoundedCornerShape(26.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(26.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(syncError ?: "خطا", color = textMain, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { syncBoot() }, colors = ButtonDefaults.buttonColors(containerColor = accentColor)) {
                        Text("تلاش مجدد", color = Color.White)
                    }
                }
            }
            return@Box
        }

        val cfg = liveConfig!!

        if (cfg.maintenanceMode) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.clip(RoundedCornerShape(26.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(26.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("حالت تعمیرات", color = accentColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(cfg.maintenanceMessage, color = textMain, textAlign = TextAlign.Center)
                }
            }
            return@Box
        }

        if (cfg.forceUpdate && cfg.latestVersion > RemoteConfig.CURRENT_VERSION_CODE) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.clip(RoundedCornerShape(26.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(26.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("نسخه جدید منتشر شد", color = accentColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { if (cfg.updateUrl.startsWith("http")) ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cfg.updateUrl))) },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                    ) { Text("دانلود نسخه جدید", color = Color.White) }
                }
            }
            return@Box
        }

        if (showNotice) {
            AlertDialog(
                onDismissRequest = { showNotice = false },
                containerColor = glassBg,
                title = { Text(cfg.noticeTitle, color = accentColor, fontWeight = FontWeight.Bold) },
                text = { Text(cfg.noticeText, color = textMain) },
                confirmButton = {
                    Button(onClick = { showNotice = false }, colors = ButtonDefaults.buttonColors(containerColor = accentColor)) {
                        Text("باشه", color = Color.White)
                    }
                }
            )
        }

        val detail = selectedDetail
        if (detail != null) {
            val isFav = favorites.any { it.url == detail.url }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(26.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedDetail = null }) { Icon(Icons.Default.ArrowBack, contentDescription = null, tint = textMain) }
                    Text(detail.title, color = textMain, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        val animeItem = AnimeItem(detail.url, detail.title, detail.poster)
                        if (authToken.isNotBlank()) {
                            scope.launch {
                                try {
                                    AuthApi.toggleFavorite(authToken, animeItem)
                                    refreshCloudLibrary(authToken)
                                } catch (_: Exception) {
                                    favorites = toggleLocalFavorite(ctx, animeItem)
                                }
                            }
                        } else {
                            favorites = toggleLocalFavorite(ctx, animeItem)
                        }
                    }) {
                        Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = null, tint = accentColor)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(24.dp)).padding(12.dp)) {
                    AsyncImage(
                        model = ImageRequest.Builder(ctx).data(detail.poster).addHeader("User-Agent", AnimeScraper.UA).build(),
                        contentDescription = detail.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(110.dp).height(160.dp).clip(RoundedCornerShape(16.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(detail.description.ifBlank { "لیست کامل قسمت‌ها آماده پخش است." }, color = textSub, fontSize = 13.sp)
                }
                Spacer(Modifier.height(14.dp))
                Text("همه قسمت‌ها (${detail.episodes.size})", color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                detail.episodes.forEach { ep ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(glassBg)
                            .border(1.dp, glassBorder, RoundedCornerShape(18.dp))
                            .clickable {
                                if (authToken.isNotBlank()) {
                                    scope.launch {
                                        AuthApi.saveHistory(authToken, AnimeItem(detail.url, detail.title, detail.poster), ep.number)
                                        refreshCloudLibrary(authToken)
                                    }
                                }
                                val intent = Intent(ctx, PlayerActivity::class.java).apply {
                                    putExtra("ep_url", ep.url)
                                    putExtra("title", "${detail.title} Ep ${ep.number}")
                                    putExtra("subtitles_enabled", cfg.subtitlesEnabled)
                                }
                                ctx.startActivity(intent)
                            }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("قسمت ${ep.number}", color = textMain, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = accentColor)
                    }
                }
            }
            return@Box
        }

        Column(modifier = Modifier.fillMaxSize().padding(bottom = 86.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(glassBg)
                    .border(1.dp, glassBorder, RoundedCornerShape(28.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("KUROSTREAM", color = textMain, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    Text(
                        when (activeTab) {
                            0 -> "خانه · همه انیمه‌ها"
                            1 -> "جستجوی پیشرفته و فیلتر"
                            2 -> "لیست من و تاریخچه"
                            else -> if (userProfile != null) userProfile!!.email else "حساب کاربری و تنظیمات"
                        },
                        color = textSub,
                        fontSize = 11.5.sp
                    )
                }
                if (userProfile?.isVip == true) {
                    Text(
                        "★ VIP",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(accentColor).padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                } else {
                    IconButton(onClick = { syncBoot() }) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = textMain)
                    }
                }
            }

            when (activeTab) {
                0, 1 -> {
                    if (activeTab == 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("نام انیمه...", color = textSub) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            FloatingActionButton(
                                onClick = { runSearch() },
                                containerColor = accentColor,
                                contentColor = Color.White
                            ) { Icon(Icons.Default.Search, contentDescription = null) }
                        }

                        // فیلترهای ژانر، وضعیت، نوع و مرتب‌سازی
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("" to "همه ژانرها", "action" to "اکشن", "fantasy" to "فانتزی", "isekai" to "ایسکای", "sci-fi" to "علمی‌تخیلی", "romance" to "عاشقانه").forEach { (k, label) ->
                                FilterChip(
                                    selected = selectedGenre == k,
                                    onClick = { selectedGenre = k; runSearch() },
                                    label = { Text(label, fontSize = 11.5.sp) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("" to "همه وضعیت‌ها", "ongoing" to "در حال پخش", "completed" to "پایان‌یافته").forEach { (k, label) ->
                                FilterChip(
                                    selected = selectedStatus == k,
                                    onClick = { selectedStatus = k; runSearch() },
                                    label = { Text(label, fontSize = 11.5.sp) }
                                )
                            }
                            listOf("" to "همه نوع‌ها", "tv" to "سریالی", "movie" to "سینمایی").forEach { (k, label) ->
                                FilterChip(
                                    selected = selectedType == k,
                                    onClick = { selectedType = k; runSearch() },
                                    label = { Text(label, fontSize = 11.5.sp) }
                                )
                            }
                            listOf("" to "پیش‌فرض", "recently_updated" to "جدیدترین", "most_viewed" to "پربازدید").forEach { (k, label) ->
                                FilterChip(
                                    selected = selectedSort == k,
                                    onClick = { selectedSort = k; runSearch() },
                                    label = { Text(label, fontSize = 11.5.sp) }
                                )
                            }
                        }
                    }

                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = accentColor)
                        }
                    } else if (errorMsg != null) {
                        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                            Text(errorMsg!!, color = textSub, textAlign = TextAlign.Center)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(items) { anime ->
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(glassBg)
                                        .border(1.dp, glassBorder, RoundedCornerShape(22.dp))
                                        .clickable {
                                            scope.launch {
                                                loading = true
                                                try { selectedDetail = AnimeScraper.getDetails(anime.url) }
                                                finally { loading = false }
                                            }
                                        }
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(ctx).data(anime.poster).addHeader("User-Agent", AnimeScraper.UA).crossfade(true).build(),
                                        contentDescription = anime.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().height(210.dp)
                                    )
                                    Text(
                                        anime.title,
                                        color = textMain,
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

                2 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { librarySubTab = 0 },
                            colors = ButtonDefaults.buttonColors(containerColor = if (librarySubTab == 0) accentColor else glassBg),
                            modifier = Modifier.weight(1f)
                        ) { Text("علاقه‌مندی‌ها (${favorites.size})", color = if (librarySubTab == 0) Color.White else textMain) }
                        Button(
                            onClick = { librarySubTab = 1 },
                            colors = ButtonDefaults.buttonColors(containerColor = if (librarySubTab == 1) accentColor else glassBg),
                            modifier = Modifier.weight(1f)
                        ) { Text("تاریخچه (${history.size})", color = if (librarySubTab == 1) Color.White else textMain) }
                    }

                    if (librarySubTab == 0) {
                        if (favorites.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("لیست علاقه‌مندی‌ها خالی است.", color = textSub)
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(favorites) { anime ->
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(22.dp))
                                            .background(glassBg)
                                            .border(1.dp, glassBorder, RoundedCornerShape(22.dp))
                                            .clickable {
                                                scope.launch {
                                                    loading = true
                                                    try { selectedDetail = AnimeScraper.getDetails(anime.url) }
                                                    finally { loading = false }
                                                }
                                            }
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(ctx).data(anime.poster).addHeader("User-Agent", AnimeScraper.UA).build(),
                                            contentDescription = anime.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(210.dp)
                                        )
                                        Text(anime.title, color = textMain, fontSize = 13.sp, maxLines = 2, modifier = Modifier.padding(10.dp))
                                    }
                                }
                            }
                        }
                    } else {
                        if (history.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("هنوز تاریخچه تماشایی ثبت نشده است.", color = textSub)
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                                history.forEach { h ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 5.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(glassBg)
                                            .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
                                            .clickable {
                                                scope.launch {
                                                    loading = true
                                                    try { selectedDetail = AnimeScraper.getDetails(h.url) }
                                                    finally { loading = false }
                                                }
                                            }
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(ctx).data(h.poster).addHeader("User-Agent", AnimeScraper.UA).build(),
                                            contentDescription = h.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.width(56.dp).height(76.dp).clip(RoundedCornerShape(12.dp))
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(h.title, color = textMain, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("آخرین قسمت دیده شده: قسمت ${h.episodeNum}", color = accentColor, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // کارت حساب کاربری Neon
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(26.dp)).padding(16.dp)
                        ) {
                            Text("حساب کاربری (جیمیل)", color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(10.dp))
                            if (userProfile != null) {
                                Text("جیمیل: ${userProfile!!.email}", color = textMain, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (userProfile!!.isVip) "وضعیت اشتراک: ★ VIP فعال" else "وضعیت اشتراک: عادی (FREE)",
                                    color = if (userProfile!!.isVip) Color(0xFF35C759) else textSub,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        prefs.edit().remove("auth_token").apply()
                                        authToken = ""
                                        userProfile = null
                                        history = emptyList()
                                        favorites = loadLocalFavorites(ctx)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC0272D))
                                ) { Text("خروج از حساب", color = Color.White) }
                            } else {
                                OutlinedTextField(
                                    value = emailInput,
                                    onValueChange = { emailInput = it },
                                    label = { Text("جیمیل (example@gmail.com)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = passInput,
                                    onValueChange = { passInput = it },
                                    label = { Text("رمز عبور (حداقل ۶ کاراکتر)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (authMsg != null) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(authMsg!!, color = accentColor, fontSize = 12.sp)
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        enabled = !authLoading,
                                        onClick = {
                                            scope.launch {
                                                authLoading = true
                                                authMsg = null
                                                try {
                                                    val (tok, prof) = if (isRegisterMode) AuthApi.register(emailInput, passInput) else AuthApi.login(emailInput, passInput)
                                                    prefs.edit().putString("auth_token", tok).apply()
                                                    authToken = tok
                                                    userProfile = prof
                                                    refreshCloudLibrary(tok)
                                                } catch (e: Exception) {
                                                    authMsg = e.message
                                                } finally {
                                                    authLoading = false
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                                        modifier = Modifier.weight(1f)
                                    ) { Text(if (isRegisterMode) "ثبت‌نام با جیمیل" else "ورود به حساب", color = Color.White) }
                                    TextButton(onClick = { isRegisterMode = !isRegisterMode; authMsg = null }) {
                                        Text(if (isRegisterMode) "حساب دارم" else "ثبت‌نام جدید", color = textMain)
                                    }
                                }
                            }
                        }

                        // کارت ظاهر Liquid Glass
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(glassBg).border(1.dp, glassBorder, RoundedCornerShape(26.dp)).padding(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("حالت شب و روز", color = textMain, fontWeight = FontWeight.Bold)
                                    Text("تم شیشه‌ای Liquid Glass", color = textSub, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = darkMode,
                                    onCheckedChange = {
                                        darkMode = it
                                        prefs.edit().putBoolean("dark_mode", it).apply()
                                    }
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("رنگ اصلی (Accent)", color = textMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                accentColors.forEachIndexed { idx, col ->
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(col)
                                            .border(if (accentIdx == idx) 3.dp else 1.dp, if (accentIdx == idx) textMain else glassBorder, CircleShape)
                                            .clickable {
                                                accentIdx = idx
                                                prefs.edit().putInt("accent_idx", idx).apply()
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(glassBg)
                .border(1.dp, glassBorder, RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "خانه", Icons.Default.Home),
                Triple(1, "جستجو", Icons.Default.Search),
                Triple(2, "لیست من", Icons.Default.Favorite),
                Triple(3, "حساب", Icons.Default.Person)
            ).forEach { (idx, label, icon) ->
                val selected = activeTab == idx
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) accentColor.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { activeTab = idx }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(icon, contentDescription = label, tint = if (selected) accentColor else textSub)
                    Text(label, color = if (selected) textMain else textSub, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
