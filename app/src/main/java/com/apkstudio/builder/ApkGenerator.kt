package com.apkstudio.builder

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class AppConfig(
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: String
) {
    fun validate(): Int {
        require(label.isNotBlank() && label.length <= 100) { "Podaj nazwę aplikacji (do 100 znaków)." }
        require(packageName.length <= 220 && packageName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) {
            "Podaj prawidłowy Package Name, np. com.example.myapp."
        }
        require(packageName != "com.apkstudio.builder") { "Ten Package Name należy do APK Studio." }
        require(versionName.isNotBlank() && versionName.length <= 50) { "Podaj nazwę wersji (do 50 znaków)." }
        return requireNotNull(versionCode.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }) {
            "Version Code musi być dodatnią liczbą do 2 100 000 000."
        }
    }
}

internal object ApkGenerator {
    @Synchronized
    fun generate(context: Context, project: Project, config: AppConfig): File {
        val versionCode = config.validate()
        val unsigned = File.createTempFile("unsigned-", ".apk", context.cacheDir)
        val signed = File.createTempFile("signed-", ".apk", context.cacheDir)
        try {
            packageRuntime(context, project, config, versionCode, unsigned)
            val key = signingKey()
            val signer = ApkSigner.SignerConfig.Builder("APK Studio", key.privateKey,
                listOf(key.certificate as X509Certificate)).build()
            ApkSigner.Builder(listOf(signer))
                .setInputApk(unsigned).setOutputApk(signed).setMinSdkVersion(26)
                .setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true)
                .build().sign()
            return signed
        } catch (e: Exception) {
            signed.delete()
            throw e
        } finally {
            unsigned.delete()
        }
    }

    private fun packageRuntime(context: Context, project: Project, config: AppConfig, versionCode: Int, output: File) {
        ZipOutputStream(output.outputStream().buffered()).use { apk ->
            ZipInputStream(context.assets.open("runtime.apk")).use { runtime ->
                var iconReplaced = false
                while (true) {
                    val entry = runtime.nextEntry ?: break
                    when {
                        entry.name == "AndroidManifest.xml" -> apk.writeEntry(entry.name,
                            BinaryManifest.configure(runtime.readBytes(), config, versionCode))
                        entry.name == "resources.arsc" -> apk.writeResourceTable(runtime.readBytes(), output)
                        entry.name.startsWith("res/") && entry.name.endsWith(".png") && project.icon.isFile -> {
                            check(!iconReplaced) { "Szablon zawiera więcej niż jedną ikonę PNG." }
                            apk.writeEntry(entry.name, project.icon.readBytes())
                            iconReplaced = true
                        }
                        !entry.isDirectory && !entry.name.startsWith("META-INF/") -> {
                            apk.putNextEntry(ZipEntry(entry.name))
                            runtime.copyTo(apk)
                            apk.closeEntry()
                        }
                    }
                }
                check(!project.icon.isFile || iconReplaced) { "Brak ikony w szablonie APK." }
            }
            apk.writeEntry("assets/start-url", project.entry.split('/').joinToString("/") { Uri.encode(it) }.toByteArray())
            project.site.walkTopDown().filter(File::isFile).forEach { file ->
                apk.putNextEntry(ZipEntry("assets/site/" + file.relativeTo(project.site).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(apk) }
                apk.closeEntry()
            }
        }
    }

    private fun ZipOutputStream.writeEntry(name: String, data: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(data)
        closeEntry()
    }

    private fun ZipOutputStream.writeResourceTable(bytes: ByteArray, file: File) {
        flush()
        val entry = ZipEntry("resources.arsc")
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.crc = java.util.zip.CRC32().apply { update(bytes) }.value
        val dataOffset = file.length() + 30 + entry.name.length + 4
        val padding = ((4 - dataOffset % 4) % 4).toInt()
        entry.extra = byteArrayOf(0x35, 0xD9.toByte(), padding.toByte(), 0) + ByteArray(padding)
        putNextEntry(entry)
        write(bytes)
        closeEntry()
    }

    private fun signingKey(): KeyStore.PrivateKeyEntry {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "apk-studio-project-signing"
        if (!store.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .build())
                generateKeyPair()
            }
        }
        return store.getEntry(alias, null) as KeyStore.PrivateKeyEntry
    }
}

