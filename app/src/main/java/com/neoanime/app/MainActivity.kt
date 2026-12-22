package com.neoanime.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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

    var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
    var accentHex by remember { mutableStateOf(prefs.getString("accent_hex", "#FF6B1A") ?: "#FF6B1A") }
    var densityMode by remember { mutableStateOf(prefs.getString("density_mode", "cozy") ?: "cozy") }
    var autoFaSub by remember { mutableStateOf(prefs.getBoolean("auto_fa_sub", true)) }
    var subEngine by remember { mutableStateOf(prefs.getString("sub_engine", "auto") ?: "auto") }

    val palette = buildNeoPalette(darkMode, accentHex, densityMode)

    val colorScheme = if (darkMode) {
        darkColorScheme(primary = palette.accent, background = palette.bg, surface = palette.paper, onSurface = palette.ink, onBackground = palette.ink)
    } else {
        lightColorScheme(primary = palette.accent, background = palette.bg, surface = palette.paper, onSurface = palette.ink, onBackground = palette.ink)
    }

    MaterialTheme(colorScheme = colorScheme) {
        // 0: Profile, 1: Search, 2: Home, 3: MyList, 4: Settings
        var activeTab by remember { mutableIntStateOf(2) }
        var advancedSearchMode by remember { mutableStateOf(false) }
        var myListTab by remember { mutableIntStateOf(0) }
        var showMoreSheet by remember { mutableStateOf(false) }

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

        var homeCatalog by remember { mutableStateOf(HomeCatalog(emptyList(), emptyList(), emptyList(), emptyList())) }
        var homeLoading by remember { mutableStateOf(true) }
        var homeError by remember { mutableStateOf<String?>(null) }

        var searchResults by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
        var currentPage by remember { mutableIntStateOf(1) }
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

        BackHandler(enabled = showAuthScreen || showMoreSheet || selectedDetail != null || advancedSearchMode || activeTab != 2) {
            when {
                showAuthScreen -> { showAuthScreen = false; pendingAnime = null }
                showMoreSheet -> showMoreSheet = false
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

        fun openAuth(forceLogin: Boolean = false) {
            authMsg = null
            val c = CredentialVault.load(ctx)
            rememberMe = c.first
            if (c.first) {
                emailInput = c.second
                passInput = c.third
                isRegisterMode = false
            } else if (forceLogin) {
                isRegisterMode = false
            }
            showAuthScreen = true
        }

        fun openAnime(item: AnimeItem) {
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

        fun quickResumeOrPlay() {
            val last = history.firstOrNull()
            if (last != null) {
                openAnime(AnimeItem(last.url, last.title, last.poster))
                return
            }
            val firstAiring = homeCatalog.airing.firstOrNull()
            if (firstAiring != null) {
                openAnime(firstAiring)
            } else {
                Toast.makeText(ctx, "ابتدا لیست انیمه‌ها بارگذاری شود", Toast.LENGTH_SHORT).show()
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
                    if (!isRegisterMode) {
                        CredentialVault.save(ctx, rememberMe, em, passInput)
                    }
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

        fun executeSearch(page: Int = 1, append: Boolean = false) {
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
                        orderBy = selOrder.first,
                        page = page
                    )
                    currentPage = page
                    searchResults = if (append) (searchResults + res).distinctBy { it.url } else res
                    if (searchResults.isEmpty()) searchEmptyMsg = "انیمه‌ای با این مشخصات پیدا نشد."
                } catch (e: Exception) {
                    if (!append) searchEmptyMsg = "خطا در جستجو: ${e.message}"
                } finally {
                    loading = false
                }
            }
        }

        LaunchedEffect(Unit) {
            val cfg = RemoteConfig.fetchOrFallback()
            liveConfig = cfg
            if (cfg.noticeEnabled && cfg.noticeText.isNotBlank()) showNotice = true
            if (!prefs.contains("sub_engine")) subEngine = cfg.defaultTranslator
            if (authToken.isNotBlank()) refreshCloudLibrary(authToken)
            loadHome()
        }

        Box(modifier = Modifier.fillMaxSize()) {
            NeoDotBackground(palette = palette)

            if (liveConfig.maintenanceMode) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Box(modifier = Modifier.neoSurface(palette.paper, palette.line, palette.shadow).padding(20.dp)) {
                        Text(liveConfig.maintenanceMessage, color = palette.ink, textAlign = TextAlign.Center, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
                return@Box
            }

            if (liveConfig.forceUpdate && liveConfig.latestVersion > RemoteConfig.CURRENT_VERSION_CODE && liveConfig.updateUrl.startsWith("http")) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.neoSurface(palette.paper, palette.line, palette.shadow).padding(20.dp)) {
                        Text("نسخه جدید منتشر شده است!", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 16.sp)
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                                .clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(liveConfig.updateUrl))) }
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        ) { Text("دانلود نسخه جدید", color = Color(0xFF111111), fontWeight = FontWeight.Black) }
                    }
                }
                return@Box
            }

            if (showNotice && liveConfig.noticeText.isNotBlank()) {
                AlertDialog(
                    onDismissRequest = { showNotice = false },
                    containerColor = palette.paper,
                    title = { Text(liveConfig.noticeTitle, color = palette.ink, fontWeight = FontWeight.Black) },
                    text = { Text(liveConfig.noticeText, color = palette.ink) },
                    confirmButton = {
                        Box(
                            modifier = Modifier
                                .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                                .clickable { showNotice = false }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) { Text("باشه", color = Color(0xFF111111), fontWeight = FontWeight.Black) }
                    }
                )
            }

            val detail = selectedDetail
            if (detail != null) {
                val isFav = favorites.any { it.url == detail.url }
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.paper)
                            .border(2.5.dp, palette.line)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .neoSurface(palette.yellow, palette.line, palette.shadow, 3.dp, 2.dp)
                                .clickable { selectedDetail = null }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.ArrowForward, contentDescription = null, tint = Color(0xFF111111), modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            detail.title,
                            color = palette.ink,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .neoSurface(if (isFav) palette.pink else palette.paper, palette.line, palette.shadow, 3.dp, 2.dp)
                                .clickable {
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
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = null,
                                tint = if (isFav) Color(0xFF111111) else palette.ink,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(palette.pad)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neoSurface(palette.paper, palette.line, palette.shadow, 5.dp, 2.5.dp)
                                .padding(12.dp)
                        ) {
                            Box(modifier = Modifier.border(2.5.dp, palette.line)) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(detail.poster).addHeader("User-Agent", AnimeScraper.UA).build(),
                                    contentDescription = detail.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(105.dp).height(150.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .background(palette.yellow)
                                        .border(2.dp, palette.line)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("${detail.episodes.size} قسمت", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 11.sp)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(detail.description, color = palette.muted, fontSize = 12.5.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        NeoSectionHeader("قسمت‌ها (${detail.episodes.size})", palette.accent, Color(0xFF111111), palette)
                        Spacer(Modifier.height(12.dp))

                        detail.episodes.forEach { ep ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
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
                                            putExtra("anime_title", detail.title)
                                            putExtra("episode_num", ep.number)
                                            putExtra("subtitles_enabled", liveConfig.subtitlesEnabled)
                                            putExtra("default_engine", liveConfig.defaultTranslator)
                                        }
                                        ctx.startActivity(intent)
                                    }
                                    .heightIn(min = palette.rowHeight)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .background(palette.yellow)
                                            .border(2.dp, palette.line)
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text("EP ${ep.number}", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text("قسمت ${ep.number}", color = palette.ink, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                }
                                Box(
                                    modifier = Modifier
                                        .background(palette.cobalt)
                                        .border(2.dp, palette.line)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("▶ پخش", color = Color.White, fontWeight = FontWeight.Black, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .background(palette.paper)
                            .border(2.5.dp, palette.line),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .background(palette.yellow)
                                .clickable { activeTab = 2; advancedSearchMode = false }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("KURO", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 16.sp)
                            Spacer(Modifier.width(3.dp))
                            Box(modifier = Modifier.background(Color(0xFF111111)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                                Text("▶", color = palette.yellow, fontWeight = FontWeight.Black, fontSize = 10.sp)
                            }
                        }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))

                        Column(
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("KuroStream", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                userProfile?.email?.substringBefore("@") ?: "پخش آنلاین انیمه",
                                color = palette.muted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(
                            modifier = Modifier
                                .neoSurface(palette.pink, palette.line, palette.shadow, 2.dp, 2.dp)
                                .clickable { activeTab = 0 }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                if (userProfile == null) "مهمان" else if (userProfile?.isVip == true) "VIP" else "عضو",
                                color = Color(0xFF111111),
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(Modifier.width(6.dp))

                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .neoSurface(palette.cobalt, palette.line, palette.shadow, 2.dp, 2.dp)
                                .clickable { loadHome() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("↻", color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp)
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (activeTab) {
                            2 -> {
                                when {
                                    homeLoading -> {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = palette.accent)
                                        }
                                    }
                                    homeError != null -> {
                                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.neoSurface(palette.paper, palette.line, palette.shadow).padding(18.dp)
                                            ) {
                                                Text(homeError!!, color = palette.ink, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                                                Spacer(Modifier.height(12.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                                                        .clickable { loadHome() }
                                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                                ) { Text("تلاش مجدد", color = Color(0xFF111111), fontWeight = FontWeight.Black) }
                                            }
                                        }
                                    }
                                    else -> {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(rememberScrollState())
                                                .padding(palette.pad)
                                        ) {
                                            NeoSectionHeader("خانه", palette.accent, Color(0xFF111111), palette)
                                            Spacer(Modifier.height(14.dp))

                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                                NeoQuickTile(
                                                    icon = "▶_",
                                                    title = "ادامه تماشا",
                                                    sub = history.firstOrNull()?.title?.take(16) ?: "شروع پخش سریع",
                                                    bg = palette.cobalt,
                                                    fg = Color.White,
                                                    palette = palette,
                                                    modifier = Modifier.weight(1f)
                                                ) { quickResumeOrPlay() }
                                                NeoQuickTile(
                                                    icon = "⌕",
                                                    title = "جستجو و فیلتر",
                                                    sub = "ژانر · قدیمی‌ها · وضعیت",
                                                    bg = palette.accent,
                                                    fg = Color(0xFF111111),
                                                    palette = palette,
                                                    modifier = Modifier.weight(1f)
                                                ) { activeTab = 1; advancedSearchMode = true }
                                            }
                                            Spacer(Modifier.height(10.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                                NeoQuickTile(
                                                    icon = "♥",
                                                    title = "لیست من",
                                                    sub = "${favorites.size} انیمه ذخیره",
                                                    bg = palette.yellow,
                                                    fg = Color(0xFF111111),
                                                    palette = palette,
                                                    modifier = Modifier.weight(1f)
                                                ) { activeTab = 3 }
                                                NeoQuickTile(
                                                    icon = "⚙",
                                                    title = "شخصی‌سازی",
                                                    sub = "رنگ · حالت شب · مترجم",
                                                    bg = palette.pink,
                                                    fg = Color(0xFF111111),
                                                    palette = palette,
                                                    modifier = Modifier.weight(1f)
                                                ) { activeTab = 4 }
                                            }

                                            Spacer(Modifier.height(16.dp))

                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .neoSurface(palette.paper, palette.line, palette.shadow, 5.dp, 2.5.dp)
                                                    .padding(palette.pad)
                                            ) {
                                                Text("وضعیت کتابخانه", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.sp)
                                                Spacer(Modifier.height(10.dp))
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    NeoStatItem("${homeCatalog.airing.size}", "در حال پخش", palette)
                                                    NeoStatItem("${favorites.size}", "علاقه‌مندی", palette)
                                                    NeoStatItem("${history.size}", "تماشاشده", palette)
                                                    NeoStatItem(if (autoFaSub) "ON" else "OFF", "زیرنویس FA", palette)
                                                }
                                                Spacer(Modifier.height(10.dp))
                                                val goalProgress = ((history.size.coerceAtMost(10) + 2) / 12f)
                                                NeoStripedBar(goalProgress, palette)
                                            }

                                            Spacer(Modifier.height(18.dp))
                                            NeoCarouselSection("در حال پخش", palette.accent, Color(0xFF111111), homeCatalog.airing, palette) { openAnime(it) }
                                            Spacer(Modifier.height(18.dp))
                                            NeoCarouselSection("جدیدترین‌ها", palette.yellow, Color(0xFF111111), homeCatalog.seasonal, palette) { openAnime(it) }
                                            Spacer(Modifier.height(18.dp))
                                            NeoCarouselSection("محبوب‌ترین‌ها", palette.pink, Color(0xFF111111), homeCatalog.popular, palette) { openAnime(it) }
                                            Spacer(Modifier.height(18.dp))
                                            NeoCarouselSection("آرشیو کلاسیک و قدیمی‌ها", palette.green, Color(0xFF111111), homeCatalog.classics, palette) { openAnime(it) }
                                            Spacer(Modifier.height(10.dp))
                                        }
                                    }
                                }
                            }

                            1 -> {
                                if (advancedSearchMode) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(palette.pad)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            NeoSectionHeader("فیلتر پیشرفته", palette.pink, Color(0xFF111111), palette)
                                            Box(
                                                modifier = Modifier
                                                    .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.dp)
                                                    .clickable { advancedSearchMode = false }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) { Text("بازگشت", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 12.sp) }
                                        }
                                        Spacer(Modifier.height(14.dp))
                                        NeoSearchBox(searchQuery, { searchQuery = it }, "عنوان انیمه ...", palette) { executeSearch(1, false) }
                                        Spacer(Modifier.height(12.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            NeoDropdownCard(
                                                "ژانرها", selGenre.second,
                                                listOf(
                                                    "" to "همه ژانرها", "action" to "اکشن", "fantasy" to "فانتزی",
                                                    "adventure" to "ماجراجویی", "sci-fi" to "علمی‌تخیلی",
                                                    "romance" to "عاشقانه", "comedy" to "کمدی", "drama" to "درام",
                                                    "shounen" to "شونن", "mystery" to "معمایی"
                                                ),
                                                { selGenre = it }, palette, Modifier.weight(1f)
                                            )
                                            NeoDropdownCard(
                                                "وضعیت", selStatus.second,
                                                listOf("" to "همه وضعیت‌ها", "ongoing" to "در حال پخش", "completed" to "پایان‌یافته"),
                                                { selStatus = it }, palette, Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            NeoDropdownCard(
                                                "نوع", selType.second,
                                                listOf("" to "همه نوع‌ها", "tv" to "سریالی (TV)", "movie" to "سینمایی", "ova" to "OVA", "ona" to "ONA"),
                                                { selType = it }, palette, Modifier.weight(1f)
                                            )
                                            NeoDropdownCard(
                                                "مرتب‌سازی", selOrder.second,
                                                listOf(
                                                    "update" to "جدیدترین", "latest" to "تازه‌اضافه‌شده",
                                                    "popular" to "محبوب‌ترین", "oldest" to "قدیمی‌ترین", "title" to "حروف الفبا"
                                                ),
                                                { selOrder = it }, palette, Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(Modifier.height(16.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1.5f)
                                                    .neoSurface(palette.accent, palette.line, palette.shadow, 4.dp, 2.5.dp)
                                                    .clickable { executeSearch(1, false) }
                                                    .padding(vertical = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) { Text("اعمال فیلتر", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 14.sp) }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .neoSurface(palette.paper, palette.line, palette.shadow, 4.dp, 2.5.dp)
                                                    .clickable {
                                                        searchQuery = ""
                                                        selGenre = "" to "همه ژانرها"
                                                        selStatus = "" to "همه وضعیت‌ها"
                                                        selType = "" to "همه نوع‌ها"
                                                        selOrder = "update" to "جدیدترین"
                                                    }
                                                    .padding(vertical = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) { Text("پاکسازی", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.sp) }
                                        }
                                    }
                                } else {
                                    Column(modifier = Modifier.fillMaxSize().padding(palette.pad)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            NeoSectionHeader("جستجو و آرشیو", palette.pink, Color(0xFF111111), palette)
                                            Box(
                                                modifier = Modifier
                                                    .neoSurface(palette.yellow, palette.line, palette.shadow, 3.dp, 2.dp)
                                                    .clickable { advancedSearchMode = true }
                                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                            ) { Text("فیلتر پیشرفته ⚙", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 12.sp) }
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        NeoSearchBox(searchQuery, { searchQuery = it }, "نام انیمه را بنویسید...", palette) { executeSearch(1, false) }
                                        Spacer(Modifier.height(14.dp))
                                        if (loading && searchResults.isEmpty()) {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) }
                                        } else if (searchEmptyMsg != null) {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Box(modifier = Modifier.neoSurface(palette.paper, palette.line, palette.shadow).padding(16.dp)) {
                                                    Text(searchEmptyMsg!!, color = palette.ink, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        } else if (searchResults.isNotEmpty()) {
                                            LazyVerticalGrid(
                                                columns = GridCells.Fixed(2),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                items(searchResults) { anime ->
                                                    NeoAnimeCard(anime, palette, Modifier.fillMaxWidth()) { openAnime(anime) }
                                                }
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                                                    .clickable(enabled = !loading) { executeSearch(currentPage + 1, true) }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    if (loading) "در حال بارگذاری..." else "بارگذاری بیشتر (صفحه ${currentPage + 1})",
                                                    color = Color(0xFF111111),
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            3 -> {
                                Column(modifier = Modifier.fillMaxSize().padding(palette.pad)) {
                                    NeoSectionHeader("لیست من", palette.green, Color(0xFF111111), palette)
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
                                    ) {
                                        listOf(0 to "علاقه‌مندی‌ها (${favorites.size})", 1 to "تاریخچه (${history.size})").forEachIndexed { i, (idx, label) ->
                                            val on = myListTab == idx
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (on) palette.accent else palette.paper)
                                                    .clickable { myListTab = idx }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(label, color = if (on) Color(0xFF111111) else palette.ink, fontWeight = FontWeight.Black, fontSize = 12.5.sp)
                                            }
                                            if (i == 0) Box(modifier = Modifier.width(2.5.dp).height(40.dp).background(palette.line))
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    NeoSearchBox(myListFilterText, { myListFilterText = it }, "جستجو در لیست من...", palette) {}
                                    Spacer(Modifier.height(12.dp))
                                    if (myListTab == 0) {
                                        val filtered = favorites.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
                                        if (filtered.isEmpty()) {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Text("لیست علاقه‌مندی‌ها خالی است.", color = palette.muted, fontWeight = FontWeight.Bold)
                                            }
                                        } else {
                                            LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                items(filtered) { anime -> NeoAnimeCard(anime, palette, Modifier.fillMaxWidth()) { openAnime(anime) } }
                                            }
                                        }
                                    } else {
                                        val filteredH = history.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
                                        if (filteredH.isEmpty()) {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Text("تاریخچه تماشایی ثبت نشده است.", color = palette.muted, fontWeight = FontWeight.Bold)
                                            }
                                        } else {
                                            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                                filteredH.forEach { h ->
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(bottom = 10.dp)
                                                            .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
                                                            .clickable { openAnime(AnimeItem(h.url, h.title, h.poster)) }
                                                            .padding(8.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Box(modifier = Modifier.border(2.dp, palette.line)) {
                                                            AsyncImage(model = ImageRequest.Builder(ctx).data(h.poster).addHeader("User-Agent", AnimeScraper.UA).build(), contentDescription = h.title, contentScale = ContentScale.Crop, modifier = Modifier.width(50.dp).height(66.dp))
                                                        }
                                                        Spacer(Modifier.width(12.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(h.title, color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                            Spacer(Modifier.height(4.dp))
                                                            Box(modifier = Modifier.background(palette.yellow).border(1.5.dp, palette.line).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                                                Text("قسمت ${h.episodeNum}", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 11.sp)
                                                            }
                                                        }
                                                        Text("›", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 20.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            0 -> {
                                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(palette.pad)) {
                                    NeoSectionHeader("حساب کاربری", palette.cobalt, Color.White, palette)
                                    Spacer(Modifier.height(14.dp))

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .neoSurface(palette.paper, palette.line, palette.shadow, 5.dp, 2.5.dp)
                                            .padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(68.dp)
                                                .neoSurface(palette.yellow, palette.line, palette.shadow, 3.dp, 2.5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Default.Person, contentDescription = null, tint = Color(0xFF111111), modifier = Modifier.size(38.dp))
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Text(userProfile?.email?.substringBefore("@") ?: "کاربر مهمان", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 18.sp)
                                        Text(userProfile?.email ?: "برای ذخیره ابری لیست و تاریخچه وارد شوید", color = palette.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.height(12.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(modifier = Modifier.background(if (userProfile != null) palette.green else palette.pink).border(2.dp, palette.line).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                                Text(if (userProfile != null) "حساب فعال ✓" else "وارد نشده", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 11.5.sp)
                                            }
                                            if (liveConfig.vipEnabled) {
                                                Box(modifier = Modifier.background(palette.yellow).border(2.dp, palette.line).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                                    Text(if (userProfile?.isVip == true) "اشتراک VIP" else "کاربر عادی", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 11.5.sp)
                                                }
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(14.dp))
                                    if (userProfile == null) {
                                        NeoActionRow("ورود یا ثبت‌نام", "AUTH", palette.accent, Color(0xFF111111), palette) { openAuth() }
                                    } else {
                                        NeoActionRow("لیست علاقه‌مندی‌ها (${favorites.size})", "FAV", palette.yellow, Color(0xFF111111), palette) { activeTab = 3; myListTab = 0 }
                                        NeoActionRow("تاریخچه تماشا (${history.size})", "HIST", palette.pink, Color(0xFF111111), palette) { activeTab = 3; myListTab = 1 }
                                        NeoActionRow("تنظیمات ظاهر و زیرنویس", "SET", palette.green, Color(0xFF111111), palette) { activeTab = 4 }
                                        NeoActionRow("خروج از حساب کاربری", "OUT", palette.red, Color.White, palette) {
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

                            4 -> {
                                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(palette.pad)) {
                                    NeoSectionHeader("تنظیمات", palette.yellow, Color(0xFF111111), palette)
                                    Spacer(Modifier.height(14.dp))

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .neoSurface(palette.paper, palette.line, palette.shadow, 5.dp, 2.5.dp)
                                            .padding(palette.pad)
                                    ) {
                                        Text("ظاهر اپلیکیشن", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.5.sp)
                                        Spacer(Modifier.height(12.dp))

                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("حالت شب (Dark Mode)", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 14.sp)
                                                Text("پس‌زمینه تیره با همان کادرهای شارپ", color = palette.muted, fontSize = 11.5.sp)
                                            }
                                            NeoSwitch(checked = darkMode, onCheckedChange = {
                                                darkMode = it
                                                prefs.edit().putBoolean("dark_mode", it).apply()
                                            }, palette = palette)
                                        }

                                        Box(modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth().height(2.5.dp).background(palette.line))

                                        Text("رنگ اصلی (Accent)", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 14.sp)
                                        Text("تیترها، دکمه‌ها و تب فعال", color = palette.muted, fontSize = 11.5.sp)
                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            listOf("#FF6B1A", "#FFD02E", "#FF8FBE", "#35C759", "#4DC9FF").forEach { hex ->
                                                val swCol = Color(android.graphics.Color.parseColor(hex))
                                                val selected = accentHex.equals(hex, ignoreCase = true)
                                                Box(
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .neoSurface(swCol, palette.line, palette.shadow, 3.dp, if (selected) 3.5.dp else 2.5.dp)
                                                        .clickable {
                                                            accentHex = hex
                                                            prefs.edit().putString("accent_hex", hex).apply()
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (selected) {
                                                        Text("✓", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 16.sp)
                                                    }
                                                }
                                            }
                                        }

                                        Box(modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth().height(2.5.dp).background(palette.line))

                                        Text("تراکم چیدمان (Density)", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 14.sp)
                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
                                        ) {
                                            listOf("compact" to "فشرده", "cozy" to "متعادل", "roomy" to "باز").forEachIndexed { idx, (key, label) ->
                                                val on = densityMode == key
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .background(if (on) palette.accent else palette.paper)
                                                        .clickable {
                                                            densityMode = key
                                                            prefs.edit().putString("density_mode", key).apply()
                                                        }
                                                        .padding(vertical = 10.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(label, color = if (on) Color(0xFF111111) else palette.ink, fontWeight = FontWeight.Black, fontSize = 12.5.sp)
                                                }
                                                if (idx < 2) Box(modifier = Modifier.width(2.5.dp).height(40.dp).background(palette.line))
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(14.dp))

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .neoSurface(palette.paper, palette.line, palette.shadow, 5.dp, 2.5.dp)
                                            .padding(palette.pad)
                                    ) {
                                        Text("زیرنویس فارسی سینک‌شده و موتور ترجمه", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.5.sp)
                                        Spacer(Modifier.height(12.dp))
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("دریافت خودکار زیرنویس فارسی", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 14.sp)
                                                Text("سینک ۱۰۰٪ بدون تاخیر OCR", color = palette.muted, fontSize = 11.5.sp)
                                            }
                                            NeoSwitch(checked = autoFaSub, onCheckedChange = {
                                                autoFaSub = it
                                                prefs.edit().putBoolean("auto_fa_sub", it).apply()
                                            }, palette = palette)
                                        }
                                        Box(modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth().height(2.5.dp).background(palette.line))
                                        Text("انتخاب موتور مترجم پیش‌فرض:", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.5.sp)
                                        Spacer(Modifier.height(8.dp))
                                        SubtitleTranslator.ENGINES.forEach { (key, label) ->
                                            val on = subEngine == key
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(bottom = 6.dp)
                                                    .neoSurface(if (on) palette.accent else palette.paper, palette.line, palette.shadow, 2.dp, 2.dp)
                                                    .clickable {
                                                        subEngine = key
                                                        prefs.edit().putString("sub_engine", key).apply()
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                                            ) {
                                                Text(
                                                    if (on) "✓  $label" else label,
                                                    color = if (on) Color(0xFF111111) else palette.ink,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.5.sp
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(palette.paper)
                            .border(2.5.dp, palette.line),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NeoNavButton("خانه", "⌂", activeTab == 2, false, palette, Modifier.weight(1f)) { activeTab = 2; advancedSearchMode = false }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))
                        NeoNavButton("جستجو", "⌕", activeTab == 1, false, palette, Modifier.weight(1f)) { activeTab = 1 }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))
                        NeoNavButton("لیست من", "♥", activeTab == 3, false, palette, Modifier.weight(1f)) { activeTab = 3 }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))
                        NeoNavButton("ادامه", "▶", false, true, palette, Modifier.weight(1f)) { quickResumeOrPlay() }
                        Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(palette.line))
                        NeoNavButton("بیشتر", "•••", showMoreSheet || activeTab == 0 || activeTab == 4, false, palette, Modifier.weight(1f)) { showMoreSheet = true }
                    }
                }
            }

            if (loading && activeTab != 1 && !showAuthScreen) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                    Box(modifier = Modifier.neoSurface(palette.paper, palette.line, palette.shadow).padding(18.dp)) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                }
            }

            if (showMoreSheet) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x99111111))
                        .clickable { showMoreSheet = false },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.bg)
                            .border(3.dp, palette.line)
                            .clickable(enabled = false) {}
                            .padding(16.dp)
                    ) {
                        Text("همه بخش‌ها", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 18.sp)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            NeoSheetTile("⌂", "خانه", palette, Modifier.weight(1f)) { activeTab = 2; showMoreSheet = false }
                            NeoSheetTile("⌕", "فیلتر", palette, Modifier.weight(1f)) { activeTab = 1; advancedSearchMode = true; showMoreSheet = false }
                            NeoSheetTile("♥", "علاقه‌مندی", palette, Modifier.weight(1f)) { activeTab = 3; myListTab = 0; showMoreSheet = false }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            NeoSheetTile("⏱", "تاریخچه", palette, Modifier.weight(1f)) { activeTab = 3; myListTab = 1; showMoreSheet = false }
                            NeoSheetTile("👤", "پروفایل", palette, Modifier.weight(1f)) { activeTab = 0; showMoreSheet = false }
                            NeoSheetTile("⚙", "تنظیمات", palette, Modifier.weight(1f)) { activeTab = 4; showMoreSheet = false }
                        }
                    }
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
private fun NeoNavButton(
    label: String,
    icon: String,
    active: Boolean,
    isRun: Boolean,
    palette: NeoPalette,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val bg = when {
        isRun -> palette.cobalt
        active -> palette.accent
        else -> palette.paper
    }
    val fg = when {
        isRun -> Color.White
        active -> Color(0xFF111111)
        else -> palette.ink
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(bg)
            .clickable { onClick() }
    ) {
        if (active) {
            Box(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().height(4.dp).background(Color(0xFF111111)))
        }
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(icon, color = fg, fontWeight = FontWeight.Black, fontSize = 16.sp)
            Text(label, color = fg, fontWeight = FontWeight.Black, fontSize = 10.5.sp)
        }
    }
}

