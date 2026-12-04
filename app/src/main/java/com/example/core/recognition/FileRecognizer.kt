package com.example.core.recognition

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

enum class FileCategory {
    ARCHIVE,
    DOCUMENT,
    IMAGE,
    VIDEO,
    AUDIO,
    CODE_TEXT,
    PACKAGE,
    DISK_IMAGE,
    BINARY_UNKNOWN
}

enum class PreviewSupport {
    INTERNAL_PDF,
    INTERNAL_IMAGE,
    INTERNAL_MEDIA,
    INTERNAL_CODE_TEXT,
    INTERNAL_OFFICE_XML,
    INTERNAL_ARCHIVE,
    INTERNAL_APK_INFO,
    INTERNAL_HEX_ONLY,
    EXTERNAL_ONLY
}

data class RecognizedFile(
    val detectedExtension: String,
    val declaredExtension: String,
    val mimeType: String,
    val category: FileCategory,
    val formatLabel: String,
    val previewSupport: PreviewSupport,
    val isArchive: Boolean,
    val isExtensionMismatch: Boolean,
    val magicHexHeader: String
)

object FileRecognizer {

    fun inspectFile(file: File): RecognizedFile {
        val declaredExt = extractDeclaredExtension(file.name)
        if (!file.exists() || !file.canRead() || file.isDirectory) {
            return fallbackUnknown(declaredExt, "")
        }
        val header = readHeaderBytes(file, 8192)
        val isoTag = readBytesAtOffset(file, 0x8001, 5)
        val isoTag2 = readBytesAtOffset(file, 0x8801, 5)
        val isoTag3 = readBytesAtOffset(file, 0x9001, 5)
        val dmgTrailer = if (file.length() >= 512) {
            readBytesAtOffset(file, file.length() - 512, 4)
        } else {
            ByteArray(0)
        }
        val zipEntries = if (startsWith(header, 0x50, 0x4B, 0x03, 0x04) ||
            startsWith(header, 0x50, 0x4B, 0x05, 0x06)
        ) {
            peekZipEntryNames(file.inputStream(), 64)
        } else {
            emptyList()
        }
        return classify(
            fileName = file.name,
            declaredExt = declaredExt,
            header = header,
            isoTag = isoTag,
            isoTag2 = isoTag2,
            isoTag3 = isoTag3,
            dmgTrailer = dmgTrailer,
            zipEntryNames = zipEntries
        )
    }

    fun inspectUri(context: Context, uri: Uri, displayName: String): RecognizedFile {
        val declaredExt = extractDeclaredExtension(displayName)
        val header = context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArray(8192)
            val read = stream.read(buf)
            if (read > 0) buf.copyOf(read) else ByteArray(0)
        } ?: ByteArray(0)

