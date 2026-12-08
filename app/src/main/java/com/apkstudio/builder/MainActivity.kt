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
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Visibility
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

    MaterialTheme(colorScheme = StudioColors) {
        Scaffold(
            containerColor = StudioColors.background,
            topBar = {
                TopAppBar(
                    title = { Text("APK Studio", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        Surface(
                            modifier = Modifier.padding(start = 20.dp, end = 12.dp).size(38.dp),
                            shape = RoundedCornerShape(13.dp),
                            color = StudioColors.primary
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Android, null, tint = StudioColors.onPrimary,
                                    modifier = Modifier.size(22.dp))
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioColors.background)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = StudioColors.surface, tonalElevation = 0.dp) {
                    NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Build, null) }, label = { Text("Utwórz") })
                    NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Folder, null) }, label = { Text("Projekty") })
                    NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Info, null) }, label = { Text("Informacje") })
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.widthIn(max = 660.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (tab) {
                        0 -> {
                            item {
                                ImportPanel(
                                    hasProject = project != null,
                                    enabled = !busy && pendingExport == null,
                                    onImport = { importPicker.launch(arrayOf("*/*")) }
                                )
                            }
                            if (project != null) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(26.dp),
                                        border = BorderStroke(1.dp, StudioColors.outlineVariant)
                                    ) {
                                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text("Konfiguracja APK", style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.SemiBold)
                                            Row(verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Icon(Icons.Default.Description, null, tint = StudioColors.primary,
                                                    modifier = Modifier.size(18.dp))
                                                Text(project.entry, style = MaterialTheme.typography.bodyMedium,
                                                    color = StudioColors.onSurfaceVariant)
                                            }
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
                                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                                shape = RoundedCornerShape(16.dp), enabled = !busy && pendingExport == null) {
                                                Icon(Icons.Default.Build, null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(10.dp))
                                                Text("Generuj APK", fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                                item {
                                    OutlinedButton({ preview = !preview }, modifier = Modifier.fillMaxWidth()) {
                                        Icon(Icons.Default.Visibility, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (preview) "Ukryj podgląd" else "Podgląd HTML")
                                    }
                                }
                                if (preview) item {
                                    Box(Modifier.clip(RoundedCornerShape(22.dp))) {
                                        key(project.id) { ProjectPreview(project) }
                                    }
                                }
                            }
                        }
                        1 -> {
                            item { ScreenTitle("Zapisane projekty") }
                            if (projects.isEmpty()) item {
                                StudioCard(Icons.Default.Folder, "Brak projektów", "Importuj pierwszy plik HTML lub ZIP.") {
                                    TextButton(onClick = { tab = 0 }) { Text("Przejdź do importu") }
                                }
                            }
                            items(projects, key = { it.id }) { item ->
                                Surface(onClick = { select(item); status = "" }, enabled = !busy,
                                    shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth(),
                                    border = BorderStroke(1.dp, StudioColors.outlineVariant)) {
                                    Row(
                                        Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        StudioIcon(Icons.Default.Folder)
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(item.config.label, style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold)
                                            Text(item.config.packageName, style = MaterialTheme.typography.bodySmall,
                                                color = StudioColors.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            item { ScreenTitle("Informacje") }
                            item {
                                StudioCard(Icons.Default.Android, "Praca lokalna",
                                    "Importowanie, zapisywanie i podpisywanie działa na urządzeniu. Bez reklam, znaków wodnych i abonamentu.")
                            }
                            item {
                                StudioCard(Icons.Default.Description, "Pliki projektu",
                                    "Jeśli strona korzysta z osobnych plików CSS, JavaScript lub obrazów, umieść je razem z HTML w jednym ZIP-ie.")
                            }
                            item {
                                StudioCard(Icons.Default.Info, "Klucz podpisu",
                                    "APK Studio przechowuje klucz na tym urządzeniu. Usunięcie danych aplikacji usuwa klucz używany do aktualizowania wygenerowanych APK.")
                            }
                        }
                    }
                    if (busy || status.isNotBlank()) item {
                        Surface(
                            color = StudioColors.secondaryContainer, shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium,
                                    color = StudioColors.onSecondaryContainer)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val StudioColors = lightColorScheme(
    primary = Color(0xFF2456A9), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEAFF), onPrimaryContainer = Color(0xFF102E56),
    secondaryContainer = Color(0xFFE5EDFA), onSecondaryContainer = Color(0xFF243B60),
    background = Color(0xFFF2F7FC), onBackground = Color(0xFF122644),
    surface = Color.White, onSurface = Color(0xFF122644),
    surfaceVariant = Color(0xFFE9F0F9), onSurfaceVariant = Color(0xFF495C75),
    outline = Color(0xFF74859A), outlineVariant = Color(0xFFD7E3F1)
)

@Composable
private fun ImportPanel(hasProject: Boolean, enabled: Boolean, onImport: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxWidth().clip(shape).background(
            Brush.linearGradient(listOf(Color(0xFFE9F5FF), Color(0xFFE2EAFF), Color(0xFFF6F4FF)))
        )
    ) {
        Icon(
            Icons.Default.CloudUpload, null,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp).size(110.dp),
            tint = Color.White.copy(alpha = 0.68f)
        )
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioIcon(Icons.Default.CloudUpload)
            if (!hasProject) {
                Text("Utwórz aplikację\nz HTML", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, lineHeight = 34.sp)
                Text("Importuj stronę lub ZIP z plikami projektu.",
                    style = MaterialTheme.typography.bodyMedium, color = StudioColors.onSurfaceVariant)
            }
            Button(
                onClick = onImport, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(if (hasProject) "Importuj kolejny projekt" else "Importuj HTML lub ZIP",
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ScreenTitle(title: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun StudioIcon(image: androidx.compose.ui.graphics.vector.ImageVector) {
    Surface(Modifier.size(44.dp), shape = RoundedCornerShape(14.dp), color = StudioColors.primaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Icon(image, null, tint = StudioColors.primary, modifier = Modifier.size(23.dp))
        }
    }
}

@Composable
private fun StudioCard(
    image: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    action: @Composable (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, StudioColors.outlineVariant)
    ) {
        Row(
            Modifier.padding(18.dp), verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StudioIcon(image)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = StudioColors.onSurfaceVariant)
                action?.invoke()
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
