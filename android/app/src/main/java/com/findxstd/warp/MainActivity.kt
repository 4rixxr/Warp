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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.asImageBitmap
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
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

private const val NOTICE = "Di perangkat lain buka Terima lalu Mulai menerima, atau scan QR-nya di halaman Kirim."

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
        prefs.getString("lang", null)?.let { Lang.current = it }
        setContent {
            var theme by remember { mutableStateOf(prefs.getString("theme", "system")!!) }
            var chosen by remember { mutableStateOf(prefs.contains("lang")) }
            val dark = theme == "dark" || (theme == "system" && isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) Dark else Light) {
                App(theme, { theme = it; prefs.edit().putString("theme", it).apply() }, { Lang.current = it; chosen = true; prefs.edit().putString("lang", it).apply() })
                if (!chosen) LanguageDialog { Lang.current = it; chosen = true; prefs.edit().putString("lang", it).apply() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun App(theme: String, setTheme: (String) -> Unit, setLang: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val model: SelectionModel = viewModel()
    val net: NetModel = viewModel()
    LocalView.current.keepScreenOn = net.busy || net.code != null
    LaunchedEffect(net.incoming) { if (net.incoming != null) tab = Tab.Receive }
    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }
    Scaffold(
        topBar = { TopAppBar(title = { Text(if (tab == Tab.Home) "Warp" else tr(tab.title)) }) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(selected = tab == it, onClick = { tab = it }, icon = { Icon(it.icon, null) }, label = { Text(tr(it.title), maxLines = 1) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().padding(horizontal = 16.dp)) {
            when (tab) {
                Tab.Home -> Home(net) { tab = it }
                Tab.Send -> SendScreen(model, net)
                Tab.Receive -> ReceiveScreen(net)
                Tab.History -> Empty(Icons.Outlined.History, "Riwayat kosong", "Transfer yang sudah dilakukan akan tercatat di sini.")
                Tab.Settings -> SettingsScreen(theme, setTheme, setLang)
            }
        }
    }
}

@Composable
private fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier.fillMaxSize()) {
    Column(modifier.padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(tr(title), style = MaterialTheme.typography.titleMedium)
        Text(tr(text), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Home(net: NetModel, go: (Tab) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.logo), null, Modifier.padding(top = 16.dp).size(96.dp))
        Spacer(Modifier.height(12.dp))
        Text(Build.MODEL, style = MaterialTheme.typography.headlineSmall)
        Text(tr("Berbagi file langsung antarperangkat."))
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
            Button({ go(Tab.Send) }, Modifier.weight(1f)) { Text(tr("Kirim")) }
            OutlinedButton({ go(Tab.Receive) }, Modifier.weight(1f)) { Text(tr("Terima")) }
        }
        Spacer(Modifier.height(24.dp))
        Text(tr("Perangkat tersedia"), style = MaterialTheme.typography.titleMedium)
        if (net.discovery.devices.isEmpty()) Empty(Icons.Outlined.Devices, "Belum ada perangkat", NOTICE, Modifier.fillMaxWidth())
        else net.discovery.devices.values.forEach { device ->
            ListItem(modifier = Modifier.clickable { net.selected = device; go(Tab.Send) },
                leadingContent = { Icon(Icons.Outlined.Devices, null) }, headlineContent = { Text(device.name) }, supportingContent = { Text(device.os) })
        }
    }
}

@Composable
private fun SendScreen(model: SelectionModel, net: NetModel) {
    val context = LocalContext.current
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.addFiles(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) model.addFolder(it) }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { model.addFiles(it) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button({ files.launch(arrayOf("*/*")) }, Modifier.weight(1f)) { Text(tr("File")) }
            OutlinedButton({ folder.launch(null) }, Modifier.weight(1f)) { Text(tr("Folder")) }
            OutlinedButton({ media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, Modifier.weight(1f)) { Text(tr("Media")) }
        }
        if (model.loading > 0) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        model.error?.let { message -> TextButton({ model.error = null }) { Text(message) } }
        if (model.items.isEmpty()) Empty(Icons.Outlined.NoteAdd, "Belum ada file", "Pilih file, folder, foto, atau video.", Modifier.fillMaxWidth().weight(1f))
        else {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val total = model.items.sumOf { it.size ?: 0L }
                Text("${model.items.sumOf { it.fileCount }} file · ${Formatter.formatFileSize(context, total)}")
                TextButton({ model.items.clear() }) { Text(tr("Hapus semua")) }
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
            var address by rememberSaveable { mutableStateOf("") }
            var code by rememberSaveable { mutableStateOf("") }
            LaunchedEffect(net.selected) { net.selected?.let { net.addTarget(it.name, it.address); net.selected = null } }
            val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
                result.contents?.let { text -> net.scanned(text)?.let { net.addTarget(it.address.substringBefore(','), it.address, it.code) } }
            }
            Text(tr("Perangkat tujuan"), style = MaterialTheme.typography.titleMedium)
            net.targets.toList().forEach { target ->
                val state = net.states[target.id]
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(target.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton({ net.benchmark(target) }, enabled = !net.busy && target.code.isNotBlank()) { Text(tr("Uji kecepatan")) }
                        IconButton({ net.removeTarget(target.id) }, enabled = !net.busy) { Icon(Icons.Outlined.Close, tr("Hapus")) }
                    }
                    OutlinedTextField(target.code, { net.setCode(target.id, it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Kode pairing")) })
                    if (state != null && state.total > 0 && state.message == null) {
                        LinearProgressIndicator({ state.done.toFloat() / state.total }, Modifier.fillMaxWidth().padding(top = 4.dp))
                        Text("${Formatter.formatFileSize(context, state.done)} / ${Formatter.formatFileSize(context, state.total)} · ${Formatter.formatFileSize(context, state.speed)}/${tr("dtk")}", style = MaterialTheme.typography.bodySmall)
                    }
                    state?.message?.let { Text(tr(it), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                AssistChip({ scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false).setPrompt(tr("Arahkan ke QR di layar penerima"))) }, { Text(tr("Scan QR")) })
                net.discovery.devices.values.forEach { device -> AssistChip({ net.addTarget(device.name, device.address) }, { Text(device.name) }) }
            }
            OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Alamat IP penerima")) })
            OutlinedTextField(code, { code = it.uppercase() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Kode pairing")) })
            OutlinedButton({ net.addTarget(address.trim(), address.trim(), code); address = ""; code = "" }, Modifier.fillMaxWidth(), enabled = address.isNotBlank()) { Text(tr("Tambah tujuan")) }
            Text(tr("Hingga 8 perangkat sekaligus. Tiap perangkat butuh kodenya sendiri."), style = MaterialTheme.typography.bodySmall)
            val ready = net.targets.filter { it.code.isNotBlank() }
            Button({ net.sendMany(ready, model.items.toList()) }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                enabled = !net.busy && model.loading == 0 && ready.isNotEmpty()) { Text("${tr("Kirim ke")} ${ready.size} ${tr("perangkat")}") }
            net.benchmarkResult?.let { Text("${tr("Hasil uji kecepatan")}: $it", color = MaterialTheme.colorScheme.primary) }
            Text(tr("Penerima akan diminta menyetujui file uji 32 MiB bernama warp-benchmark.bin."), style = MaterialTheme.typography.bodySmall)
            Status(net)
        }
    }
}

@Composable
private fun Status(net: NetModel) {
    val context = LocalContext.current
    if (net.busy) {
        if (net.total > 0) LinearProgressIndicator({ net.done.toFloat() / net.total }, Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(if (net.done > 0) "${Formatter.formatFileSize(context, net.done)} / ${Formatter.formatFileSize(context, net.total)} · ${Formatter.formatFileSize(context, net.speed)}/${tr("dtk")}" else tr("Menunggu..."),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton({ net.cancel() }) { Text(tr("Batalkan")) }
        }
    }
    net.message?.let { Text(tr(it), Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun ReceiveScreen(net: NetModel) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val code = net.code
        if (code == null) {
            Text(tr("Penerima membuat kode baru setiap kali mulai. Biarkan aplikasi tetap terbuka."))
            Button({ net.startReceiving() }, Modifier.fillMaxWidth()) { Text(tr("Mulai menerima")) }
        } else {
            Text(tr("Scan QR ini dari perangkat pengirim, atau ketik kodenya:"))
            net.link?.let { text ->
                val qr = remember(text) { qrBitmap(text).asImageBitmap() }
                Image(qr, "QR pairing", Modifier.size(240.dp).align(Alignment.CenterHorizontally))
            }
            SelectionContainer { Text(code, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace) }
            Text(tr("Alamat perangkat ini"), style = MaterialTheme.typography.titleMedium)
            if (net.addresses.isEmpty()) Text(tr("Tidak ada jaringan. Sambungkan Wi-Fi atau aktifkan USB tethering."))
            else SelectionContainer { Text(net.addresses.joinToString("\n")) }
            TextButton({ net.refreshAddresses() }) { Text(tr("Segarkan alamat")) }
            OutlinedButton({ net.stopReceiving() }, Modifier.fillMaxWidth()) { Text(tr("Berhenti menerima")) }
        }
        Status(net)
    }
    net.incoming?.let { request ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("${tr("Terima file?")} (${request.entries.size})") },
            text = { Text("${tr("Dari")} ${request.from}, ${Formatter.formatFileSize(context, request.entries.sumOf { it.size })}\n" + request.entries.take(6).joinToString("\n") { it.path }) },
            confirmButton = { TextButton({ net.answer(true) }) { Text(tr("Terima")) } },
            dismissButton = { TextButton({ net.answer(false) }) { Text(tr("Tolak")) } },
        )
    }
}

@Composable
private fun SettingsScreen(theme: String, setTheme: (String) -> Unit, setLang: (String) -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Tampilan"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "Sistem", "light" to "Terang", "dark" to "Gelap").forEach { (value, label) ->
                FilterChip(selected = theme == value, onClick = { setTheme(value) }, label = { Text(tr(label)) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(tr("Bahasa"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Lang.options.forEach { (code, label) -> FilterChip(selected = Lang.current == code, onClick = { setLang(code) }, label = { Text(label) }) }
        }
        Spacer(Modifier.height(12.dp))
        Text(tr("Mesin transfer"), style = MaterialTheme.typography.titleMedium)
        Text(tr("Ukuran potongan menyesuaikan jaringan. Transfer terputus dilanjutkan dari bagian terakhir. Setiap file diperiksa SHA-256 sebelum dianggap diterima."), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        Text(tr("Tentang"), style = MaterialTheme.typography.titleMedium)
        Text("Warp $version\nDeveloper: Findxstd")
    }
}

/** Muncul sekali saat pertama dipasang; pilihan disimpan dan bisa diubah di Pengaturan. */
@Composable
private fun LanguageDialog(pick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Pilih bahasa Anda / Choose your language") },
        text = { Text("Bisa diubah nanti di Pengaturan. / You can change it later in Settings.") },
        confirmButton = { Column { Lang.options.forEach { (code, label) -> TextButton({ pick(code) }) { Text(label) } } } },
    )
}
