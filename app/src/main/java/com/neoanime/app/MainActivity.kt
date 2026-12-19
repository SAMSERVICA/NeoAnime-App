package com.neoanime.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private val BgDark = Color(0xFF0B0D14)
private val CardDark = Color(0xFF151926)
private val AccentCyan = Color(0xFF00E5FF)
private val AccentPurple = Color(0xFF7C4DFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDark,
                    surface = CardDark,
                    primary = AccentPurple,
                    secondary = AccentCyan
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    NeoAnimeApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeoAnimeApp() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("neoanime_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var baseUrl by remember {
        mutableStateOf(prefs.getString("base_url", "http://192.168.1.100:8000") ?: "http://192.168.1.100:8000")
    }
    var showSettings by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedDetail by remember { mutableStateOf<AnimeDetail?>(null) }

    fun loadHome() {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                items = ApiClient.getHome(baseUrl)
            } catch (e: Exception) {
                errorMsg = "خطا در اتصال به سرور: ${e.message}\nاز آیکون تنظیمات بالا آدرس سرور پایتون را وارد کنید."
            } finally {
                loading = false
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
                items = ApiClient.search(baseUrl, searchQuery.trim())
            } catch (e: Exception) {
                errorMsg = "خطا در جستجو: ${e.message}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(baseUrl) { loadHome() }

    if (showSettings) {
        var tempUrl by remember { mutableStateOf(baseUrl) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = CardDark,
            title = { Text("آدرس سرور بک‌اند پایتون", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = tempUrl,
                    onValueChange = { tempUrl = it },
                    singleLine = true,
                    label = { Text("مثلاً http://192.168.1.5:8000") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    baseUrl = tempUrl.trim().trimEnd('/')
                    prefs.edit().putString("base_url", baseUrl).apply()
                    showSettings = false
                }) { Text("ذخیره") }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text("انصراف") }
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
                        val target = ApiClient.getWatchTarget(baseUrl, ep.id)
                        val intent = Intent(ctx, PlayerActivity::class.java).apply {
                            putExtra("embed_url", target.embedUrl)
                            putExtra("referer", target.referer)
                            putExtra("base_url", baseUrl)
                            putExtra("title", "${detail.title} - Ep ${ep.number}")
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

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "NEO ANIME",
                color = AccentCyan,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
            IconButton(onClick = { showSettings = true }) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("جستجوی انیمه (مثلاً Naruto)...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            FilledIconButton(
                onClick = { doSearch() },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = AccentPurple)
            ) {
                Icon(Icons.Default.Search, contentDescription = "Search", tint = Color.White)
            }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentCyan)
            }
        } else if (errorMsg != null) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(errorMsg!!, color = Color(0xFFFF6E6E))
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
                            .clickable {
                                scope.launch {
                                    loading = true
                                    try {
                                        selectedDetail = ApiClient.getDetails(baseUrl, anime.id)
                                    } catch (e: Exception) {
                                        errorMsg = "خطا در دریافت قسمت‌ها: ${e.message}"
                                    } finally {
                                        loading = false
                                    }
                                }
                            }
                    ) {
                        AsyncImage(
                            model = anime.poster,
                            contentDescription = anime.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(210.dp)
                        )
                        Text(
                            text = anime.title,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DetailScreen(detail: AnimeDetail, onBack: () -> Unit, onPlayEpisode: (EpisodeItem) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = detail.title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = detail.poster,
                contentDescription = detail.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(120.dp).height(175.dp).clip(RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = detail.description.ifBlank { "برای پخش، یکی از قسمت‌های زیر را انتخاب کنید." },
                color = Color(0xFFB0B7C3),
                fontSize = 13.sp,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text("قسمت‌ها (${detail.episodes.size})", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(8.dp))

        detail.episodes.forEach { ep ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardDark)
                    .clickable { onPlayEpisode(ep) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("قسمت ${ep.number}", color = Color.White, fontWeight = FontWeight.SemiBold)
                    if (ep.title.isNotBlank()) {
                        Text(ep.title, color = Color(0xFF9AA3B2), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = AccentCyan)
            }
        }
    }
}
