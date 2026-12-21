package com.neoanime.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                KuroStreamApp()
            }
        }
    }
}

private fun loadLocalFavorites(ctx: Context): List<AnimeItem> {
    val sp = ctx.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE)
    val arr = JSONArray(sp.getString("favs", "[]") ?: "[]")
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        AnimeItem(
            url = o.optString("url"),
            title = o.optString("title"),
            poster = o.optString("poster"),
            score = o.optString("score", ""),
            year = o.optString("year", "")
        )
    }
}

private fun saveLocalFavorites(ctx: Context, list: List<AnimeItem>) {
    val sp = ctx.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE)
    val arr = JSONArray()
    list.forEach {
        arr.put(
            JSONObject()
                .put("url", it.url)
                .put("title", it.title)
                .put("poster", it.poster)
                .put("score", it.score)
                .put("year", it.year)
        )
    }
    sp.edit().putString("favs", arr.toString()).apply()
}

@Composable
fun KuroStreamApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE) }

    var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", true)) }
    val primary = Color(0xFFC81047)
    val bgColor = if (darkMode) Color(0xFF0E1016) else Color(0xFFF7F8FA)
    val cardBg = if (darkMode) Color(0xFF191C26) else Color(0xFFFFFFFF)
    val inputBg = if (darkMode) Color(0xFF232735) else Color(0xFFF0F1F5)
    val borderColor = if (darkMode) Color(0xFF2D3244) else Color(0xFFE5E7EB)
    val textMain = if (darkMode) Color(0xFFF5F6FA) else Color(0xFF1A1D26)
    val textSub = if (darkMode) Color(0xFF9CA3AF) else Color(0xFF6B7280)

    val colorScheme = if (darkMode) {
        darkColorScheme(primary = primary, background = bgColor, surface = cardBg, onSurface = textMain, onBackground = textMain)
    } else {
        lightColorScheme(primary = primary, background = bgColor, surface = cardBg, onSurface = textMain, onBackground = textMain)
    }

    MaterialTheme(colorScheme = colorScheme) {
        var activeTab by remember { mutableIntStateOf(2) }
        var advancedSearchMode by remember { mutableStateOf(false) }
        var myListTab by remember { mutableIntStateOf(0) }

        var authToken by remember { mutableStateOf(prefs.getString("auth_token", "") ?: "") }
        var userProfile by remember { mutableStateOf<UserProfile?>(null) }
        var showAuthScreen by remember { mutableStateOf(false) }
        var pendingAnime by remember { mutableStateOf<AnimeItem?>(null) }

        val initialCreds = remember { CredentialVault.load(ctx) }
        var rememberMe by remember { mutableStateOf(initialCreds.first) }
        var emailInput by remember { mutableStateOf(initialCreds.second) }
        var passInput by remember { mutableStateOf(initialCreds.third) }
        var isRegisterMode by remember { mutableStateOf(initialCreds.second.isBlank()) }
        var authMsg by remember { mutableStateOf<String?>(null) }
        var authLoading by remember { mutableStateOf(false) }

        var liveConfig by remember { mutableStateOf(RemoteConfig.fallbackConfig()) }
        var showNotice by remember { mutableStateOf(false) }

        var homeCatalog by remember { mutableStateOf(HomeCatalog(emptyList(), emptyList(), emptyList())) }
        var homeLoading by remember { mutableStateOf(true) }
        var homeError by remember { mutableStateOf<String?>(null) }

        var searchResults by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
        var favorites by remember { mutableStateOf(loadLocalFavorites(ctx)) }
        var history by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
        var myListFilterText by remember { mutableStateOf("") }

        var searchQuery by remember { mutableStateOf("") }
        var selGenre by remember { mutableStateOf("" to "همه ژانرها") }
        var selStatus by remember { mutableStateOf("" to "همه وضعیت‌ها") }
        var selType by remember { mutableStateOf("" to "همه نوع‌ها") }
        var selOrder by remember { mutableStateOf("update" to "جدیدترین") }

        var loading by remember { mutableStateOf(false) }
        var searchEmptyMsg by remember { mutableStateOf<String?>(null) }
        var selectedDetail by remember { mutableStateOf<AnimeDetail?>(null) }

        BackHandler(enabled = showAuthScreen || selectedDetail != null || advancedSearchMode || activeTab != 2) {
            when {
                showAuthScreen -> { showAuthScreen = false; pendingAnime = null }
                selectedDetail != null -> selectedDetail = null
                advancedSearchMode -> advancedSearchMode = false
                activeTab != 2 -> activeTab = 2
            }
        }

        fun refreshCloudLibrary(tok: String) {
            if (tok.isBlank()) return
            scope.launch {
                try {
                    userProfile = AuthApi.me(tok)
                    val lib = AuthApi.fetchLibrary(tok)
                    favorites = lib.favorites
                    saveLocalFavorites(ctx, lib.favorites)
                    history = lib.history
                } catch (_: UnauthorizedException) {
                    prefs.edit().remove("auth_token").apply()
                    authToken = ""
                    userProfile = null
                } catch (_: Exception) {
                }
            }
        }

        fun loadHome() {
            scope.launch {
                homeLoading = true
                homeError = null
                try {
                    homeCatalog = AnimeScraper.fetchHomeCatalog()
                } catch (e: Exception) {
                    homeError = e.message ?: "خطا در بارگذاری انیمه‌ها"
                } finally {
                    homeLoading = false
                }
            }
        }

        fun openAnime(item: AnimeItem) {
            if (authToken.isBlank()) {
                pendingAnime = item
                authMsg = null
                val c = CredentialVault.load(ctx)
                rememberMe = c.first
                if (c.first) {
                    emailInput = c.second
                    passInput = c.third
                    isRegisterMode = false
                }
                showAuthScreen = true
                return
            }
            scope.launch {
                loading = true
                try {
                    selectedDetail = AnimeScraper.getAnimeDetailWithEpisodes(item)
                } catch (e: Exception) {
                    Toast.makeText(ctx, "خطا در باز کردن انیمه: ${e.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    loading = false
                }
            }
        }

        fun submitAuth() {
            val em = emailInput.trim()
            if (!em.contains("@") || !em.contains(".")) {
                authMsg = "لطفاً یک ایمیل معتبر وارد کنید"
                return
            }
            if (passInput.length < 6) {
                authMsg = "رمز عبور باید حداقل ۶ کاراکتر باشد"
                return
            }
            scope.launch {
                authLoading = true
                authMsg = null
                try {
                    val (tok, prof) = if (isRegisterMode) {
                        AuthApi.register(em, passInput)
                    } else {
                        AuthApi.login(em, passInput)
                    }
                    CredentialVault.save(ctx, rememberMe, em, passInput)
                    prefs.edit().putString("auth_token", tok).apply()
                    authToken = tok
                    userProfile = prof
                    showAuthScreen = false
                    refreshCloudLibrary(tok)
                    Toast.makeText(ctx, if (isRegisterMode) "ثبت‌نام با موفقیت انجام شد" else "خوش آمدید", Toast.LENGTH_SHORT).show()
                    val target = pendingAnime
                    pendingAnime = null
                    if (target != null) openAnime(target)
                } catch (e: Exception) {
                    authMsg = e.message
                } finally {
                    authLoading = false
                }
            }
        }

        fun executeSearch() {
            scope.launch {
                loading = true
                searchEmptyMsg = null
                advancedSearchMode = false
                try {
                    val res = AnimeScraper.searchAdvanced(
                        query = searchQuery,
                        genreName = selGenre.first,
                        status = selStatus.first,
                        type = selType.first,
                        orderBy = selOrder.first
                    )
                    searchResults = res
                    if (res.isEmpty()) searchEmptyMsg = "انیمه‌ای با این مشخصات پیدا نشد."
                } catch (e: Exception) {
                    searchEmptyMsg = "خطا در جستجو: ${e.message}"
                } finally {
                    loading = false
                }
            }
        }

        LaunchedEffect(Unit) {
            val cfg = RemoteConfig.fetchOrFallback()
            liveConfig = cfg
            if (cfg.noticeEnabled && cfg.noticeText.isNotBlank()) showNotice = true
            if (authToken.isNotBlank()) refreshCloudLibrary(authToken)
            loadHome()
        }

        Box(modifier = Modifier.fillMaxSize().background(bgColor)) {
            if (liveConfig.maintenanceMode) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(liveConfig.maintenanceMessage, color = textMain, textAlign = TextAlign.Center, fontSize = 16.sp)
                }
                return@Box
            }

            if (showNotice && liveConfig.noticeText.isNotBlank()) {
                AlertDialog(
                    onDismissRequest = { showNotice = false },
                    containerColor = cardBg,
                    title = { Text(liveConfig.noticeTitle, color = primary, fontWeight = FontWeight.Bold) },
                    text = { Text(liveConfig.noticeText, color = textMain) },
                    confirmButton = {
                        Button(onClick = { showNotice = false }, colors = ButtonDefaults.buttonColors(containerColor = primary)) {
                            Text("باشه", color = Color.White)
                        }
                    }
                )
            }

            val detail = selectedDetail
            if (detail != null) {
                val isFav = favorites.any { it.url == detail.url }
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(16.dp)).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selectedDetail = null }) { Icon(Icons.Default.ArrowForward, contentDescription = null, tint = textMain) }
                        Text(detail.title, color = textMain, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            val animeItem = AnimeItem(detail.url, detail.title, detail.poster, detail.score, "", detail.year)
                            val updated = favorites.toMutableList()
                            val added = if (updated.any { it.url == detail.url }) {
                                updated.removeAll { it.url == detail.url }; false
                            } else {
                                updated.add(0, animeItem); true
                            }
                            favorites = updated
                            saveLocalFavorites(ctx, updated)
                            Toast.makeText(ctx, if (added) "به لیست من اضافه شد" else "از لیست من حذف شد", Toast.LENGTH_SHORT).show()
                            if (authToken.isNotBlank()) {
                                scope.launch { try { AuthApi.toggleFavorite(authToken, animeItem) } catch (_: Exception) {} }
                            }
                        }) {
                            Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = null, tint = primary)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(16.dp)).padding(12.dp)) {
                        AsyncImage(
                            model = ImageRequest.Builder(ctx).data(detail.poster).addHeader("User-Agent", AnimeScraper.UA).build(),
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(110.dp).height(160.dp).clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(detail.description, color = textSub, fontSize = 12.5.sp, maxLines = 7, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("قسمت‌ها (${detail.episodes.size})", color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(8.dp))
                    detail.episodes.forEach { ep ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(cardBg)
                                .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                                .clickable {
                                    if (authToken.isBlank()) {
                                        showAuthScreen = true
                                        return@clickable
                                    }
                                    scope.launch {
                                        AuthApi.saveHistory(authToken, AnimeItem(detail.url, detail.title, detail.poster), ep.number)
                                        refreshCloudLibrary(authToken)
                                    }
                                    val intent = Intent(ctx, PlayerActivity::class.java).apply {
                                        putExtra("ep_url", ep.url)
                                        putExtra("title", "${detail.title} Ep ${ep.number}")
                                        putExtra("subtitles_enabled", liveConfig.subtitlesEnabled)
                                    }
                                    ctx.startActivity(intent)
                                }
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("قسمت ${ep.number}", color = textMain, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = primary)
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize().padding(bottom = 68.dp)) {
                    when (activeTab) {
                        2 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().background(cardBg).padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(onClick = { loadHome() }) { Icon(Icons.Default.Refresh, contentDescription = null, tint = textMain) }
                                Text("KuroStream", color = primary, fontWeight = FontWeight.Black, fontSize = 19.sp)
                                IconButton(onClick = { showNotice = true }) { Icon(Icons.Default.Notifications, contentDescription = null, tint = primary) }
                            }
                            when {
                                homeLoading -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = primary)
                                    }
                                }
                                homeError != null -> {
                                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(homeError!!, color = textMain, textAlign = TextAlign.Center)
                                            Spacer(Modifier.height(12.dp))
                                            Button(onClick = { loadHome() }, colors = ButtonDefaults.buttonColors(containerColor = primary)) {
                                                Text("تلاش مجدد", color = Color.White)
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
                                        AnimeCarouselSection("در حال پخش", homeCatalog.airing, cardBg, borderColor, textMain, textSub, primary) { openAnime(it) }
                                        Spacer(Modifier.height(18.dp))
                                        AnimeCarouselSection("جدیدترین‌ها", homeCatalog.seasonal, cardBg, borderColor, textMain, textSub, primary) { openAnime(it) }
                                        Spacer(Modifier.height(18.dp))
                                        AnimeCarouselSection("محبوب‌ترین انیمه‌ها", homeCatalog.popular, cardBg, borderColor, textMain, textSub, primary) { openAnime(it) }
                                    }
                                }
                            }
                        }

                        1 -> {
                            if (advancedSearchMode) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(cardBg).padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    IconButton(onClick = { advancedSearchMode = false }) { Icon(Icons.Default.ArrowForward, contentDescription = null, tint = textMain) }
                                    Text("جستجوی پیشرفته", color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Spacer(Modifier.width(40.dp))
                                }
                                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
                                    CompactSearchBox(searchQuery, { searchQuery = it }, "عنوان انیمه ...", cardBg, borderColor, textMain, textSub) { executeSearch() }
                                    Spacer(Modifier.height(14.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        FilterDropdownCard(
                                            "ژانرها", selGenre.second, Icons.Default.GridView,
                                            listOf(
                                                "" to "همه ژانرها",
                                                "action" to "اکشن",
                                                "fantasy" to "فانتزی",
                                                "adventure" to "ماجراجویی",
                                                "sci-fi" to "علمی‌تخیلی",
                                                "romance" to "عاشقانه",
                                                "comedy" to "کمدی",
                                                "drama" to "درام",
                                                "shounen" to "شونن",
                                                "mystery" to "معمایی"
                                            ),
                                            { selGenre = it }, cardBg, borderColor, textMain, textSub, Modifier.weight(1f)
                                        )
                                        FilterDropdownCard(
                                            "وضعیت", selStatus.second, Icons.Default.Visibility,
                                            listOf(
                                                "" to "همه وضعیت‌ها",
                                                "ongoing" to "در حال پخش",
                                                "completed" to "پایان‌یافته"
                                            ),
                                            { selStatus = it }, cardBg, borderColor, textMain, textSub, Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        FilterDropdownCard(
                                            "نوع", selType.second, Icons.Default.Tv,
                                            listOf(
                                                "" to "همه نوع‌ها",
                                                "tv" to "سریالی (TV)",
                                                "movie" to "سینمایی (Movie)",
                                                "ova" to "OVA",
                                                "ona" to "ONA"
                                            ),
                                            { selType = it }, cardBg, borderColor, textMain, textSub, Modifier.weight(1f)
                                        )
                                        FilterDropdownCard(
                                            "مرتب‌سازی", selOrder.second, Icons.Default.SwapVert,
                                            listOf(
                                                "update" to "جدیدترین",
                                                "latest" to "تازه‌اضافه‌شده",
                                                "popular" to "محبوب‌ترین",
                                                "oldest" to "قدیمی‌ترین",
                                                "title" to "حروف الفبا (A-Z)"
                                            ),
                                            { selOrder = it }, cardBg, borderColor, textMain, textSub, Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.height(18.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = { executeSearch() },
                                            colors = ButtonDefaults.buttonColors(containerColor = primary),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1.6f).height(48.dp)
                                        ) { Text("اعمال فیلتر", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                                        OutlinedButton(
                                            onClick = {
                                                searchQuery = ""
                                                selGenre = "" to "همه ژانرها"
                                                selStatus = "" to "همه وضعیت‌ها"
                                                selType = "" to "همه نوع‌ها"
                                                selOrder = "update" to "جدیدترین"
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        ) { Text("پاکسازی", color = textMain, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp) }
                                    }
                                }
                            } else {
                                Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                                    CompactSearchBox(searchQuery, { searchQuery = it }, "جستجو سریع (انیمه خود را بنویسید) ...", inputBg, borderColor, textMain, textSub) { executeSearch() }
                                    Spacer(Modifier.height(14.dp))
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Button(
                                            onClick = { advancedSearchMode = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = primary),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Default.FilterList, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("رفتن به جستجوی پیشرفته", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                        }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    if (loading) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = primary) }
                                    } else if (searchEmptyMsg != null) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(searchEmptyMsg!!, color = textSub) }
                                    } else if (searchResults.isNotEmpty()) {
                                        LazyVerticalGrid(
                                            columns = GridCells.Fixed(2),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            items(searchResults) { anime ->
                                                AnimeGridCard(anime, cardBg, borderColor, textMain, textSub) { openAnime(anime) }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        3 -> {
                            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                                Text("لیست من", color = textMain, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                                Spacer(Modifier.height(12.dp))
                                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0 to "انیمه", 1 to "تاریخچه انیمه").forEach { (idx, label) ->
                                        val on = myListTab == idx
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (on) primary else cardBg)
                                                .border(1.dp, if (on) primary else borderColor, RoundedCornerShape(10.dp))
                                                .clickable { myListTab = idx }
                                                .padding(horizontal = 18.dp, vertical = 9.dp)
                                        ) { Text(label, color = if (on) Color.White else textMain, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                CompactSearchBox(myListFilterText, { myListFilterText = it }, "جستجو در لیست من ...", cardBg, borderColor, textMain, textSub) {}
                                Spacer(Modifier.height(12.dp))
                                if (myListTab == 0) {
                                    val filtered = favorites.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
                                    if (filtered.isEmpty()) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("لیست علاقه‌مندی‌ها خالی است.", color = textSub) }
                                    } else {
                                        LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(filtered) { anime -> AnimeGridCard(anime, cardBg, borderColor, textMain, textSub) { openAnime(anime) } }
                                        }
                                    }
                                } else {
                                    val filteredH = history.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
                                    if (filteredH.isEmpty()) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("تاریخچه تماشایی ثبت نشده است.", color = textSub) }
                                    } else {
                                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                            filteredH.forEach { h ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(14.dp)).clickable { openAnime(AnimeItem(h.url, h.title, h.poster)) }.padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    AsyncImage(model = ImageRequest.Builder(ctx).data(h.poster).addHeader("User-Agent", AnimeScraper.UA).build(), contentDescription = h.title, contentScale = ContentScale.Crop, modifier = Modifier.width(54.dp).height(72.dp).clip(RoundedCornerShape(10.dp)))
                                                    Spacer(Modifier.width(12.dp))
                                                    Column {
                                                        Text(h.title, color = textMain, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text("قسمت ${h.episodeNum}", color = primary, fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        0 -> {
                            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(primary).padding(top = 28.dp, bottom = 22.dp, start = 20.dp, end = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(modifier = Modifier.size(78.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Text(userProfile?.email?.substringBefore("@") ?: "کاربر مهمان", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                                    Text(userProfile?.email ?: "برای تماشا وارد حساب شوید", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                                    Spacer(Modifier.height(16.dp))
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                        if (liveConfig.vipEnabled) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Column {
                                                    Text("نوع اشتراک", color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                                                    Text(if (userProfile?.isVip == true) "ویژه (VIP)" else "رایگان", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                                }
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("وضعیت حساب", color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                                            Text(if (userProfile != null) "فعال ✓" else "وارد نشده", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                }

                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (userProfile == null) {
                                        ProfileMenuRow(Icons.Default.Person, "ورود یا ثبت‌نام", cardBg, borderColor, textMain, textSub) {
                                            authMsg = null
                                            val c = CredentialVault.load(ctx)
                                            rememberMe = c.first
                                            if (c.first) {
                                                emailInput = c.second
                                                passInput = c.third
                                                isRegisterMode = false
                                            }
                                            showAuthScreen = true
                                        }
                                    } else {
                                        if (liveConfig.vipEnabled) {
                                            ProfileMenuRow(Icons.Default.ShoppingCart, "خرید یا تمدید اشتراک VIP", cardBg, borderColor, textMain, textSub) {
                                                Toast.makeText(ctx, "بخش اشتراک به‌زودی فعال می‌شود", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        ProfileMenuRow(Icons.Default.Favorite, "لیست‌های من (${favorites.size})", cardBg, borderColor, textMain, textSub) { activeTab = 3 }
                                        ProfileMenuRow(Icons.Default.ExitToApp, "خروج از حساب کاربری", cardBg, borderColor, primary, primary) {
                                            prefs.edit().remove("auth_token").apply()
                                            authToken = ""
                                            userProfile = null
                                            history = emptyList()
                                            val c = CredentialVault.load(ctx)
                                            rememberMe = c.first
                                            emailInput = if (c.first) c.second else ""
                                            passInput = if (c.first) c.third else ""
                                            Toast.makeText(ctx, "از حساب خارج شدید", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        }

                        4 -> {
                            Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("تنظیمات", color = textMain, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(16.dp)).padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("حالت شب (Dark Mode)", color = textMain, fontWeight = FontWeight.Bold)
                                        Text("تغییر رنگ پس‌زمینه اپلیکیشن", color = textSub, fontSize = 12.sp)
                                    }
                                    Switch(checked = darkMode, onCheckedChange = { darkMode = it; prefs.edit().putBoolean("dark_mode", it).apply() })
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(cardBg).border(1.dp, borderColor).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        Triple(0, "پروفایل", Icons.Default.Person),
                        Triple(1, "جستجو", Icons.Default.Search),
                        Triple(2, "خانه", Icons.Default.Home),
                        Triple(3, "لیست من", Icons.Default.FavoriteBorder),
                        Triple(4, "تنظیمات", Icons.Default.Settings)
                    ).forEach { (idx, label, icon) ->
                        val on = activeTab == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { activeTab = idx; if (idx != 1) advancedSearchMode = false }.padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(icon, contentDescription = label, tint = if (on) primary else textSub, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(label, color = if (on) primary else textSub, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }

            if (loading && activeTab != 1 && !showAuthScreen) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = primary)
                }
            }

            if (showAuthScreen) {
                GlassAuthScreen(
                    emailInput = emailInput,
                    onEmailChange = { emailInput = it },
                    passInput = passInput,
                    onPassChange = { passInput = it },
                    rememberMe = rememberMe,
                    onRememberChange = { rememberMe = it },
                    isRegisterMode = isRegisterMode,
                    onToggleMode = { isRegisterMode = !isRegisterMode; authMsg = null },
                    authMsg = authMsg,
                    authLoading = authLoading,
                    onSubmit = { submitAuth() },
                    onForgotClick = {
                        Toast.makeText(ctx, "برای بازیابی رمز عبور با پشتیبانی تماس بگیرید", Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = {
                        if (!authLoading) {
                            showAuthScreen = false
                            pendingAnime = null
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun CompactSearchBox(value: String, onValueChange: (String) -> Unit, placeholder: String, inputBg: Color, borderColor: Color, textMain: Color, textSub: Color, onSearch: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(inputBg).border(1.dp, borderColor, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = textSub, modifier = Modifier.size(20.dp).clickable { onSearch() })
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = textSub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                textStyle = TextStyle(color = textMain, fontSize = 13.5.sp),
                cursorBrush = SolidColor(Color(0xFFC81047)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) Icon(Icons.Default.Close, contentDescription = null, tint = textSub, modifier = Modifier.size(18.dp).clickable { onValueChange("") })
    }
}

@Composable
private fun FilterDropdownCard(label: String, selectedText: String, icon: ImageVector, options: List<Pair<String, String>>, onSelect: (Pair<String, String>) -> Unit, cardBg: Color, borderColor: Color, textMain: Color, textSub: Color, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(12.dp)).clickable { expanded = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(icon, contentDescription = null, tint = textSub, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (selectedText.startsWith("همه")) label else selectedText, color = textMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = textSub, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt -> DropdownMenuItem(text = { Text(opt.second) }, onClick = { onSelect(opt); expanded = false }) }
        }
    }
}

@Composable
private fun AnimeCarouselSection(title: String, list: List<AnimeItem>, cardBg: Color, borderColor: Color, textMain: Color, textSub: Color, primary: Color, onClick: (AnimeItem) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = textMain, fontWeight = FontWeight.Black, fontSize = 16.sp)
        Icon(Icons.Default.ArrowBack, contentDescription = null, tint = primary, modifier = Modifier.size(20.dp))
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list) { anime -> AnimePosterCard(anime, cardBg, borderColor, textMain, textSub, Modifier.width(142.dp)) { onClick(anime) } }
    }
}

@Composable
private fun AnimeGridCard(anime: AnimeItem, cardBg: Color, borderColor: Color, textMain: Color, textSub: Color, onClick: () -> Unit) {
    AnimePosterCard(anime, cardBg, borderColor, textMain, textSub, Modifier.fillMaxWidth(), onClick)
}

@Composable
private fun AnimePosterCard(anime: AnimeItem, cardBg: Color, borderColor: Color, textMain: Color, textSub: Color, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    Column(modifier = modifier.clip(RoundedCornerShape(14.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(14.dp)).clickable { onClick() }) {
        Box(modifier = Modifier.fillMaxWidth().height(195.dp)) {
            AsyncImage(model = ImageRequest.Builder(ctx).data(anime.poster).addHeader("User-Agent", AnimeScraper.UA).crossfade(true).build(), contentDescription = anime.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(modifier = Modifier.padding(8.dp)) {
            Text(anime.title, color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (anime.episodesCount.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(anime.episodesCount, color = textSub, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ProfileMenuRow(icon: ImageVector, title: String, cardBg: Color, borderColor: Color, textColor: Color, iconTint: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cardBg).border(1.dp, borderColor, RoundedCornerShape(14.dp)).clickable { onClick() }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, color = textColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = iconTint)
    }
}
