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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
        var activeTab by remember { mutableIntStateOf(2) } // 0=پروفایل, 1=جستجو, 2=خانه, 3=لیست من, 4=تنظیمات
        var advancedSearchMode by remember { mutableStateOf(false) }
        var myListTab by remember { mutableIntStateOf(0) }

        var authToken by remember { mutableStateOf(prefs.getString("auth_token", "") ?: "") }
        var userProfile by remember { mutableStateOf<UserProfile?>(null) }
        var showAuthDialog by remember { mutableStateOf(false) }
        var pendingAnime by remember { mutableStateOf<AnimeItem?>(null) }

        var emailInput by remember { mutableStateOf("") }
        var passInput by remember { mutableStateOf("") }
        var isRegisterMode by remember { mutableStateOf(true) }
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
        var selScore by remember { mutableStateOf("" to "همه امتیازها") }
        var selYear by remember { mutableStateOf("" to "همه سال‌ها") }
        var selOrder by remember { mutableStateOf("popularity" to "محبوب‌ترین") }

        var loading by remember { mutableStateOf(false) }
        var searchEmptyMsg by remember { mutableStateOf<String?>(null) }
        var selectedDetail by remember { mutableStateOf<AnimeDetail?>(null) }

        BackHandler(enabled = showAuthDialog || selectedDetail != null || advancedSearchMode || activeTab != 2) {
            when {
                showAuthDialog -> { showAuthDialog = false; pendingAnime = null }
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
                showAuthDialog = true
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
                        minScore = selScore.first,
                        year = selYear.first,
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
            launch {
                val cfg = RemoteConfig.fetchOrFallback()
                liveConfig = cfg
                if (cfg.noticeEnabled && cfg.noticeText.isNotBlank()) showNotice = true
                if (authToken.isNotBlank()) refreshCloudLibrary(authToken)
            }
            loadHome()
        }

        Box(modifier = Modifier.fillMaxSize().background(bgColor)) {
            // پاپ‌آپ مستقیم ثبت‌نام و ورود (دقیقاً مشابه انیمه‌گیت — بدون کد ۶ رقمی)
            if (showAuthDialog) {
                AlertDialog(
                    onDismissRequest = { if (!authLoading) { showAuthDialog = false; pendingAnime = null } },
                    containerColor = cardBg,
                    title = {
                        Text(
                            if (isRegisterMode) "ساخت حساب کاربری" else "ورود به حساب کاربری",
                            color = primary,
                            fontWeight = FontWeight.Black
                        )
                    },
                    text = {
                        Column {
                            Text(
                                "برای تماشای انیمه‌ها و ذخیره لیست من وارد حساب خود شوید.",
                                color = textSub,
                                fontSize = 12.5.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = emailInput,
                                onValueChange = { emailInput = it },
                                label = { Text("جیمیل / ایمیل") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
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
                                Spacer(Modifier.height(8.dp))
                                Text(authMsg!!, color = primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            enabled = !authLoading,
                            onClick = {
                                val em = emailInput.trim()
                                if (!em.contains("@") || !em.contains(".")) {
                                    authMsg = "لطفاً یک ایمیل معتبر وارد کنید"
                                    return@Button
                                }
                                if (passInput.length < 6) {
                                    authMsg = "رمز عبور باید حداقل ۶ کاراکتر باشد"
                                    return@Button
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
                                        prefs.edit().putString("auth_token", tok).apply()
                                        authToken = tok
                                        userProfile = prof
                                        showAuthDialog = false
                                        refreshCloudLibrary(tok)
                                        Toast.makeText(ctx, "خوش آمدید ${prof.email}", Toast.LENGTH_SHORT).show()
                                        val target = pendingAnime
                                        pendingAnime = null
                                        if (target != null) openAnime(target)
                                    } catch (e: Exception) {
                                        authMsg = e.message
                                    } finally {
                                        authLoading = false
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = primary)
                        ) {
                            if (authLoading) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(if (isRegisterMode) "ثبت‌نام" else "ورود", color = Color.White)
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !authLoading,
                            onClick = { isRegisterMode = !isRegisterMode; authMsg = null }
                        ) {
                            Text(if (isRegisterMode) "حساب دارم (ورود)" else "ثبت‌نام جدید", color = textMain)
                        }
                    }
                )
            }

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
                        Column {
                            if (detail.score.isNotBlank()) {
                                Text("★ ${detail.score}  |  ${detail.year}", color = primary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Spacer(Modifier.height(6.dp))
                            }
                            Text(detail.description, color = textSub, fontSize = 12.5.sp, maxLines = 7, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("قسمت‌ها (${detail.episodes.size})", color = textMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(8.dp))
                    if (detail.episodes.isEmpty()) {
                        Text("هنوز قسمتی روی سرورهای منبع برای این انیمه پیدا نشد.", color = textSub, fontSize = 13.sp)
                    } else {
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
                                            showAuthDialog = true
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
                }
                return@Box
            }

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
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(color = primary)
                                        Spacer(Modifier.height(10.dp))
                                        Text("در حال بارگذاری انیمه‌ها...", color = textSub, fontSize = 13.sp)
                                    }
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
                                    AnimeCarouselSection("جدیدترین و در حال پخش", homeCatalog.airing, cardBg, borderColor, textMain, textSub, primary) { openAnime(it) }
                                    Spacer(Modifier.height(18.dp))
                                    AnimeCarouselSection("برترین انیمه‌های فصل", homeCatalog.seasonal, cardBg, borderColor, textMain, textSub, primary) { openAnime(it) }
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
                                CompactSearchBox(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = "عنوان انیمه ...",
                                    inputBg = cardBg,
                                    borderColor = borderColor,
                                    textMain = textMain,
                                    textSub = textSub,
                                    onSearch = { executeSearch() }
                                )
                                Spacer(Modifier.height(14.dp))
                                Text("فیلترهای خود را انتخاب کنید.", color = textSub, fontSize = 12.5.sp)
                                Spacer(Modifier.height(10.dp))

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    FilterDropdownCard(
                                        label = "ژانرها",
                                        selectedText = selGenre.second,
                                        icon = Icons.Default.GridView,
                                        options = listOf("" to "همه ژانرها", "Action" to "اکشن", "Fantasy" to "فانتزی", "Adventure" to "ماجراجویی", "Sci-Fi" to "علمی‌تخیلی", "Romance" to "عاشقانه", "Comedy" to "کمدی", "Drama" to "درام", "Horror" to "ترسناک", "Sports" to "ورزشی"),
                                        onSelect = { selGenre = it },
                                        cardBg = cardBg, borderColor = borderColor, textMain = textMain, textSub = textSub,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterDropdownCard(
                                        label = "وضعیت",
                                        selectedText = selStatus.second,
                                        icon = Icons.Default.Visibility,
                                        options = listOf("" to "همه وضعیت‌ها", "RELEASING" to "در حال پخش", "FINISHED" to "پایان‌یافته", "NOT_YET_RELEASED" to "به‌زودی"),
                                        onSelect = { selStatus = it },
                                        cardBg = cardBg, borderColor = borderColor, textMain = textMain, textSub = textSub,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    FilterDropdownCard(
                                        label = "نوع",
                                        selectedText = selType.second,
                                        icon = Icons.Default.Tv,
                                        options = listOf("" to "همه نوع‌ها", "TV" to "سریالی (TV)", "MOVIE" to "سینمایی", "OVA" to "OVA", "ONA" to "ONA"),
                                        onSelect = { selType = it },
                                        cardBg = cardBg, borderColor = borderColor, textMain = textMain, textSub = textSub,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterDropdownCard(
                                        label = "امتیاز",
                                        selectedText = selScore.second,
                                        icon = Icons.Default.Star,
                                        options = listOf("" to "همه امتیازها", "8" to "بالای ۸", "7" to "بالای ۷", "6" to "بالای ۶"),
                                        onSelect = { selScore = it },
                                        cardBg = cardBg, borderColor = borderColor, textMain = textMain, textSub = textSub,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    FilterDropdownCard(
                                        label = "سال",
                                        selectedText = selYear.second,
                                        icon = Icons.Default.DateRange,
                                        options = listOf("" to "همه سال‌ها", "2026" to "2026", "2025" to "2025", "2024" to "2024", "2023" to "2023", "2022" to "2022", "2020" to "2020"),
                                        onSelect = { selYear = it },
                                        cardBg = cardBg, borderColor = borderColor, textMain = textMain, textSub = textSub,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterDropdownCard(
                                        label = "مرتب‌سازی",
                                        selectedText = selOrder.second,
                                        icon = Icons.Default.SwapVert,
                                        options = listOf("popularity" to "محبوب‌ترین", "score" to "بالاترین امتیاز", "start_date" to "جدیدترین", "favorites" to "بیشترین علاقه‌مندی"),
                                        onSelect = { selOrder = it },
                                        cardBg = cardBg, borderColor = borderColor, textMain = textMain, textSub = textSub,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = { executeSearch() },
                                    colors = ButtonDefaults.buttonColors(containerColor = primary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("اعمال فیلتر", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                                CompactSearchBox(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = "جستجو سریع (انیمه خود را بنویسید) ...",
                                    inputBg = inputBg,
                                    borderColor = borderColor,
                                    textMain = textMain,
                                    textSub = textSub,
                                    onSearch = { executeSearch() }
                                )
                                Spacer(Modifier.height(14.dp))
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Button(
                                        onClick = { advancedSearchMode = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = primary),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)
                                    ) {
                                        Icon(Icons.Default.FilterList, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("رفتن به جستجوی پیشرفته", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                if (loading) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = primary)
                                    }
                                } else if (searchEmptyMsg != null) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(searchEmptyMsg!!, color = textSub)
                                    }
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
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(0 to "انیمه", 1 to "تاریخچه انیمه").forEach { (idx, label) ->
                                    val on = myListTab == idx
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (on) primary else cardBg)
                                            .border(1.dp, if (on) primary else borderColor, RoundedCornerShape(10.dp))
                                            .clickable { myListTab = idx }
                                            .padding(horizontal = 18.dp, vertical = 9.dp)
                                    ) {
                                        Text(label, color = if (on) Color.White else textMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            CompactSearchBox(
                                value = myListFilterText,
                                onValueChange = { myListFilterText = it },
                                placeholder = "جستجو در لیست من ...",
                                inputBg = cardBg,
                                borderColor = borderColor,
                                textMain = textMain,
                                textSub = textSub,
                                onSearch = {}
                            )
                            Spacer(Modifier.height(12.dp))
                            if (myListTab == 0) {
                                val filtered = favorites.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
                                if (filtered.isEmpty()) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("لیست علاقه‌مندی‌ها خالی است.", color = textSub)
                                    }
                                } else {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(2),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(filtered) { anime ->
                                            AnimeGridCard(anime, cardBg, borderColor, textMain, textSub) { openAnime(anime) }
                                        }
                                    }
                                }
                            } else {
                                val filteredH = history.filter { myListFilterText.isBlank() || it.title.contains(myListFilterText, ignoreCase = true) }
                                if (filteredH.isEmpty()) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("تاریخچه تماشایی ثبت نشده است.", color = textSub)
                                    }
                                } else {
                                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        filteredH.forEach { h ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(cardBg)
                                                    .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                                                    .clickable { openAnime(AnimeItem(h.url, h.title, h.poster)) }
                                                    .padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                AsyncImage(
                                                    model = ImageRequest.Builder(ctx).data(h.poster).addHeader("User-Agent", AnimeScraper.UA).build(),
                                                    contentDescription = h.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.width(54.dp).height(72.dp).clip(RoundedCornerShape(10.dp))
                                                )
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                                    .background(primary)
                                    .padding(top = 28.dp, bottom = 22.dp, start = 20.dp, end = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier.size(78.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    userProfile?.email?.substringBefore("@") ?: "کاربر مهمان",
                                    color = Color.White,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp
                                )
                                Text(
                                    userProfile?.email ?: "برای همگام‌سازی و تماشا وارد حساب شوید",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 13.sp
                                )
                                Spacer(Modifier.height(18.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text("نوع اشتراک", color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                                            Text(if (userProfile?.isVip == true) "VIP ویژه" else "رایگان", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("وضعیت حساب", color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                                        Text(if (userProfile != null) "متصل به ابری ✓" else "وارد نشده", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                }
                            }

                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (userProfile == null) {
                                    ProfileMenuRow(Icons.Default.Person, "ورود یا ثبت‌نام با ایمیل", cardBg, borderColor, textMain, textSub) {
                                        authMsg = null
                                        showAuthDialog = true
                                    }
                                } else {
                                    ProfileMenuRow(Icons.Default.ShoppingCart, "خرید یا تمدید اشتراک VIP", cardBg, borderColor, textMain, textSub) {
                                        Toast.makeText(ctx, "برای فعال‌سازی VIP با پشتیبانی تماس بگیرید", Toast.LENGTH_SHORT).show()
                                    }
                                    ProfileMenuRow(Icons.Default.Favorite, "لیست‌های من (${favorites.size})", cardBg, borderColor, textMain, textSub) {
                                        activeTab = 3
                                    }
                                    ProfileMenuRow(Icons.Default.Refresh, "بروزرسانی وضعیت اشتراک", cardBg, borderColor, textMain, textSub) {
                                        refreshCloudLibrary(authToken)
                                        Toast.makeText(ctx, "اطلاعات حساب بروزرسانی شد", Toast.LENGTH_SHORT).show()
                                    }
                                    ProfileMenuRow(Icons.Default.ExitToApp, "خروج از حساب کاربری", cardBg, borderColor, primary, primary) {
                                        prefs.edit().remove("auth_token").apply()
                                        authToken = ""
                                        userProfile = null
                                        history = emptyList()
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
                                Switch(
                                    checked = darkMode,
                                    onCheckedChange = {
                                        darkMode = it
                                        prefs.edit().putBoolean("dark_mode", it).apply()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (loading && activeTab != 1) {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = primary)
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(cardBg)
                    .border(1.dp, borderColor)
                    .padding(vertical = 8.dp),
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
                        modifier = Modifier.clickable {
                            activeTab = idx
                            if (idx != 1) advancedSearchMode = false
                        }.padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(icon, contentDescription = label, tint = if (on) primary else textSub, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(2.dp))
                        Text(label, color = if (on) primary else textSub, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSearchBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    inputBg: Color,
    borderColor: Color,
    textMain: Color,
    textSub: Color,
    onSearch: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(inputBg)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.Search,
            contentDescription = null,
            tint = textSub,
            modifier = Modifier.size(20.dp).clickable { onSearch() }
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, color = textSub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = textMain, fontSize = 13.5.sp),
                cursorBrush = SolidColor(Color(0xFFC81047)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                Icons.Default.Close,
                contentDescription = null,
                tint = textSub,
                modifier = Modifier.size(18.dp).clickable { onValueChange("") }
            )
        }
    }
}

@Composable
private fun FilterDropdownCard(
    label: String,
    selectedText: String,
    icon: ImageVector,
    options: List<Pair<String, String>>,
    onSelect: (Pair<String, String>) -> Unit,
    cardBg: Color,
    borderColor: Color,
    textMain: Color,
    textSub: Color,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(cardBg)
                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(icon, contentDescription = null, tint = textSub, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (selectedText.startsWith("همه")) label else selectedText,
                    color = textMain,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = textSub, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt.second) },
                    onClick = { onSelect(opt); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun AnimeCarouselSection(
    title: String,
    list: List<AnimeItem>,
    cardBg: Color,
    borderColor: Color,
    textMain: Color,
    textSub: Color,
    primary: Color,
    onClick: (AnimeItem) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = textMain, fontWeight = FontWeight.Black, fontSize = 16.sp)
        Icon(Icons.Default.ArrowBack, contentDescription = null, tint = primary, modifier = Modifier.size(20.dp))
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(list) { anime ->
            AnimePosterCard(anime, cardBg, borderColor, textMain, textSub, Modifier.width(142.dp)) { onClick(anime) }
        }
    }
}

@Composable
private fun AnimeGridCard(
    anime: AnimeItem,
    cardBg: Color,
    borderColor: Color,
    textMain: Color,
    textSub: Color,
    onClick: () -> Unit
) {
    AnimePosterCard(anime, cardBg, borderColor, textMain, textSub, Modifier.fillMaxWidth(), onClick)
}

@Composable
private fun AnimePosterCard(
    anime: AnimeItem,
    cardBg: Color,
    borderColor: Color,
    textMain: Color,
    textSub: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val ctx = LocalContext.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable { onClick() }
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(195.dp)) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(anime.poster).addHeader("User-Agent", AnimeScraper.UA).crossfade(true).build(),
                contentDescription = anime.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (anime.score.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(anime.score, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(12.dp))
                }
            }
        }
        Column(modifier = Modifier.padding(8.dp)) {
            Text(anime.title, color = textMain, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(
                listOfNotNull(
                    anime.episodesCount.takeIf { it.isNotBlank() }?.let { "Ep $it" },
                    anime.year.takeIf { it.isNotBlank() }
                ).joinToString("  ·  "),
                color = textSub,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun ProfileMenuRow(
    icon: ImageVector,
    title: String,
    cardBg: Color,
    borderColor: Color,
    textColor: Color,
    iconTint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, color = textColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = iconTint)
    }
}