@Composable
private fun NeoSheetTile(icon: String, label: String, palette: NeoPalette, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
            .clickable { onClick() }
            .padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(icon, color = palette.ink, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Spacer(Modifier.height(4.dp))
        Text(label, color = palette.ink, fontWeight = FontWeight.Black, fontSize = 12.sp)
    }
}

@Composable
private fun NeoQuickTile(
    icon: String,
    title: String,
    sub: String,
    bg: Color,
    fg: Color,
    palette: NeoPalette,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .heightIn(min = 90.dp)
            .neoSurface(bg, palette.line, palette.shadow, 4.dp, 2.5.dp)
            .clickable { onClick() }
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(icon, color = fg, fontWeight = FontWeight.Black, fontSize = 20.sp)
        Column {
            Text(title, color = fg, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = fg.copy(alpha = 0.85f), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NeoStatItem(value: String, label: String, palette: NeoPalette) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = palette.ink, fontWeight = FontWeight.Black, fontSize = 22.sp)
        Text(label, color = palette.muted, fontWeight = FontWeight.Black, fontSize = 10.5.sp)
    }
}

@Composable
private fun NeoActionRow(title: String, badge: String, badgeBg: Color, badgeFg: Color, palette: NeoPalette, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
            .clickable { onClick() }
            .heightIn(min = palette.rowHeight)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.background(badgeBg).border(2.dp, palette.line).padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text(badge, color = badgeFg, fontWeight = FontWeight.Black, fontSize = 11.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(title, color = palette.ink, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text("›", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 20.sp)
    }
}

@Composable
private fun NeoSearchBox(value: String, onValueChange: (String) -> Unit, placeholder: String, palette: NeoPalette, onSearch: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = palette.ink, modifier = Modifier.size(20.dp).clickable { onSearch() })
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = palette.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                textStyle = TextStyle(color = palette.ink, fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) Icon(Icons.Default.Close, contentDescription = null, tint = palette.ink, modifier = Modifier.size(18.dp).clickable { onValueChange("") })
    }
}

