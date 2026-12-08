package com.apkstudio.builder

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

internal data class Project(val folder: File, val entry: String, val config: AppConfig) {
    val site get() = File(folder, "site")
    val icon get() = File(folder, "icon.png")
    val id get() = folder.name
}

internal class ProjectStore(private val context: Context) {
    private val root = File(context.filesDir, "projects")
    private val resolver get() = context.contentResolver

    fun list(): List<Project> = root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
        .sortedByDescending { File(it, "project.json").lastModified() }
        .mapNotNull { folder ->
            runCatching {
                val json = JSONObject(AtomicFile(File(folder, "project.json")).readFully().decodeToString())
                Project(folder, json.getString("entry"), AppConfig(json.getString("name"),
                    json.getString("package"), json.getString("version"), json.getString("code")))
            }.getOrNull()
        }

    fun save(project: Project, config: AppConfig): Project {
        val file = AtomicFile(File(project.folder, "project.json"))
        val json = JSONObject().put("entry", project.entry).put("name", config.label)
            .put("package", config.packageName).put("version", config.versionName).put("code", config.versionCode)
        val output = file.startWrite()
        try {
            output.write(json.toString().encodeToByteArray())
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        return project.copy(config = config)
    }

    fun import(uri: Uri): Project {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: error("Nie można odczytać nazwy pliku.")
        return open(uri).use { import(name, it) }
    }

    fun import(name: String, input: InputStream): Project {
        val extension = name.substringAfterLast('.', "").lowercase()
        require(extension in setOf("html", "htm", "zip")) { "Wybierz plik HTML, HTM lub ZIP." }
        val id = UUID.randomUUID().toString()
        val pending = File(root, ".$id")
        val site = File(pending, "site")
        check(site.mkdirs()) { "Nie można utworzyć katalogu projektu." }
        try {
            val entry = if (extension == "zip") extract(input, site) else {
                val html = "index.$extension"
                copyLimited(input, File(site, html), MAX_BYTES)
                html
            }
            val label = name.substringBeforeLast('.').take(100).ifBlank { "Moja aplikacja" }
            val config = AppConfig(label, "com.apkstudio.project.p" + id.replace("-", ""), "1.0", "1")
            save(Project(pending, entry, config), config)
            val folder = File(root, id)
            check(pending.renameTo(folder)) { "Nie można zapisać projektu." }
            return Project(folder, entry, config)
        } finally {
            pending.deleteRecursively()
        }
    }

    fun setIcon(project: Project, uri: Uri) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        require(largest in 1..16000) { "Wybierz obsługiwany obraz do 16 000 pikseli." }
        val options = BitmapFactory.Options().apply {
            while (largest / inSampleSize.coerceAtLeast(1) > 512) {
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
            }
        }
        val bitmap = open(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Nie można odczytać obrazu.")
        val ratio = 192f / maxOf(bitmap.width, bitmap.height)
        val resized = Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1), true)
        val icon = AtomicFile(project.icon)
        val output = icon.startWrite()
        try {
            check(resized.compress(Bitmap.CompressFormat.PNG, 100, output))
            icon.finishWrite(output)
        } catch (e: Exception) {
            icon.failWrite(output)
            throw e
        } finally {
            if (resized !== bitmap) resized.recycle()
            bitmap.recycle()
        }
    }

    private fun extract(input: InputStream, site: File): String {
        var remaining = MAX_BYTES
        var entries = 0
        val html = mutableListOf<String>()
        val paths = mutableSetOf<String>()
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= 10000) { "ZIP zawiera za dużo plików." }
                val path = entry.name.trimEnd('/')
                val parts = path.split('/')
                require(path.length <= 512 && '\\' !in path && parts.none { it.isEmpty() || it == "." || it == ".." }) {
                    "Nieprawidłowa ścieżka w ZIP."
                }
                if (parts.first() == "__MACOSX" || parts.last() == ".DS_Store") {
                    remaining -= copyLimited(zip, null, remaining)
                    continue
                }
                require(paths.add(path)) { "ZIP zawiera powtórzoną ścieżkę." }
                val target = File(site, path).canonicalFile
                require(target.path.startsWith(site.canonicalPath + File.separator))
                if (entry.isDirectory) {
                    check(target.isDirectory || target.mkdirs())
                    remaining -= copyLimited(zip, null, remaining)
                } else {
                    check(target.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
                    remaining -= copyLimited(zip, target, remaining)
                    if (target.extension.lowercase() in setOf("html", "htm")) html += path
                }
            }
        }
        return html.sortedWith(compareBy<String> { it.substringAfterLast('/').lowercase() !in setOf("index.html", "index.htm") }
            .thenBy { it.count { char -> char == '/' } }.thenBy { it }).firstOrNull()
            ?: error("ZIP nie zawiera pliku HTML.")
    }

    private fun copyLimited(input: InputStream, target: File?, limit: Long): Long {
        val output = target?.outputStream()?.buffered()
        return output.use {
            var total = 0L
            val buffer = ByteArray(16384)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= limit) { "Projekt przekracza limit 64 MB po rozpakowaniu." }
                output?.write(buffer, 0, count)
            }
            total
        }
    }

    private fun open(uri: Uri): InputStream = resolver.openInputStream(uri) ?: error("Nie można otworzyć pliku.")

    private companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
    }
}
