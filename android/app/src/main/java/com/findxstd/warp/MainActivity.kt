package com.findxstd.warp

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel

private const val NOTICE = "Jaringan belum diaktifkan di versi pengembangan ini. Enkripsi dan pairing harus selesai lebih dulu."

private val Light = lightColorScheme(primary = Color(0xFF0B7C6D), onPrimary = Color.White, secondaryContainer = Color(0xFFCDF3E6),
    onSecondaryContainer = Color(0xFF0B1F24), background = Color(0xFFF4F8F7), surface = Color(0xFFF4F8F7), surfaceContainer = Color.White, onSurface = Color(0xFF0B1F24))
private val Dark = darkColorScheme(primary = Color(0xFF7CF7C4), onPrimary = Color(0xFF04161C), secondaryContainer = Color(0xFF0E3B43),
    onSecondaryContainer = Color(0xFFE8F7F3), background = Color(0xFF04161C), surface = Color(0xFF04161C), surfaceContainer = Color(0xFF0A232B), onSurface = Color(0xFFE8F7F3))

private enum class Tab(val title: String, val icon: ImageVector) {
    Home("Beranda", Icons.Outlined.Home), Send("Kirim", Icons.AutoMirrored.Outlined.Send),
    Receive("Terima", Icons.Outlined.Download), History("Riwayat", Icons.Outlined.History), Settings("Pengaturan", Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("warp", Context.MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(prefs.getString("theme", "system")!!) }
            val dark = theme == "dark" || (theme == "system" && isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) Dark else Light) {
                App(theme) { theme = it; prefs.edit().putString("theme", it).apply() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(theme: String, setTheme: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val model: SelectionModel = viewModel()
    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }
    Scaffold(
        topBar = { TopAppBar(title = { Text(if (tab == Tab.Home) "Warp" else tab.title) }) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(selected = tab == it, onClick = { tab = it }, icon = { Icon(it.icon, null) }, label = { Text(it.title, maxLines = 1) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            when (tab) {
                Tab.Home -> Home { tab = it }
                Tab.Send -> SendScreen(model)
                Tab.Receive -> Empty(Icons.Outlined.Download, "Penerimaan belum tersedia", NOTICE)
                Tab.History -> Empty(Icons.Outlined.History, "Riwayat kosong", "Transfer yang sudah dilakukan akan tercatat di sini.")
                Tab.Settings -> SettingsScreen(theme, setTheme)
            }
        }
    }
}

@Composable
private fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier.fillMaxSize()) {
    Column(modifier.padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Home(go: (Tab) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.logo), null, Modifier.padding(top = 16.dp).size(96.dp))
        Spacer(Modifier.height(12.dp))
        Text(Build.MODEL, style = MaterialTheme.typography.headlineSmall)
        Text("Berbagi file langsung antarperangkat.")
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
            Button({ go(Tab.Send) }, Modifier.weight(1f)) { Text("Kirim") }
            OutlinedButton({ go(Tab.Receive) }, Modifier.weight(1f)) { Text("Terima") }
        }
        Empty(Icons.Outlined.Devices, "Belum ada perangkat", NOTICE, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SendScreen(model: SelectionModel) {
    val context = LocalContext.current
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.addFiles(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) model.addFolder(it) }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { model.addFiles(it) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button({ files.launch(arrayOf("*/*")) }, Modifier.weight(1f)) { Text("File") }
            OutlinedButton({ folder.launch(null) }, Modifier.weight(1f)) { Text("Folder") }
            OutlinedButton({ media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, Modifier.weight(1f)) { Text("Media") }
        }
        if (model.loading > 0) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        model.error?.let { message -> TextButton({ model.error = null }) { Text("$message Ketuk untuk menutup.") } }
        if (model.items.isEmpty()) Empty(Icons.Outlined.NoteAdd, "Belum ada file", "Pilih file, folder, foto, atau video.", Modifier.fillMaxWidth().weight(1f))
        else {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val total = model.items.sumOf { it.size ?: 0L }
                Text("${model.items.sumOf { it.fileCount }} file · ${Formatter.formatFileSize(context, total)}")
                TextButton({ model.items.clear() }) { Text("Hapus semua") }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(model.items, key = { it.uri.toString() }) { item ->
                    ListItem(
                        modifier = Modifier.clickable(enabled = !item.isFolder) {
                            val view = Intent(Intent.ACTION_VIEW)
                                .setDataAndType(item.uri, context.contentResolver.getType(item.uri) ?: "*/*")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { context.startActivity(view) }.onFailure { model.error = "Tidak ada aplikasi untuk pratinjau." }
                        },
                        leadingContent = { Icon(if (item.isFolder) Icons.Outlined.Folder else Icons.Outlined.Description, null) },
                        headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(item.size?.let { Formatter.formatFileSize(context, it) } ?: "Ukuran tidak diketahui") },
                        trailingContent = { IconButton({ model.items.remove(item) }) { Icon(Icons.Outlined.Close, "Hapus ${item.name}") } },
                    )
                }
            }
            Text("Perangkat tujuan: $NOTICE", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsScreen(theme: String, setTheme: (String) -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tampilan", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "Sistem", "light" to "Terang", "dark" to "Gelap").forEach { (value, label) ->
                FilterChip(selected = theme == value, onClick = { setTheme(value) }, label = { Text(label) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Tentang", style = MaterialTheme.typography.titleMedium)
        Text("Warp $version\nDeveloper: Findxstd")
    }
}