@Composable
private fun NeoDropdownCard(
    label: String,
    selectedText: String,
    options: List<Pair<String, String>>,
    onSelect: (Pair<String, String>) -> Unit,
    palette: NeoPalette,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .neoSurface(palette.paper, palette.line, palette.shadow, 3.dp, 2.5.dp)
                .clickable { expanded = true }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                if (selectedText.startsWith("همه")) label else selectedText,
                color = palette.ink,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = palette.ink, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt -> DropdownMenuItem(text = { Text(opt.second, fontWeight = FontWeight.Bold) }, onClick = { onSelect(opt); expanded = false }) }
        }
    }
}

@Composable
private fun NeoCarouselSection(
    title: String,
    tagBg: Color,
    tagFg: Color,
    list: List<AnimeItem>,
    palette: NeoPalette,
    onClick: (AnimeItem) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Box(modifier = Modifier.neoSurface(tagBg, palette.line, palette.shadow, 3.dp, 2.5.dp).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(title, color = tagFg, fontWeight = FontWeight.Black, fontSize = 14.sp)
        }
        Text("←", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 18.sp)
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list) { anime -> NeoAnimeCard(anime, palette, Modifier.width(140.dp)) { onClick(anime) } }
    }
}

@Composable
private fun NeoAnimeCard(anime: AnimeItem, palette: NeoPalette, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    Column(
        modifier = modifier
            .neoSurface(palette.paper, palette.line, palette.shadow, 4.dp, 2.5.dp)
            .clickable { onClick() }
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(186.dp)) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(anime.poster).addHeader("User-Agent", AnimeScraper.UA).crossfade(true).build(),
                contentDescription = anime.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (anime.episodesCount.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(palette.yellow)
                        .border(2.dp, Color(0xFF111111))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(anime.episodesCount, color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 10.sp)
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(2.5.dp).background(palette.line))
        Column(modifier = Modifier.padding(8.dp)) {
            Text(anime.title, color = palette.ink, fontWeight = FontWeight.Black, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
