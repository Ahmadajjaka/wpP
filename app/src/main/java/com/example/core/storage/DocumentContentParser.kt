package com.example.core.storage

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

data class OfficeDocumentPreview(
    val title: String,
    val format: String,
    val sections: List<String>
)

data class ApkMetadataReport(
    val appLabel: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val entryCount: Int
)

object DocumentContentParser {

    fun parseOfficeOrOdf(file: File, detectedExt: String): OfficeDocumentPreview {
        val sections = mutableListOf<String>()
        runCatching {
            ZipFile(file).use { zip ->
                when (detectedExt.lowercase()) {
                    "docx" -> {
                        zip.getEntry("word/document.xml")?.let { entry ->
                            zip.getInputStream(entry).use { stream ->
                                sections.addAll(extractXmlTextByTag(stream, setOf("p", "t"), paragraphTag = "p"))
                            }
                        }
                    }
                    "xlsx" -> {
                        val sharedStrings = zip.getEntry("xl/sharedStrings.xml")?.let { e ->
                            zip.getInputStream(e).use { parseSharedStrings(it) }
                        }.orEmpty()
                        val sheetEntries = zip.entries().toList()
                            .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                            .sortedBy { it.name }
                        for (sheet in sheetEntries) {
                            sections.add("--- ${sheet.name.substringAfterLast('/')} ---")
                            zip.getInputStream(sheet).use { stream ->
                                sections.addAll(parseXlsxSheetRows(stream, sharedStrings))
                            }
                        }
                    }
                    "pptx" -> {
                        val slides = zip.entries().toList()
                            .filter { it.name.startsWith("ppt/slides/slide") && it.name.endsWith(".xml") }
                            .sortedBy { it.name }
                        for ((idx, slide) in slides.withIndex()) {
                            val slideLines = zip.getInputStream(slide).use {
                                extractXmlTextByTag(it, setOf("p", "t"), paragraphTag = "p")
                            }
                            if (slideLines.isNotEmpty()) {
                                sections.add("Slide ${idx + 1}:")
                                sections.addAll(slideLines)
                            }
                        }
                    }
                    "odt", "ods", "odp" -> {
                        zip.getEntry("content.xml")?.let { entry ->
                            zip.getInputStream(entry).use { stream ->
                                sections.addAll(extractXmlTextByTag(stream, setOf("p", "h"), paragraphTag = "p", collectAllNestedText = true))
                            }
                        }
                    }
                }
            }
        }
        return OfficeDocumentPreview(
            title = file.name,
            format = detectedExt.uppercase(),
            sections = sections.ifEmpty { listOf("No readable text nodes found inside ${file.name}.") }
        )
    }

    fun parseRtfPlainText(file: File): String {
        val raw = file.readText(StandardCharsets.UTF_8)
        return raw
            .replace(Regex("""\\par\b"""), "\n")
            .replace(Regex("""\\tab\b"""), "\t")
            .replace(Regex("""\\'([0-9a-fA-F]{2})""")) { match ->
                val code = match.groupValues[1].toInt(16)
                code.toChar().toString()
            }
            .replace(Regex("""\\[a-zA-Z]+-?\d* ?"""), "")
            .replace("{", "")
            .replace("}", "")
            .trim()
    }

    fun inspectApk(context: Context, apkFile: File): ApkMetadataReport? {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: return null

        pkgInfo.applicationInfo?.apply {
            sourceDir = apkFile.absolutePath
            publicSourceDir = apkFile.absolutePath
        }
        val label = pkgInfo.applicationInfo?.loadLabel(pm)?.toString() ?: apkFile.nameWithoutExtension
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val entryCount = runCatching { ZipFile(apkFile).use { it.size() } }.getOrDefault(0)
        return ApkMetadataReport(
            appLabel = label,
            packageName = pkgInfo.packageName ?: "unknown",
            versionName = pkgInfo.versionName ?: "1.0",
            versionCode = versionCode,
            minSdk = pkgInfo.applicationInfo?.minSdkVersion ?: 0,
            targetSdk = pkgInfo.applicationInfo?.targetSdkVersion ?: 0,
            permissions = pkgInfo.requestedPermissions?.toList().orEmpty(),
            entryCount = entryCount
        )
    }

    fun readHexDump(file: File, maxBytes: Int = 8192): String {
        val bytes = file.inputStream().use { input ->
            val buf = ByteArray(maxBytes)
            val n = input.read(buf)
            if (n > 0) buf.copyOf(n) else ByteArray(0)
        }
        val sb = StringBuilder()
        var offset = 0
        while (offset < bytes.size) {
            val lineEnd = (offset + 16).coerceAtMost(bytes.size)
            sb.append("%08X  ".format(offset))
            for (i in 0 until 16) {
                if (offset + i < lineEnd) {
                    sb.append("%02X ".format(bytes[offset + i]))
                } else {
                    sb.append("   ")
                }
                if (i == 7) sb.append(' ')
            }
            sb.append(" |")
            for (i in offset until lineEnd) {
                val c = bytes[i].toInt() and 0xFF
                sb.append(if (c in 0x20..0x7E) c.toChar() else '.')
            }
            sb.append("|\n")
            offset += 16
        }
        return sb.toString()
    }

    private fun extractXmlTextByTag(
        stream: InputStream,
        targetTags: Set<String>,
        paragraphTag: String,
        collectAllNestedText: Boolean = false
    ): List<String> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(stream, "UTF-8")

        val paragraphs = mutableListOf<String>()
        val currentParagraph = StringBuilder()
        var insideTextTag = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    if (collectAllNestedText) {
                        if (name in targetTags) insideTextTag = true
                    } else if (name == "t") {
                        insideTextTag = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideTextTag) {
                        currentParagraph.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name
                    if (!collectAllNestedText && name == "t") insideTextTag = false
                    if (name == paragraphTag || (collectAllNestedText && name in targetTags)) {
                        if (collectAllNestedText) insideTextTag = false
                        val text = currentParagraph.toString().trim()
                        if (text.isNotEmpty()) paragraphs.add(text)
                        currentParagraph.clear()
                    }
                }
            }
            event = parser.next()
        }
        return paragraphs
    }

    private fun parseSharedStrings(stream: InputStream): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(stream, "UTF-8")
        val sb = StringBuilder()
        var inSi = false
        var inT = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") { inSi = true; sb.clear() }
                    if (inSi && parser.name == "t") inT = true
                }
                XmlPullParser.TEXT -> if (inT) sb.append(parser.text)
                XmlPullParser.END_TAG -> {
                    if (parser.name == "t") inT = false
                    if (parser.name == "si") { inSi = false; list.add(sb.toString()) }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseXlsxSheetRows(stream: InputStream, sharedStrings: List<String>): List<String> {
        val rows = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(stream, "UTF-8")
        val currentRow = mutableListOf<String>()
        var cellType: String? = null
        var inValue = false
        val valueBuilder = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && rows.size < 250) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> currentRow.clear()
                        "c" -> cellType = parser.getAttributeValue(null, "t")
                        "v", "t" -> { inValue = true; valueBuilder.clear() }
                    }
                }
                XmlPullParser.TEXT -> if (inValue) valueBuilder.append(parser.text)
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "v", "t" -> {
                            inValue = false
                            val raw = valueBuilder.toString()
                            val resolved = if (cellType == "s") {
                                raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                            } else raw
                            if (resolved.isNotBlank()) currentRow.add(resolved)
                        }
                        "row" -> {
                            if (currentRow.isNotEmpty()) rows.add(currentRow.joinToString("  |  "))
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }
}
