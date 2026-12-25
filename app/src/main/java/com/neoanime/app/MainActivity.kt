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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlinx.coroutines.withTimeoutOrNull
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
    var subEngine by remember { mutableStateOf(SubtitleTranslator.normalizeEngineKey(prefs.getString("sub_engine", "fast_1"))) }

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
        var isRegisterMode by remember { mutableStateOf(false) }
        var authMsg by remember { mutableStateOf<String?>(null) }
        var authLoading by remember { mutableStateOf(false) }
        var showResetDialog by remember { mutableStateOf(false) }
        var resetStep by remember { mutableIntStateOf(1) }
        var resetEmail by remember { mutableStateOf("") }
        var resetCode by remember { mutableStateOf("") }
        var resetNewPass by remember { mutableStateOf("") }
        var resetMsg by remember { mutableStateOf<String?>(null) }
        var resetMsgIsError by remember { mutableStateOf(true) }
        var resetLoading by remember { mutableStateOf(false) }

        var liveConfig by remember { mutableStateOf(RemoteConfig.fallbackConfig()) }
        var showNotice by remember { mutableStateOf(false) }

        var homeCatalog by remember { mutableStateOf(HomeCatalog(emptyList(), emptyList(), emptyList(), emptyList())) }
        var homeLoading by remember { mutableStateOf(true) }
        var homeError by remember { mutableStateOf<String?>(null) }

        var searchResults by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
        var currentPage by remember { mutableIntStateOf(1) }
        var hasMorePages by remember { mutableStateOf(true) }
        var favorites by remember { mutableStateOf(loadLocalFavorites(ctx)) }
        var history by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
        var myListFilterText by remember { mutableStateOf("") }

        var searchQuery by remember { mutableStateOf("") }
        var activeCategoryTitle by remember { mutableStateOf("جستجو و آرشیو") }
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
            if (authToken.isBlank()) {
                pendingAnime = item
                openAuth()
                return
            }
            scope.launch {
                loading = true
                try {
                    val detail = withTimeoutOrNull(15_000L) {
                        AnimeScraper.getAnimeDetailWithEpisodes(item)
                    }
                    if (detail != null) {
                        selectedDetail = detail
                    } else {
                        Toast.makeText(ctx, "پاسخ سرور زمان‌بر شد؛ لطفاً دوباره بزنید", Toast.LENGTH_SHORT).show()
                    }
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

        fun executeSearch(
            page: Int = 1,
            append: Boolean = false,
            qOverride: String = searchQuery,
            genreOverride: String = selGenre.first,
            statusOverride: String = selStatus.first,
            typeOverride: String = selType.first,
            orderOverride: String = selOrder.first
        ) {
            if (append && (loading || !hasMorePages)) return
            scope.launch {
                loading = true
                searchEmptyMsg = null
                advancedSearchMode = false
                if (!append) {
                    searchResults = emptyList()
                    hasMorePages = true
                }
                val existingUrls = if (append) searchResults.map { it.url }.toSet() else emptySet()
                val existingTitles = if (append) {
                    searchResults.map { it.title.lowercase().replace(Regex("[^a-z0-9]"), "") }.filter { it.isNotBlank() }.toSet()
                } else emptySet()
                try {
                    val res = AnimeScraper.searchAdvanced(
                        query = qOverride,
                        genreName = genreOverride,
                        status = statusOverride,
                        type = typeOverride,
                        orderBy = orderOverride,
                        page = page,
                        excludeUrls = existingUrls,
                        excludeTitleKeys = existingTitles
                    )
                    if (append) {
                        val beforeCount = searchResults.size
                        val merged = (searchResults + res).distinctBy { it.url }
                        if (merged.size > beforeCount) {
                            searchResults = merged
                            currentPage = page
                            hasMorePages = true
                        } else {
                            hasMorePages = false
                            Toast.makeText(ctx, "انیمه جدیدتری در این دسته پیدا نشد", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        currentPage = page
                        searchResults = res.distinctBy { it.url }
                        hasMorePages = searchResults.isNotEmpty()
                    }
                    if (searchResults.isEmpty()) searchEmptyMsg = "انیمه‌ای با این مشخصات پیدا نشد."
                } catch (e: Exception) {
                    if (!append) searchEmptyMsg = "خطا در جستجو: ${e.message}"
                } finally {
                    loading = false
                }
            }
        }

        fun openHomeCategory(
            title: String,
            statusPair: Pair<String, String>,
            orderPair: Pair<String, String>
        ) {
            searchQuery = ""
            activeCategoryTitle = title
            selGenre = "" to "همه ژانرها"
            selType = "" to "همه نوع‌ها"
            selStatus = statusPair
            selOrder = orderPair
            activeTab = 1
            advancedSearchMode = false
            executeSearch(
                page = 1,
                append = false,
                qOverride = "",
                genreOverride = "",
                statusOverride = statusPair.first,
                typeOverride = "",
                orderOverride = orderPair.first
            )
        }

        LaunchedEffect(Unit) {
            val cfg = RemoteConfig.fetchOrFallback()
            liveConfig = cfg
            if (cfg.noticeEnabled && cfg.noticeText.isNotBlank()) showNotice = true
            if (!prefs.contains("sub_engine")) subEngine = SubtitleTranslator.normalizeEngineKey(cfg.defaultTranslator)
            if (authToken.isNotBlank()) refreshCloudLibrary(authToken)
            loadHome()
        }

        Box(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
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
                AnimeDetailView(
                    detail = detail,
                    isFav = favorites.any { it.url == detail.url },
                    palette = palette,
                    onBack = { selectedDetail = null },
                    onToggleFav = {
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
                    },
                    onPlayEpisode = { ep ->
                        if (authToken.isBlank()) {
                            openAuth()
                            return@AnimeDetailView
                        }
                        scope.launch {
                            AuthApi.saveHistory(authToken, AnimeItem(detail.url, detail.title, detail.poster), ep.number)
                            refreshCloudLibrary(authToken)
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
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    NeoTopHeader(
                        userProfile = userProfile,
                        palette = palette,
                        onLogoClick = { activeTab = 2; advancedSearchMode = false },
                        onProfileClick = { activeTab = 0 },
                        onRefreshClick = { loadHome() }
                    )

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (activeTab) {
                            2 -> HomeTabView(
                                homeLoading = homeLoading,
                                homeError = homeError,
                                homeCatalog = homeCatalog,
                                favoritesCount = favorites.size,
                                history = history,
                                autoFaSub = autoFaSub,
                                palette = palette,
                                onRetry = { loadHome() },
                                onResumePlay = { quickResumeOrPlay() },
                                onGoFilter = { activeTab = 1; advancedSearchMode = true },
                                onGoMyList = { activeTab = 3 },
                                onGoSettings = { activeTab = 4 },
                                onOpenAnime = { openAnime(it) },
                                onSeeAllCategory = { title, statusPair, orderPair ->
                                    openHomeCategory(title, statusPair, orderPair)
                                }
                            )
                            1 -> SearchTabView(
                                headerTitle = activeCategoryTitle,
                                advancedSearchMode = advancedSearchMode,
                                onAdvancedModeChange = { advancedSearchMode = it },
                                searchQuery = searchQuery,
                                onSearchQueryChange = { searchQuery = it },
                                selGenre = selGenre,
                                onGenreChange = { selGenre = it },
                                selStatus = selStatus,
                                onStatusChange = { selStatus = it },
                                selType = selType,
                                onTypeChange = { selType = it },
                                selOrder = selOrder,
                                onOrderChange = { selOrder = it },
                                loading = loading,
                                searchEmptyMsg = searchEmptyMsg,
                                searchResults = searchResults,
                                currentPage = currentPage,
                                hasMorePages = hasMorePages,
                                palette = palette,
                                onExecuteSearch = { p, app -> if (!app && searchQuery.isNotBlank()) activeCategoryTitle = "نتایج: $searchQuery"; executeSearch(p, app) },
                                onClearFilters = {
                                    searchQuery = ""
                                    activeCategoryTitle = "جستجو و آرشیو"
                                    selGenre = "" to "همه ژانرها"
                                    selStatus = "" to "همه وضعیت‌ها"
                                    selType = "" to "همه نوع‌ها"
                                    selOrder = "update" to "جدیدترین"
                                },
                                onOpenAnime = { openAnime(it) }
                            )
                            3 -> MyListTabView(
                                myListTab = myListTab,
                                onMyListTabChange = { myListTab = it },
                                myListFilterText = myListFilterText,
                                onFilterTextChange = { myListFilterText = it },
                                favorites = favorites,
                                history = history,
                                palette = palette,
                                onOpenAnime = { openAnime(it) }
                            )
                            0 -> ProfileTabView(
                                userProfile = userProfile,
                                vipEnabled = liveConfig.vipEnabled,
                                favoritesCount = favorites.size,
                                historyCount = history.size,
                                palette = palette,
                                onOpenAuth = { openAuth() },
                                onGoFavs = { activeTab = 3; myListTab = 0 },
                                onGoHistory = { activeTab = 3; myListTab = 1 },
                                onGoSettings = { activeTab = 4 },
                                onLogout = {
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
                            )
                            4 -> SettingsTabView(
                                darkMode = darkMode,
                                onDarkModeChange = { darkMode = it; prefs.edit().putBoolean("dark_mode", it).apply() },
                                accentHex = accentHex,
                                onAccentHexChange = { accentHex = it; prefs.edit().putString("accent_hex", it).apply() },
                                densityMode = densityMode,
                                onDensityModeChange = { densityMode = it; prefs.edit().putString("density_mode", it).apply() },
                                autoFaSub = autoFaSub,
                                onAutoFaSubChange = { autoFaSub = it; prefs.edit().putBoolean("auto_fa_sub", it).apply() },
                                subEngine = subEngine,
                                onSubEngineChange = { subEngine = it; prefs.edit().putString("sub_engine", it).apply() },
                                palette = palette
                            )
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
                        NeoNavButton("جستجو", "⌕", activeTab == 1, false, palette, Modifier.weight(1f)) { activeCategoryTitle = "جستجو و آرشیو"; activeTab = 1 }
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
                NeoMoreSheet(
                    palette = palette,
                    onDismiss = { showMoreSheet = false },
                    onSelectTab = { tab, adv, listT ->
                        activeTab = tab
                        if (adv) advancedSearchMode = true
                        if (listT != null) myListTab = listT
                        showMoreSheet = false
                    }
                )
            }

            if (showAuthScreen) {
                NeoAuthScreen(
                    palette = palette,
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
                        resetEmail = emailInput.trim()
                        resetCode = ""
                        resetNewPass = ""
                        resetMsg = null
                        resetStep = 1
                        showResetDialog = true
                    },
                    onDismiss = {
                        if (!authLoading) {
                            showAuthScreen = false
                            pendingAnime = null
                        }
                    }
                )
            }

            if (showResetDialog) {
                AlertDialog(
                    onDismissRequest = { if (!resetLoading) showResetDialog = false },
                    containerColor = palette.paper,
                    title = {
                        Text(
                            if (resetStep == 1) "بازیابی رمز عبور" else "تغییر رمز عبور با کد ۶ رقمی",
                            color = palette.ink,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (resetStep == 1) {
                                Text("ایمیلی که با آن ثبت‌نام کرده‌اید را وارد کنید تا کد بازیابی ارسال شود:", color = palette.muted, fontSize = 12.5.sp)
                                OutlinedTextField(
                                    value = resetEmail,
                                    onValueChange = { resetEmail = it },
                                    singleLine = true,
                                    label = { Text("ایمیل") }
                                )
                            } else {
                                Text("کد ۶ رقمی ارسال‌شده به ایمیل و رمز عبور جدید را وارد کنید:", color = palette.muted, fontSize = 12.5.sp)
                                OutlinedTextField(
                                    value = resetCode,
                                    onValueChange = { resetCode = it },
                                    singleLine = true,
                                    label = { Text("کد ۶ رقمی") }
                                )
                                OutlinedTextField(
                                    value = resetNewPass,
                                    onValueChange = { resetNewPass = it },
                                    singleLine = true,
                                    label = { Text("رمز عبور جدید (حداقل ۶ کاراکتر)") }
                                )
                            }
                            if (!resetMsg.isNullOrBlank()) {
                                Text(
                                    resetMsg!!,
                                    color = if (resetMsgIsError) palette.red else palette.green,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    },
                    confirmButton = {
                        Box(
                            modifier = Modifier
                                .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                                .clickable(enabled = !resetLoading) {
                                    scope.launch {
                                        resetLoading = true
                                        resetMsg = null
                                        try {
                                            val cleanEm = resetEmail.trim().lowercase()
                                            resetEmail = cleanEm
                                            if (resetStep == 1) {
                                                val msg = AuthApi.requestPasswordReset(cleanEm)
                                                resetMsgIsError = false
                                                resetMsg = msg
                                                resetStep = 2
                                            } else {
                                                val (tok, prof) = AuthApi.confirmPasswordReset(cleanEm, resetCode.trim(), resetNewPass)
                                                CredentialVault.save(ctx, rememberMe, cleanEm, resetNewPass)
                                                prefs.edit().putString("auth_token", tok).apply()
                                                authToken = tok
                                                userProfile = prof
                                                emailInput = cleanEm
                                                passInput = resetNewPass
                                                authMsg = null
                                                resetMsg = null
                                                resetCode = ""
                                                resetNewPass = ""
                                                resetStep = 1
                                                showResetDialog = false
                                                showAuthScreen = false
                                                refreshCloudLibrary(tok)
                                                Toast.makeText(ctx, "رمز عبور تغییر کرد و وارد حساب شدید ✓", Toast.LENGTH_LONG).show()
                                                val target = pendingAnime
                                                pendingAnime = null
                                                if (target != null) openAnime(target)
                                            }
                                        } catch (e: Exception) {
                                            resetMsgIsError = true
                                            resetMsg = e.message ?: "خطا در بازیابی رمز"
                                        } finally {
                                            resetLoading = false
                                        }
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                if (resetLoading) "صبر کنید..." else if (resetStep == 1) "ارسال کد" else "تغییر رمز",
                                color = Color(0xFF111111),
                                fontWeight = FontWeight.Black
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { if (!resetLoading) showResetDialog = false }) {
                            Text("انصراف", color = palette.ink, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun NeoTopHeader(
    userProfile: UserProfile?,
    palette: NeoPalette,
    onLogoClick: () -> Unit,
    onProfileClick: () -> Unit,
    onRefreshClick: () -> Unit
) {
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
                .clickable { onLogoClick() }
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
                .clickable { onProfileClick() }
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                if (userProfile == null) "مهمان" else if (userProfile.isVip) "VIP" else "عضو",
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
                .clickable { onRefreshClick() }
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text("↻", color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp)
        }
    }
}

@Composable
private fun AnimeDetailView(
    detail: AnimeDetail,
    isFav: Boolean,
    palette: NeoPalette,
    onBack: () -> Unit,
    onToggleFav: () -> Unit,
    onPlayEpisode: (EpisodeItem) -> Unit
) {
    val ctx = LocalContext.current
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
                    .clickable { onBack() }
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
                    .clickable { onToggleFav() }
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
                        .clickable { onPlayEpisode(ep) }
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
}

@Composable
private fun HomeTabView(
    homeLoading: Boolean,
    homeError: String?,
    homeCatalog: HomeCatalog,
    favoritesCount: Int,
    history: List<HistoryItem>,
    autoFaSub: Boolean,
    palette: NeoPalette,
    onRetry: () -> Unit,
    onResumePlay: () -> Unit,
    onGoFilter: () -> Unit,
    onGoMyList: () -> Unit,
    onGoSettings: () -> Unit,
    onOpenAnime: (AnimeItem) -> Unit,
    onSeeAllCategory: (String, Pair<String, String>, Pair<String, String>) -> Unit
) {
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
                    Text(homeError, color = palette.ink, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                            .clickable { onRetry() }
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
                    ) { onResumePlay() }
                    NeoQuickTile(
                        icon = "⌕",
                        title = "جستجو و فیلتر",
                        sub = "ژانر · قدیمی‌ها · وضعیت",
                        bg = palette.accent,
                        fg = Color(0xFF111111),
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    ) { onGoFilter() }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    NeoQuickTile(
                        icon = "♥",
                        title = "لیست من",
                        sub = "$favoritesCount انیمه ذخیره",
                        bg = palette.yellow,
                        fg = Color(0xFF111111),
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    ) { onGoMyList() }
                    NeoQuickTile(
                        icon = "⚙",
                        title = "شخصی‌سازی",
                        sub = "رنگ · حالت شب · مترجم",
                        bg = palette.pink,
                        fg = Color(0xFF111111),
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    ) { onGoSettings() }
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
                        NeoStatItem("$favoritesCount", "علاقه‌مندی", palette)
                        NeoStatItem("${history.size}", "تماشاشده", palette)
                        NeoStatItem(if (autoFaSub) "ON" else "OFF", "زیرنویس FA", palette)
                    }
                    Spacer(Modifier.height(10.dp))
                    val goalProgress = ((history.size.coerceAtMost(10) + 2) / 12f)
                    NeoStripedBar(goalProgress, palette)
                }

                Spacer(Modifier.height(18.dp))
                NeoCarouselSection(
                    title = "در حال پخش",
                    tagBg = palette.accent,
                    tagFg = Color(0xFF111111),
                    list = homeCatalog.airing,
                    palette = palette,
                    onSeeAll = { onSeeAllCategory("در حال پخش", "ongoing" to "در حال پخش", "update" to "جدیدترین") }
                ) { onOpenAnime(it) }
                Spacer(Modifier.height(18.dp))
                NeoCarouselSection(
                    title = "جدیدترین‌ها",
                    tagBg = palette.yellow,
                    tagFg = Color(0xFF111111),
                    list = homeCatalog.seasonal,
                    palette = palette,
                    onSeeAll = { onSeeAllCategory("جدیدترین‌ها", "" to "همه وضعیت‌ها", "update" to "جدیدترین") }
                ) { onOpenAnime(it) }
                Spacer(Modifier.height(18.dp))
                NeoCarouselSection(
                    title = "محبوب‌ترین‌ها",
                    tagBg = palette.pink,
                    tagFg = Color(0xFF111111),
                    list = homeCatalog.popular,
                    palette = palette,
                    onSeeAll = { onSeeAllCategory("محبوب‌ترین‌ها", "" to "همه وضعیت‌ها", "popular" to "محبوب‌ترین") }
                ) { onOpenAnime(it) }
                Spacer(Modifier.height(18.dp))
                NeoCarouselSection(
                    title = "آرشیو کلاسیک و قدیمی‌ها",
                    tagBg = palette.green,
                    tagFg = Color(0xFF111111),
                    list = homeCatalog.classics,
                    palette = palette,
                    onSeeAll = { onSeeAllCategory("آرشیو کلاسیک و قدیمی‌ها", "completed" to "پایان‌یافته", "oldest" to "قدیمی‌ترین") }
                ) { onOpenAnime(it) }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun SearchTabView(
    headerTitle: String,
    advancedSearchMode: Boolean,
    onAdvancedModeChange: (Boolean) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selGenre: Pair<String, String>,
    onGenreChange: (Pair<String, String>) -> Unit,
    selStatus: Pair<String, String>,
    onStatusChange: (Pair<String, String>) -> Unit,
    selType: Pair<String, String>,
    onTypeChange: (Pair<String, String>) -> Unit,
    selOrder: Pair<String, String>,
    onOrderChange: (Pair<String, String>) -> Unit,
    loading: Boolean,
    searchEmptyMsg: String?,
    searchResults: List<AnimeItem>,
    currentPage: Int,
    hasMorePages: Boolean,
    palette: NeoPalette,
    onExecuteSearch: (Int, Boolean) -> Unit,
    onClearFilters: () -> Unit,
    onOpenAnime: (AnimeItem) -> Unit
) {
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
                        .clickable { onAdvancedModeChange(false) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) { Text("بازگشت", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 12.sp) }
            }
            Spacer(Modifier.height(14.dp))
            NeoSearchBox(searchQuery, onSearchQueryChange, "عنوان انیمه ...", palette) { onExecuteSearch(1, false) }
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
                    onGenreChange, palette, Modifier.weight(1f)
                )
                NeoDropdownCard(
                    "وضعیت", selStatus.second,
                    listOf("" to "همه وضعیت‌ها", "ongoing" to "در حال پخش", "completed" to "پایان‌یافته"),
                    onStatusChange, palette, Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoDropdownCard(
                    "نوع", selType.second,
                    listOf("" to "همه نوع‌ها", "tv" to "سریالی (TV)", "movie" to "سینمایی", "ova" to "OVA", "ona" to "ONA"),
                    onTypeChange, palette, Modifier.weight(1f)
                )
                NeoDropdownCard(
                    "مرتب‌سازی", selOrder.second,
                    listOf(
                        "update" to "جدیدترین", "latest" to "تازه‌اضافه‌شده",
                        "popular" to "محبوب‌ترین", "oldest" to "قدیمی‌ترین", "title" to "حروف الفبا"
                    ),
                    onOrderChange, palette, Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .weight(1.5f)
                        .neoSurface(palette.accent, palette.line, palette.shadow, 4.dp, 2.5.dp)
                        .clickable { onExecuteSearch(1, false) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) { Text("اعمال فیلتر", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 14.sp) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .neoSurface(palette.paper, palette.line, palette.shadow, 4.dp, 2.5.dp)
                        .clickable { onClearFilters() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) { Text("پاکسازی", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 13.sp) }
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().padding(palette.pad)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                NeoSectionHeader(headerTitle, palette.pink, Color(0xFF111111), palette)
                Box(
                    modifier = Modifier
                        .neoSurface(palette.yellow, palette.line, palette.shadow, 3.dp, 2.dp)
                        .clickable { onAdvancedModeChange(true) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) { Text("فیلتر پیشرفته ⚙", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 12.sp) }
            }
            Spacer(Modifier.height(12.dp))
            NeoSearchBox(searchQuery, onSearchQueryChange, "نام انیمه را بنویسید...", palette) { onExecuteSearch(1, false) }
            Spacer(Modifier.height(14.dp))
            if (loading && searchResults.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) }
            } else if (searchEmptyMsg != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(modifier = Modifier.neoSurface(palette.paper, palette.line, palette.shadow).padding(16.dp)) {
                        Text(searchEmptyMsg, color = palette.ink, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (searchResults.isNotEmpty()) {
                val gridState = rememberLazyGridState()
                val shouldLoadMore by remember(searchResults.size, hasMorePages, loading) {
                    derivedStateOf {
                        val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        hasMorePages && !loading && searchResults.size >= 6 && lastVisible >= searchResults.size - 4
                    }
                }
                LaunchedEffect(shouldLoadMore) {
                    if (shouldLoadMore) {
                        onExecuteSearch(currentPage + 1, true)
                    }
                }

                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(when { LocalConfiguration.current.screenWidthDp >= 840 -> 4; LocalConfiguration.current.screenWidthDp >= 600 -> 3; else -> 2 }),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(searchResults, key = { it.url }) { anime ->
                        NeoAnimeCard(anime, palette, Modifier.fillMaxWidth()) { onOpenAnime(anime) }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Spacer(Modifier.height(4.dp))
                        when {
                            loading -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text("در حال بارگذاری انیمه‌های بیشتر...", color = palette.ink, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                            hasMorePages -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                        .neoSurface(palette.accent, palette.line, palette.shadow, 3.dp, 2.dp)
                                        .clickable { onExecuteSearch(currentPage + 1, true) }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "بارگذاری بیشتر (نمایش ${searchResults.size} انیمه)",
                                        color = Color(0xFF111111),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                        .neoSurface(palette.paper, palette.line, palette.shadow, 2.dp, 2.dp)
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("پایان لیست (${searchResults.size} انیمه)", color = palette.muted, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyListTabView(
    myListTab: Int,
    onMyListTabChange: (Int) -> Unit,
    myListFilterText: String,
    onFilterTextChange: (String) -> Unit,
    favorites: List<AnimeItem>,
    history: List<HistoryItem>,
    palette: NeoPalette,
    onOpenAnime: (AnimeItem) -> Unit
) {
    val ctx = LocalContext.current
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
                        .clickable { onMyListTabChange(idx) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (on) Color(0xFF111111) else palette.ink, fontWeight = FontWeight.Black, fontSize = 12.5.sp)
                }
                if (i == 0) Box(modifier = Modifier.width(2.5.dp).height(40.dp).background(palette.line))
            }
        }
        Spacer(Modifier.height(12.dp))
        NeoSearchBox(myListFilterText, onFilterTextChange, "جستجو در لیست من...", palette) {}
        Spacer(Modifier.height(12.dp))
        if (myListTab == 0) {
            val filtered = favorites.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("لیست علاقه‌مندی‌ها خالی است.", color = palette.muted, fontWeight = FontWeight.Bold)
                }
            } else {
                LazyVerticalGrid(columns = GridCells.Fixed(when { LocalConfiguration.current.screenWidthDp >= 840 -> 4; LocalConfiguration.current.screenWidthDp >= 600 -> 3; else -> 2 }), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(filtered) { anime -> NeoAnimeCard(anime, palette, Modifier.fillMaxWidth()) { onOpenAnime(anime) } }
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
                                .clickable { onOpenAnime(AnimeItem(h.url, h.title, h.poster)) }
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

@Composable
private fun ProfileTabView(
    userProfile: UserProfile?,
    vipEnabled: Boolean,
    favoritesCount: Int,
    historyCount: Int,
    palette: NeoPalette,
    onOpenAuth: () -> Unit,
    onGoFavs: () -> Unit,
    onGoHistory: () -> Unit,
    onGoSettings: () -> Unit,
    onLogout: () -> Unit
) {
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
                if (vipEnabled) {
                    Box(modifier = Modifier.background(palette.yellow).border(2.dp, palette.line).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(if (userProfile?.isVip == true) "اشتراک VIP" else "کاربر عادی", color = Color(0xFF111111), fontWeight = FontWeight.Black, fontSize = 11.5.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        if (userProfile == null) {
            NeoActionRow("ورود یا ثبت‌نام", "AUTH", palette.accent, Color(0xFF111111), palette) { onOpenAuth() }
        } else {
            NeoActionRow("لیست علاقه‌مندی‌ها ($favoritesCount)", "FAV", palette.yellow, Color(0xFF111111), palette) { onGoFavs() }
            NeoActionRow("تاریخچه تماشا ($historyCount)", "HIST", palette.pink, Color(0xFF111111), palette) { onGoHistory() }
            NeoActionRow("تنظیمات ظاهر و زیرنویس", "SET", palette.green, Color(0xFF111111), palette) { onGoSettings() }
            NeoActionRow("خروج از حساب کاربری", "OUT", palette.red, Color.White, palette) { onLogout() }
        }
    }
}

@Composable
private fun SettingsTabView(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    accentHex: String,
    onAccentHexChange: (String) -> Unit,
    densityMode: String,
    onDensityModeChange: (String) -> Unit,
    autoFaSub: Boolean,
    onAutoFaSubChange: (Boolean) -> Unit,
    subEngine: String,
    onSubEngineChange: (String) -> Unit,
    palette: NeoPalette
) {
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
                NeoSwitch(checked = darkMode, onCheckedChange = onDarkModeChange, palette = palette)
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
                            .clickable { onAccentHexChange(hex) },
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
                            .clickable { onDensityModeChange(key) }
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
                    Text("ترجمه سریع و روان زیرنویس انیمه‌ها به فارسی", color = palette.muted, fontSize = 11.5.sp)
                }
                NeoSwitch(checked = autoFaSub, onCheckedChange = onAutoFaSubChange, palette = palette)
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
                        .clickable { onSubEngineChange(key) }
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

@Composable
private fun NeoMoreSheet(
    palette: NeoPalette,
    onDismiss: () -> Unit,
    onSelectTab: (Int, Boolean, Int?) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99111111))
            .clickable { onDismiss() },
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
                NeoSheetTile("⌂", "خانه", palette, Modifier.weight(1f)) { onSelectTab(2, false, null) }
                NeoSheetTile("⌕", "فیلتر", palette, Modifier.weight(1f)) { onSelectTab(1, true, null) }
                NeoSheetTile("♥", "علاقه‌مندی", palette, Modifier.weight(1f)) { onSelectTab(3, false, 0) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                NeoSheetTile("⏱", "تاریخچه", palette, Modifier.weight(1f)) { onSelectTab(3, false, 1) }
                NeoSheetTile("👤", "پروفایل", palette, Modifier.weight(1f)) { onSelectTab(0, false, null) }
                NeoSheetTile("⚙", "تنظیمات", palette, Modifier.weight(1f)) { onSelectTab(4, false, null) }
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
    onSeeAll: () -> Unit,
    onClick: (AnimeItem) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Box(
            modifier = Modifier
                .neoSurface(tagBg, palette.line, palette.shadow, 3.dp, 2.5.dp)
                .clickable { onSeeAll() }
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(title, color = tagFg, fontWeight = FontWeight.Black, fontSize = 14.sp)
        }
        Box(
            modifier = Modifier
                .neoSurface(palette.paper, palette.line, palette.shadow, 2.dp, 2.dp)
                .clickable { onSeeAll() }
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text("همه ←", color = palette.ink, fontWeight = FontWeight.Black, fontSize = 12.5.sp)
        }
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
