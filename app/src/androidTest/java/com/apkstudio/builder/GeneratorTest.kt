package com.apkstudio.builder

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import com.android.apksig.ApkVerifier
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile

class GeneratorTest {
    @Test
    fun testGenerateSignedAppFromProject() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val config = AppConfig("Zażółć <Test> 🚀", "com.apkstudio.integration", "2.1 Beta", "27")
        val store = ProjectStore(context)
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("nested/index.html"))
                zip.write("<!doctype html><title>APK Studio Test</title><link rel='stylesheet' href='site.css'><h1>APK Studio Test</h1>".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("nested/site.css"))
                zip.write("h1 {color: green}".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val project = store.import("example.zip", zipBytes.inputStream())
        val htmlProject = store.import("single.htm", "<p>HTML</p>".byteInputStream())
        try {
            assertEquals("index.htm", htmlProject.entry)
            assertEquals("<p>HTML</p>", File(htmlProject.site, htmlProject.entry).readText())
            assertEquals("nested/index.html", project.entry)
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.GREEN)
            val sourceIcon = File(project.folder, "input.png")
            sourceIcon.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            store.setIcon(project, Uri.fromFile(sourceIcon))
            val htmlApk = ApkGenerator.generate(context, htmlProject, htmlProject.config)
            try {
                assertTrue(ApkVerifier.Builder(htmlApk).setMinCheckedPlatformVersion(26).build().verify().isVerified)
            } finally {
                htmlApk.delete()
            }
            store.save(project, config)
            val restored = store.list().single { it.id == project.id }
            assertEquals(config, restored.config)
            assertEquals(project.entry, restored.entry)
            val apk = ApkGenerator.generate(context, restored, config)
            try {
                val verification = ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(26).build().verify()
                assertTrue(verification.errors.toString(), verification.isVerified)
                val info = context.packageManager.getPackageArchiveInfo(apk.path, 0)
                    ?: error("Android could not parse generated APK")
                assertEquals(config.packageName, info.packageName)
                assertEquals(config.versionName, info.versionName)
                @Suppress("DEPRECATION")
                assertEquals(27, info.versionCode)
                assertEquals(config.label, info.applicationInfo?.nonLocalizedLabel?.toString())
                ZipFile(apk).use { zip ->
                    assertNotNull(zip.getEntry("assets/site/nested/site.css"))
                    val icon = zip.entries().asSequence().single { it.name.startsWith("res/") && it.name.endsWith(".png") }
                    assertTrue(project.icon.readBytes().contentEquals(zip.getInputStream(icon).use { it.readBytes() }))
                }
                apk.copyTo(File(context.filesDir, "integration.apk"), overwrite = true)
            } finally {
                apk.delete()
            }
        } finally {
            project.folder.deleteRecursively()
            htmlProject.folder.deleteRecursively()
        }
    }
}
