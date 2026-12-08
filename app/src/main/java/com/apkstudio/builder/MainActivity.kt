package com.apkstudio.builder

import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StudioApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioApp() {
    val context = LocalContext.current
    val store = remember(context) { ProjectStore(context) }
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf(emptyList<Project>()) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var packageName by rememberSaveable { mutableStateOf("") }
    var versionName by rememberSaveable { mutableStateOf("") }
    var versionCode by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("") }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var customIcon by rememberSaveable { mutableStateOf(false) }
    val project = projects.firstOrNull { it.id == selectedId }

    fun select(item: Project) {
        selectedId = item.id
        name = item.config.label
        packageName = item.config.packageName
        versionName = item.config.versionName
        versionCode = item.config.versionCode
        customIcon = item.icon.isFile
        preview = false
        tab = 0
    }

    fun runOperation(message: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = message
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Błąd: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(store) { projects = withContext(Dispatchers.IO) { store.list() } }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runOperation("Importowanie projektu…") {
            val imported = withContext(Dispatchers.IO) { store.import(uri) }
            projects = listOf(imported) + projects
            select(imported)
            status = "Projekt zaimportowany."
        }
    }
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && project != null) runOperation("Zapisywanie ikony…") {
            withContext(Dispatchers.IO) { store.setIcon(project, uri) }
            customIcon = true
            status = "Zapisano własną ikonę."
        }
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val file = pendingExport?.let(::File)
        pendingExport = null
        if (file != null) runOperation("Zapisywanie APK…") {
            try {
                if (uri == null) {
                    status = "Anulowano zapis APK."
                } else {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("Nie można otworzyć pliku docelowego.")
                        output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
                    }
                    status = "Podpisany APK zapisany."
                }
            } finally {
                withContext(Dispatchers.IO) { file.delete() }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFB4B5FF), background = Color(0xFF111827), surface = Color(0xFF1E293B)
    )) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("APK Studio") }, navigationIcon = {
                Icon(Icons.Default.Android, null, Modifier.padding(start = 16.dp, end = 12.dp))
            }) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Build, null) }, label = { Text("Utwórz") })
                    NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Folder, null) }, label = { Text("Projekty") })
                    NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Info, null) }, label = { Text("Informacje") })
                }
            }
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (tab) {
                    0 -> {
                        item {
                            Button({ importPicker.launch(arrayOf("*/*")) }, enabled = !busy && pendingExport == null,
                                modifier = Modifier.fillMaxWidth()) { Text("Importuj HTML lub ZIP") }
                        }
                        if (project != null) {
                            item {
                                ElevatedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Konfiguracja aplikacji", style = MaterialTheme.typography.titleLarge)
                                        Text(project.entry, style = MaterialTheme.typography.bodySmall)
                                        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(),
                                            enabled = !busy, label = { Text("Nazwa aplikacji") }, singleLine = true)
                                        OutlinedTextField(packageName, { packageName = it }, Modifier.fillMaxWidth(),
                                            enabled = !busy, label = { Text("Package Name") }, singleLine = true)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(versionName, { versionName = it }, Modifier.weight(1f),
                                                enabled = !busy, label = { Text("Wersja") }, singleLine = true)
                                            OutlinedTextField(versionCode, { versionCode = it }, Modifier.weight(1f),
                                                enabled = !busy, label = { Text("Kod wersji") }, singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                        }
                                        OutlinedButton({ iconPicker.launch(arrayOf("image/*")) }, enabled = !busy) {
                                            Text(if (customIcon) "Zmień ikonę" else "Wybierz ikonę")
                                        }
                                        OutlinedButton({
                                            runOperation("Zapisywanie projektu…") {
                                                val config = AppConfig(name, packageName, versionName, versionCode)
                                                val saved = withContext(Dispatchers.IO) {
                                                    config.validate()
                                                    store.save(project, config)
                                                }
                                                projects = listOf(saved) + projects.filter { it.id != saved.id }
                                                status = "Projekt zapisany."
                                            }
                                        }, enabled = !busy) { Text("Zapisz projekt") }
                                        Button({
                                            runOperation("Generowanie i podpisywanie APK…") {
                                                val config = AppConfig(name, packageName, versionName, versionCode)
                                                val (saved, apk) = withContext(Dispatchers.IO) {
                                                    config.validate()
                                                    val saved = store.save(project, config)
                                                    saved to ApkGenerator.generate(context, saved, config)
                                                }
                                                projects = listOf(saved) + projects.filter { it.id != saved.id }
                                                pendingExport = apk.path
                                                status = "Wybierz miejsce zapisu APK."
                                                exportPicker.launch("${config.packageName}.apk")
                                            }
                                        }, modifier = Modifier.fillMaxWidth(), enabled = !busy && pendingExport == null) {
                                            Text("Generuj APK")
                                        }
                                    }
                                }
                            }
                            item {
                                OutlinedButton({ preview = !preview }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (preview) "Ukryj podgląd" else "Podgląd HTML")
                                }
                            }
                            if (preview) item { key(project.id) { ProjectPreview(project) } }
                        }
                    }
                    1 -> {
                        item { Text("Zapisane projekty", style = MaterialTheme.typography.headlineSmall) }
                        if (projects.isEmpty()) item { Text("Zaimportuj pierwszy projekt w zakładce Utwórz.") }
                        items(projects, key = { it.id }) { item ->
                            ElevatedCard(onClick = { select(item); status = "" }, enabled = !busy,
                                modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(item.config.label, style = MaterialTheme.typography.titleMedium)
                                    Text(item.config.packageName)
                                }
                            }
                        }
                    }
                    else -> item {
                        Text("APK Studio", style = MaterialTheme.typography.headlineSmall)
                        Text("Projekty i podpisywanie APK działają lokalnie. Brak reklam, znaków wodnych i abonamentu.")
                        Spacer(Modifier.height(12.dp))
                        Text("Spakuj HTML, CSS, JavaScript i obrazy do ZIP, jeśli strona korzysta z osobnych plików. Wygenerowane aplikacje używają lokalnych zasobów.")
                        Spacer(Modifier.height(12.dp))
                        Text("APK Studio zachowuje klucz podpisu na tym urządzeniu. Usunięcie danych aplikacji usuwa klucz używany do aktualizacji wygenerowanych APK.")
                    }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (status.isNotBlank()) item { Text(status, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun ProjectPreview(project: Project) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(440.dp),
        factory = { context ->
            val assets = WebViewAssetLoader.Builder().addPathHandler(
                "/", WebViewAssetLoader.InternalStoragePathHandler(context, project.site)
            ).build()
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.url.scheme != "https" || request.url.host != WebViewAssetLoader.DEFAULT_DOMAIN
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                        assets.shouldInterceptRequest(request.url)
                            ?: WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null, null)
                }
                val path = project.entry.split('/').joinToString("/") { Uri.encode(it) }
                loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/$path")
            }
        },
        onRelease = WebView::destroy
    )
}