        val zipEntries = if (startsWith(header, 0x50, 0x4B, 0x03, 0x04)) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                peekZipEntryNames(stream, 64)
            } ?: emptyList()
        } else {
            emptyList()
        }

        val mimeHint = context.contentResolver.getType(uri)
        return classify(
            fileName = displayName,
            declaredExt = declaredExt,
            header = header,
            isoTag = ByteArray(0),
            isoTag2 = ByteArray(0),
            isoTag3 = ByteArray(0),
            dmgTrailer = ByteArray(0),
            zipEntryNames = zipEntries,
            systemMimeHint = mimeHint
        )
    }

    fun classify(
        fileName: String,
        declaredExt: String,
        header: ByteArray,
        isoTag: ByteArray = ByteArray(0),
        isoTag2: ByteArray = ByteArray(0),
        isoTag3: ByteArray = ByteArray(0),
        dmgTrailer: ByteArray = ByteArray(0),
        zipEntryNames: List<String> = emptyList(),
        systemMimeHint: String? = null
    ): RecognizedFile {
        val magicHex = header.take(12).joinToString(" ") { "%02X".format(it) }
        val lowerName = fileName.lowercase()

        // 1. Compound TAR formats by magic + name
        if (startsWith(header, 0x1F, 0x8B, 0x08)) {
            val isTarGz = lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz")
            val ext = if (lowerName.endsWith(".tgz")) "tgz" else if (isTarGz) "tar.gz" else "gz"
            return RecognizedFile(
                detectedExtension = ext,
                declaredExtension = declaredExt,
                mimeType = "application/gzip",
                category = FileCategory.ARCHIVE,
                formatLabel = if (isTarGz) "TAR.GZ Archive" else "GZIP Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt !in setOf("gz", "tgz", "tar.gz", "gzip"),
                magicHexHeader = magicHex
            )
        }

        if (startsWith(header, 0x42, 0x5A, 0x68)) { // BZh
            val isTarBz2 = lowerName.endsWith(".tar.bz2") || lowerName.endsWith(".tbz2")
            return RecognizedFile(
                detectedExtension = if (isTarBz2) "tar.bz2" else "bz2",
                declaredExtension = declaredExt,
                mimeType = "application/x-bzip2",
                category = FileCategory.ARCHIVE,
                formatLabel = if (isTarBz2) "TAR.BZ2 Archive" else "BZip2 Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt !in setOf("bz2", "tar.bz2", "tbz2", "tbz", "dmg"),
                magicHexHeader = magicHex
            )
        }

        if (startsWith(header, 0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00)) { // .XZ
            val isTarXz = lowerName.endsWith(".tar.xz") || lowerName.endsWith(".txz")
            return RecognizedFile(
                detectedExtension = if (isTarXz) "tar.xz" else "xz",
                declaredExtension = declaredExt,
                mimeType = "application/x-xz",
                category = FileCategory.ARCHIVE,
                formatLabel = if (isTarXz) "TAR.XZ Archive" else "XZ Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt !in setOf("xz", "tar.xz", "txz"),
                magicHexHeader = magicHex
            )
        }

        if (startsWith(header, 0x28, 0xB5, 0x2F, 0xFD)) { // ZSTD
            val isTarZst = lowerName.endsWith(".tar.zst") || lowerName.endsWith(".tzst")
            return RecognizedFile(
                detectedExtension = if (isTarZst) "tar.zst" else "zst",
                declaredExtension = declaredExt,
                mimeType = "application/zstd",
                category = FileCategory.ARCHIVE,
                formatLabel = if (isTarZst) "TAR.ZSTD Archive" else "Zstandard Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt !in setOf("zst", "zstd", "tar.zst", "tzst"),
                magicHexHeader = magicHex
            )
        }

        // 2. RAR5 & RAR4
        if (startsWith(header, 0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)) {
            return RecognizedFile(
                detectedExtension = "rar",
                declaredExtension = declaredExt,
                mimeType = "application/vnd.rar",
                category = FileCategory.ARCHIVE,
                formatLabel = "RAR5 Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt != "rar" && !declaredExt.startsWith("r"),
                magicHexHeader = magicHex
            )
        }
        if (startsWith(header, 0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)) {
            return RecognizedFile(
                detectedExtension = "rar",
                declaredExtension = declaredExt,
                mimeType = "application/x-rar-compressed",
                category = FileCategory.ARCHIVE,
                formatLabel = "RAR Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt != "rar" && !declaredExt.startsWith("r"),
                magicHexHeader = magicHex
            )
        }

        // 3. 7-Zip
        if (startsWith(header, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C)) {
            return RecognizedFile(
                detectedExtension = "7z",
                declaredExtension = declaredExt,
                mimeType = "application/x-7z-compressed",
                category = FileCategory.ARCHIVE,
                formatLabel = "7-Zip Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt != "7z" && declaredExt != "001",
                magicHexHeader = magicHex
            )
        }

        // 4. ZIP & ZIP-based containers (DOCX, XLSX, PPTX, ODT, ODS, ODP, APK, XAPK, APKS, AAB)
        if (startsWith(header, 0x50, 0x4B, 0x03, 0x04) ||
            startsWith(header, 0x50, 0x4B, 0x05, 0x06) ||
            startsWith(header, 0x50, 0x4B, 0x07, 0x08)
        ) {
            return classifyZipContainer(declaredExt, zipEntryNames, magicHex)
        }

        // 5. TAR (ustar at offset 257)
        if (header.size >= 263 &&
            header[257] == 'u'.code.toByte() &&
            header[258] == 's'.code.toByte() &&
            header[259] == 't'.code.toByte() &&
            header[260] == 'a'.code.toByte() &&
            header[261] == 'r'.code.toByte()
        ) {
            return RecognizedFile(
                detectedExtension = "tar",
                declaredExtension = declaredExt,
                mimeType = "application/x-tar",
                category = FileCategory.ARCHIVE,
                formatLabel = "TAR Archive",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = declaredExt != "tar",
                magicHexHeader = magicHex
            )
        }

        // 6. CAB, ARJ, LZH, WIM, CPIO, Z, DMG, ISO
        if (startsWith(header, 0x4D, 0x53, 0x43, 0x46)) { // MSCF
            return RecognizedFile("cab", declaredExt, "application/vnd.ms-cab-compressed", FileCategory.ARCHIVE, "CAB Archive", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "cab", magicHex)
        }
        if (startsWith(header, 0x60, 0xEA)) { // ARJ
            return RecognizedFile("arj", declaredExt, "application/x-arj", FileCategory.ARCHIVE, "ARJ Archive", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "arj", magicHex)
        }
        if (header.size > 6 && header[2] == '-'.code.toByte() && header[3] == 'l'.code.toByte() && header[4] == 'h'.code.toByte()) {
            return RecognizedFile("lzh", declaredExt, "application/x-lzh-compressed", FileCategory.ARCHIVE, "LZH Archive", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt !in setOf("lzh", "lha"), magicHex)
        }
        if (startsWith(header, 0x4D, 0x53, 0x57, 0x49, 0x4D, 0x00, 0x00, 0x00)) { // MSWIM
            return RecognizedFile("wim", declaredExt, "application/x-ms-wim", FileCategory.ARCHIVE, "WIM Image", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "wim", magicHex)
        }
        if (startsWith(header, 0x30, 0x37, 0x30, 0x37, 0x30) || startsWith(header, 0xC7, 0x71) || startsWith(header, 0x71, 0xC7)) {
            return RecognizedFile("cpio", declaredExt, "application/x-cpio", FileCategory.ARCHIVE, "CPIO Archive", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "cpio", magicHex)
        }
        if (startsWith(header, 0x1F, 0x9D) || startsWith(header, 0x1F, 0xA0)) { // Unix compress .Z
            return RecognizedFile("z", declaredExt, "application/x-compress", FileCategory.ARCHIVE, "Unix Z Archive", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "z", magicHex)
        }
        if (isAsciiMatch(isoTag, "CD001") || isAsciiMatch(isoTag2, "CD001") || isAsciiMatch(isoTag3, "CD001")) {
            return RecognizedFile("iso", declaredExt, "application/x-iso9660-image", FileCategory.DISK_IMAGE, "ISO 9660 Disk Image", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt !in setOf("iso", "bin"), magicHex)
        }
        if (isAsciiMatch(dmgTrailer, "koly") || startsWith(header, 0x78, 0x01, 0x73, 0x0D, 0x62, 0x62, 0x60)) {
            return RecognizedFile("dmg", declaredExt, "application/x-apple-diskimage", FileCategory.DISK_IMAGE, "Apple DMG Image", PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "dmg", magicHex)
        }

        // 7. PDF & Legacy Office / RTF
        if (startsWith(header, 0x25, 0x50, 0x44, 0x46, 0x2D)) { // %PDF-
            return RecognizedFile("pdf", declaredExt, "application/pdf", FileCategory.DOCUMENT, "PDF Document", PreviewSupport.INTERNAL_PDF, false, declaredExt != "pdf", magicHex)
        }
        if (startsWith(header, 0x7B, 0x5C, 0x72, 0x74, 0x66)) { // {\rtf
            return RecognizedFile("rtf", declaredExt, "application/rtf", FileCategory.DOCUMENT, "Rich Text (RTF)", PreviewSupport.INTERNAL_CODE_TEXT, false, declaredExt != "rtf", magicHex)
        }
        if (startsWith(header, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)) { // OLE2 Compound (DOC/XLS/PPT)
            val ext = when (declaredExt) {
                "xls" -> "xls"
                "ppt" -> "ppt"
                else -> "doc"
            }
            val mime = when (ext) {
                "xls" -> "application/vnd.ms-excel"
                "ppt" -> "application/vnd.ms-powerpoint"
                else -> "application/msword"
            }
            return RecognizedFile(ext, declaredExt, mime, FileCategory.DOCUMENT, "Legacy Office (${ext.uppercase()})", PreviewSupport.EXTERNAL_ONLY, false, declaredExt !in setOf("doc", "xls", "ppt"), magicHex)
        }

        // 8. Images
        if (startsWith(header, 0xFF, 0xD8, 0xFF)) {
            return RecognizedFile("jpg", declaredExt, "image/jpeg", FileCategory.IMAGE, "JPEG Image", PreviewSupport.INTERNAL_IMAGE, false, declaredExt !in setOf("jpg", "jpeg"), magicHex)
        }
        if (startsWith(header, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) {
            return RecognizedFile("png", declaredExt, "image/png", FileCategory.IMAGE, "PNG Image", PreviewSupport.INTERNAL_IMAGE, false, declaredExt != "png", magicHex)
        }
        if (startsWith(header, 0x47, 0x49, 0x46, 0x38)) {
            return RecognizedFile("gif", declaredExt, "image/gif", FileCategory.IMAGE, "GIF Image", PreviewSupport.INTERNAL_IMAGE, false, declaredExt != "gif", magicHex)
        }
        if (startsWith(header, 0x42, 0x4D)) {
            return RecognizedFile("bmp", declaredExt, "image/bmp", FileCategory.IMAGE, "BMP Bitmap", PreviewSupport.INTERNAL_IMAGE, false, declaredExt != "bmp", magicHex)
        }
        if (startsWith(header, 0x49, 0x49, 0x2A, 0x00) || startsWith(header, 0x4D, 0x4D, 0x00, 0x2A)) {
            val isRaw = declaredExt in setOf("dng", "cr2", "nef", "arw", "rw2", "orf", "raw")
            return RecognizedFile(
                detectedExtension = if (isRaw) declaredExt else "tiff",
                declaredExtension = declaredExt,
                mimeType = if (isRaw) "image/x-raw" else "image/tiff",
                category = FileCategory.IMAGE,
                formatLabel = if (isRaw) "RAW (${declaredExt.uppercase()}) Image" else "TIFF Image",
                previewSupport = PreviewSupport.INTERNAL_IMAGE,
                isArchive = false,
                isExtensionMismatch = !isRaw && declaredExt !in setOf("tif", "tiff"),
                magicHexHeader = magicHex
            )
        }
        if (startsWith(header, 0x52, 0x49, 0x46, 0x46) && header.size >= 12) { // RIFF
            val sub = String(header.copyOfRange(8, 12), StandardCharsets.US_ASCII)
            if (sub == "WEBP") {
                return RecognizedFile("webp", declaredExt, "image/webp", FileCategory.IMAGE, "WebP Image", PreviewSupport.INTERNAL_IMAGE, false, declaredExt != "webp", magicHex)
            }
            if (sub == "WAVE") {
                return RecognizedFile("wav", declaredExt, "audio/wav", FileCategory.AUDIO, "WAV Audio", PreviewSupport.INTERNAL_MEDIA, false, declaredExt != "wav", magicHex)
            }
            if (sub == "AVI ") {
                return RecognizedFile("avi", declaredExt, "video/x-msvideo", FileCategory.VIDEO, "AVI Video", PreviewSupport.INTERNAL_MEDIA, false, declaredExt != "avi", magicHex)
            }
        }

        // ISO Base Media File Format (ftyp): HEIC/HEIF, MP4, M4V, M4A, MOV, 3GP
        if (header.size >= 12 && isAsciiMatch(header.copyOfRange(4, 8), "ftyp")) {
            val brand = String(header.copyOfRange(8, 12), StandardCharsets.US_ASCII)
            return when (brand) {
                "heic", "heix", "hevc", "hevx", "mif1", "msf1" ->
                    RecognizedFile("heic", declaredExt, "image/heic", FileCategory.IMAGE, "HEIC/HEIF Image", PreviewSupport.INTERNAL_IMAGE, false, declaredExt !in setOf("heic", "heif"), magicHex)
                "M4A ", "M4B " ->
                    RecognizedFile("m4a", declaredExt, "audio/mp4", FileCategory.AUDIO, "M4A Audio", PreviewSupport.INTERNAL_MEDIA, false, declaredExt !in setOf("m4a", "m4b", "aac"), magicHex)
                "qt  " ->
                    RecognizedFile("mov", declaredExt, "video/quicktime", FileCategory.VIDEO, "QuickTime Video", PreviewSupport.INTERNAL_MEDIA, false, declaredExt != "mov", magicHex)
                "3gp4", "3gp5", "3gp6", "3g2a" ->
                    RecognizedFile("3gp", declaredExt, "video/3gpp", FileCategory.VIDEO, "3GP Video", PreviewSupport.INTERNAL_MEDIA, false, declaredExt != "3gp", magicHex)
                "M4V " ->
                    RecognizedFile("m4v", declaredExt, "video/x-m4v", FileCategory.VIDEO, "M4V Video", PreviewSupport.INTERNAL_MEDIA, false, declaredExt != "m4v", magicHex)
                else -> {
                    val isAudio = declaredExt == "m4a"
                    RecognizedFile(
                        if (isAudio) "m4a" else "mp4",
                        declaredExt,
                        if (isAudio) "audio/mp4" else "video/mp4",
                        if (isAudio) FileCategory.AUDIO else FileCategory.VIDEO,
                        if (isAudio) "M4A Audio" else "MP4 Video",
                        PreviewSupport.INTERNAL_MEDIA,
                        false,
                        declaredExt !in setOf("mp4", "m4v", "m4a", "mov", "3gp"),
                        magicHex
                    )
                }
            }
        }

        // 9. Video: MKV / WebM (EBML)
        if (startsWith(header, 0x1A, 0x45, 0xDF, 0xA3)) {
            val headerAscii = String(header, StandardCharsets.ISO_8859_1)
            val isWebm = headerAscii.contains("webm", ignoreCase = true)
            return RecognizedFile(
                if (isWebm) "webm" else "mkv",
                declaredExt,
                if (isWebm) "video/webm" else "video/x-matroska",
                FileCategory.VIDEO,
                if (isWebm) "WebM Video" else "Matroska MKV Video",
                PreviewSupport.INTERNAL_MEDIA,
                false,
                declaredExt !in setOf("mkv", "webm", "mka"),
                magicHex
            )
        }

        // 10. Audio: MP3, FLAC, OGG/OPUS, AAC ADTS
        if (startsWith(header, 0x49, 0x44, 0x33) ||
            (header.size >= 2 && header[0] == 0xFF.toByte() && (header[1].toInt() and 0xE0) == 0xE0)
        ) {
            val isAac = declaredExt == "aac"
            return RecognizedFile(
                if (isAac) "aac" else "mp3",
                declaredExt,
                if (isAac) "audio/aac" else "audio/mpeg",
                FileCategory.AUDIO,
                if (isAac) "AAC Audio" else "MP3 Audio",
                PreviewSupport.INTERNAL_MEDIA,
                false,
                declaredExt !in setOf("mp3", "aac"),
                magicHex
            )
        }
        if (startsWith(header, 0x66, 0x4C, 0x61, 0x43)) { // fLaC
            return RecognizedFile("flac", declaredExt, "audio/flac", FileCategory.AUDIO, "FLAC Lossless Audio", PreviewSupport.INTERNAL_MEDIA, false, declaredExt != "flac", magicHex)
        }
        if (startsWith(header, 0x4F, 0x67, 0x67, 0x53)) { // OggS
            val ascii = String(header, StandardCharsets.ISO_8859_1)
            val isOpus = ascii.contains("OpusHead")
            return RecognizedFile(
                if (isOpus) "opus" else "ogg",
                declaredExt,
                if (isOpus) "audio/opus" else "audio/ogg",
                FileCategory.AUDIO,
                if (isOpus) "Opus Audio" else "Ogg Audio",
                PreviewSupport.INTERNAL_MEDIA,
                false,
                declaredExt !in setOf("ogg", "oga", "opus"),
                magicHex
            )
        }

        // 11. SVG & Text/Code detection
        if (looksLikeText(header)) {
            val textSample = String(header, StandardCharsets.UTF_8).trimStart()
            if (textSample.contains("<svg", ignoreCase = true)) {
                return RecognizedFile("svg", declaredExt, "image/svg+xml", FileCategory.IMAGE, "SVG Vector Image", PreviewSupport.INTERNAL_IMAGE, false, declaredExt != "svg", magicHex)
            }
            if (textSample.startsWith("{") || textSample.startsWith("[")) {
                return RecognizedFile("json", declaredExt, "application/json", FileCategory.CODE_TEXT, "JSON Data", PreviewSupport.INTERNAL_CODE_TEXT, false, declaredExt !in setOf("json", "txt", "log"), magicHex)
            }
            if (textSample.startsWith("<?xml", ignoreCase = true)) {
                return RecognizedFile("xml", declaredExt, "application/xml", FileCategory.CODE_TEXT, "XML Document", PreviewSupport.INTERNAL_CODE_TEXT, false, declaredExt !in setOf("xml", "svg", "html"), magicHex)
            }
            if (textSample.startsWith("<!DOCTYPE html", ignoreCase = true) || textSample.startsWith("<html", ignoreCase = true)) {
                return RecognizedFile("html", declaredExt, "text/html", FileCategory.CODE_TEXT, "HTML Document", PreviewSupport.INTERNAL_CODE_TEXT, false, declaredExt !in setOf("html", "htm"), magicHex)
            }
            val codeExts = setOf("txt", "csv", "json", "xml", "html", "htm", "css", "js", "java", "kt", "kts", "py", "yaml", "yml", "log", "sql", "md", "ini", "conf")
            val effectiveExt = if (declaredExt in codeExts) declaredExt else "txt"
            return RecognizedFile(
                detectedExtension = effectiveExt,
                declaredExtension = declaredExt,
                mimeType = mimeForTextExtension(effectiveExt),
                category = if (effectiveExt in setOf("txt", "csv")) FileCategory.DOCUMENT else FileCategory.CODE_TEXT,
                formatLabel = "${effectiveExt.uppercase()} Text / Code",
                previewSupport = PreviewSupport.INTERNAL_CODE_TEXT,
                isArchive = false,
                isExtensionMismatch = false,
                magicHexHeader = magicHex
            )
        }

        // 12. Fallback by declared extension for streamable archives like LZMA / ISO / BIN / DAT
        if (declaredExt in setOf("lzma", "iso", "bin")) {
            return RecognizedFile(
                detectedExtension = declaredExt,
                declaredExtension = declaredExt,
                mimeType = "application/octet-stream",
                category = if (declaredExt == "lzma") FileCategory.ARCHIVE else FileCategory.DISK_IMAGE,
                formatLabel = "${declaredExt.uppercase()} Container",
                previewSupport = PreviewSupport.INTERNAL_ARCHIVE,
                isArchive = true,
                isExtensionMismatch = false,
                magicHexHeader = magicHex
            )
        }

        return fallbackUnknown(declaredExt, magicHex, systemMimeHint)
    }

    private fun classifyZipContainer(
        declaredExt: String,
        entries: List<String>,
        magicHex: String
    ): RecognizedFile {
        val entrySet = entries.map { it.lowercase() }
        return when {
            entrySet.any { it == "androidmanifest.xml" } -> RecognizedFile(
                "apk", declaredExt, "application/vnd.android.package-archive",
                FileCategory.PACKAGE, "Android Package (APK)",
                PreviewSupport.INTERNAL_APK_INFO, true, declaredExt != "apk", magicHex
            )
            entrySet.any { it == "manifest.json" } && entrySet.any { it.endsWith(".apk") } -> RecognizedFile(
                "xapk", declaredExt, "application/vnd.android.xapk",
                FileCategory.PACKAGE, "XAPK Bundle",
                PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "xapk", magicHex
            )
            entrySet.any { it.startsWith("base/manifest/androidmanifest.xml") } -> RecognizedFile(
                "aab", declaredExt, "application/vnd.android.aab",
                FileCategory.PACKAGE, "Android App Bundle (AAB)",
                PreviewSupport.INTERNAL_ARCHIVE, true, declaredExt != "aab", magicHex
            )
            entrySet.any { it.endsWith(".apk") } && declaredExt == "apks" -> RecognizedFile(
                "apks", declaredExt, "application/vnd.android.apks",
                FileCategory.PACKAGE, "Split APK Set (APKS)",
                PreviewSupport.INTERNAL_ARCHIVE, true, false, magicHex
            )
            entrySet.any { it == "word/document.xml" } -> RecognizedFile(
                "docx", declaredExt, "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                FileCategory.DOCUMENT, "Word Document (DOCX)",
                PreviewSupport.INTERNAL_OFFICE_XML, false, declaredExt != "docx", magicHex
            )
            entrySet.any { it == "xl/workbook.xml" } -> RecognizedFile(
                "xlsx", declaredExt, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                FileCategory.DOCUMENT, "Excel Spreadsheet (XLSX)",
                PreviewSupport.INTERNAL_OFFICE_XML, false, declaredExt != "xlsx", magicHex
            )
            entrySet.any { it == "ppt/presentation.xml" } -> RecognizedFile(
                "pptx", declaredExt, "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                FileCategory.DOCUMENT, "PowerPoint Presentation (PPTX)",
                PreviewSupport.INTERNAL_OFFICE_XML, false, declaredExt != "pptx", magicHex
            )
            entrySet.any { it == "content.xml" } && declaredExt in setOf("odt", "ods", "odp") -> RecognizedFile(
                declaredExt, declaredExt, "application/vnd.oasis.opendocument.$declaredExt",
                FileCategory.DOCUMENT, "OpenDocument (${declaredExt.uppercase()})",
                PreviewSupport.INTERNAL_OFFICE_XML, false, false, magicHex
            )
            entrySet.any { it == "content.xml" } -> RecognizedFile(
                "odt", declaredExt, "application/vnd.oasis.opendocument.text",
                FileCategory.DOCUMENT, "OpenDocument (ODF)",
                PreviewSupport.INTERNAL_OFFICE_XML, false, declaredExt !in setOf("odt", "ods", "odp"), magicHex
            )
            else -> RecognizedFile(
                "zip", declaredExt, "application/zip",
                FileCategory.ARCHIVE, "ZIP Archive",
                PreviewSupport.INTERNAL_ARCHIVE, true,
                declaredExt !in setOf("zip", "cbz", "jar", "apks", "xapk"),
                magicHex
            )
        }
    }

    private fun fallbackUnknown(
        declaredExt: String,
        magicHex: String,
        systemMimeHint: String? = null
    ): RecognizedFile {
        return RecognizedFile(
            detectedExtension = declaredExt.ifEmpty { "unknown" },
            declaredExtension = declaredExt,
            mimeType = systemMimeHint ?: "application/octet-stream",
            category = FileCategory.BINARY_UNKNOWN,
            formatLabel = if (declaredExt.isNotEmpty()) "${declaredExt.uppercase()} Binary / Data" else "Unknown Binary File",
            previewSupport = PreviewSupport.INTERNAL_HEX_ONLY,
            isArchive = false,
            isExtensionMismatch = false,
            magicHexHeader = magicHex
        )
    }

    private fun extractDeclaredExtension(name: String): String {
        val lower = name.lowercase()
        val compound = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst")
        for (suffix in compound) {
            if (lower.endsWith(suffix)) return suffix.removePrefix(".")
        }
        return lower.substringAfterLast('.', "")
    }

    private fun mimeForTextExtension(ext: String): String = when (ext) {
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js" -> "application/javascript"
        "csv" -> "text/csv"
        "sql" -> "application/sql"
        else -> "text/plain"
    }

    private fun readHeaderBytes(file: File, maxBytes: Int): ByteArray {
        return runCatching {
            file.inputStream().use { input ->
                val buf = ByteArray(maxBytes)
                val read = input.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
    }

    private fun readBytesAtOffset(file: File, offset: Long, len: Int): ByteArray {
        if (offset < 0 || file.length() < offset + len) return ByteArray(0)
        return runCatching {
            java.io.RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                val buf = ByteArray(len)
                val read = raf.read(buf)
                if (read == len) buf else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
    }

    private fun peekZipEntryNames(stream: InputStream, limit: Int): List<String> {
        val names = mutableListOf<String>()
        runCatching {
            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && names.size < limit) {
                    names.add(entry.name)
                    entry = zis.nextEntry
                }
            }
        }
        return names
    }

    private fun startsWith(data: ByteArray, vararg magic: Int): Boolean {
        if (data.size < magic.size) return false
        for (i in magic.indices) {
            if ((data[i].toInt() and 0xFF) != magic[i]) return false
        }
        return true
    }

    private fun isAsciiMatch(data: ByteArray, expected: String): Boolean {
        if (data.size < expected.length) return false
        return String(data, 0, expected.length, StandardCharsets.US_ASCII) == expected
    }

    private fun looksLikeText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return true
        val sample = bytes.take(1024)
        var controlCount = 0
        for (b in sample) {
            val v = b.toInt() and 0xFF
            if (v == 0) return false
            if (v < 0x20 && v != 0x09 && v != 0x0A && v != 0x0D) {
                controlCount++
            }
        }
        return controlCount.toDouble() / sample.size.toDouble() < 0.05
    }
}