internal object BinaryManifest {
    fun configure(raw: ByteArray, config: AppConfig, versionCode: Int): ByteArray {
        val xml = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val poolStart = xml.getShort(2).toInt()
        check(xml.getShort(poolStart).toInt() == 1)
        val poolSize = xml.getInt(poolStart + 4)
        val headerSize = xml.getShort(poolStart + 2).toInt()
        val count = xml.getInt(poolStart + 8)
        check(xml.getInt(poolStart + 12) == 0) { "Nieobsługiwana pula napisów w szablonie." }
        val utf8 = xml.getInt(poolStart + 16) and 0x100 != 0
        val stringsStart = xml.getInt(poolStart + 20)
        val start = poolStart + stringsStart
        val strings = ByteArrayOutputStream()
        strings.write(raw, start, poolSize - stringsStart)
        val replacements = mapOf(
            "com.apkstudio.placeholder" to config.packageName,
            "APK_STUDIO_LABEL_PLACEHOLDER" to config.label,
            "APK_STUDIO_VERSION_PLACEHOLDER" to config.versionName
        )
        val found = mutableSetOf<String>()
        repeat(count) { index ->
            val slot = poolStart + headerSize + 4 * index
            val offset = start + xml.getInt(slot)
            val value = readString(raw, offset, utf8)
            replacements[value]?.let { replacement ->
                found += value
                xml.putInt(slot, strings.size())
                writeString(strings, replacement, utf8)
            }
        }
        check(found == replacements.keys) { "Szablon manifestu nie zawiera wymaganych pól." }
        xml.putInt(poolStart + 16, xml.getInt(poolStart + 16) and 1.inv())
        var chunk = poolStart + poolSize
        var versionFound = false
        while (chunk < raw.size) {
            val size = xml.getInt(chunk + 4)
            check(size >= 8 && size <= raw.size - chunk)
            if (xml.getShort(chunk).toInt() == 0x102) {
                val extension = chunk + xml.getShort(chunk + 2)
                val attributeStart = extension + xml.getShort(extension + 8)
                val attributeSize = xml.getShort(extension + 10).toInt()
                val attributeCount = xml.getShort(extension + 12).toInt()
                repeat(attributeCount) { index ->
                    val attr = attributeStart + index * attributeSize
                    if (xml.getInt(attr + 16) == 123456789) {
                        xml.putInt(attr + 8, -1)
                        xml.putInt(attr + 16, versionCode)
                        versionFound = true
                    }
                }
            }
            chunk += size
        }
        check(versionFound) { "Brak Version Code w szablonie." }
        while (strings.size() % 4 != 0) strings.write(0)
        val newPoolSize = stringsStart + strings.size()
        xml.putInt(poolStart + 4, newPoolSize)
        xml.putInt(4, raw.size - poolSize + newPoolSize)
        return ByteArrayOutputStream().apply {
            write(raw, 0, start)
            strings.writeTo(this)
            write(raw, poolStart + poolSize, raw.size - poolStart - poolSize)
        }.toByteArray()
    }

    private fun readString(bytes: ByteArray, offset: Int, utf8: Boolean): String {
        if (!utf8) {
            val first = shortAt(bytes, offset)
            val extended = first and 0x8000 != 0
            val length = if (extended) ((first and 0x7fff) shl 16) or shortAt(bytes, offset + 2) else first
            return String(bytes, offset + if (extended) 4 else 2, length * 2, Charsets.UTF_16LE)
        }
        val cursor = offset + if (bytes[offset].toInt() and 0x80 != 0) 2 else 1
        val first = bytes[cursor].toInt() and 0xff
        val extended = first and 0x80 != 0
        val length = if (extended) ((first and 0x7f) shl 8) or (bytes[cursor + 1].toInt() and 0xff) else first
        return String(bytes, cursor + if (extended) 2 else 1, length, Charsets.UTF_8)
    }

    private fun shortAt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun writeString(out: ByteArrayOutputStream, value: String, utf8: Boolean) {
        if (utf8) {
            val encoded = value.toByteArray(Charsets.UTF_8)
            writeLength(out, value.length)
            writeLength(out, encoded.size)
            out.write(encoded)
            out.write(0)
        } else {
            out.write(value.length and 0xff)
            out.write(value.length shr 8)
            out.write(value.toByteArray(Charsets.UTF_16LE))
            out.write(0)
            out.write(0)
        }
    }

    private fun writeLength(out: ByteArrayOutputStream, length: Int) {
        if (length >= 128) out.write((length shr 8) or 0x80)
        out.write(length and 0xff)
    }
}
