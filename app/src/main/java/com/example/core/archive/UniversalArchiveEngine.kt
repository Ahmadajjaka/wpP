package com.example.core.archive

import com.example.core.recognition.FileRecognizer
import com.example.core.security.ArchiveBudgetGuard
import com.example.core.security.FileThreatInspector
import com.example.core.security.PathSecurityGuard
import com.github.luben.zstd.ZstdInputStream
import com.github.luben.zstd.ZstdOutputStream
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.EncryptionMethod
import net.sf.sevenzipjbinding.*
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream
import net.sf.sevenzipjbinding.simple.ISimpleInArchiveItem
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.arj.ArjArchiveInputStream
import org.apache.commons.compress.archivers.cpio.CpioArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.lzma.LZMACompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.apache.commons.compress.compressors.z.ZCompressorInputStream
import java.io.*
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater

object UniversalArchiveEngine {

    @Volatile
    private var sevenZipInitialized = false
    @Volatile
    private var sevenZipAvailable = false

    private val archiveExtensions = setOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz",
        "z", "iso", "cab", "arj", "lzh", "lha", "lzma", "zst", "zstd",
        "cpio", "wim", "dmg", "xapk", "apks", "aab"
    )

    @Synchronized
    fun ensureSevenZipInitialized(): Boolean {
        if (sevenZipInitialized) return sevenZipAvailable
        sevenZipInitialized = true
        sevenZipAvailable = runCatching {
            SevenZip.initSevenZipFromPlatformJAR()
            true
        }.getOrElse { false }
        return sevenZipAvailable
    }

    fun detectArchiveFormat(file: File): ArchiveFormat {
        val recognized = FileRecognizer.inspectFile(file)
        val lower = file.name.lowercase()
        if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
            if (recognized.detectedExtension in setOf("gz", "tgz", "tar.gz")) {
                return if (lower.endsWith(".tgz")) ArchiveFormat.TGZ else ArchiveFormat.TAR_GZ
            }
        }
        if (lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2")) {
            if (recognized.detectedExtension in setOf("bz2", "tar.bz2")) return ArchiveFormat.TAR_BZ2
        }
        if (lower.endsWith(".tar.xz") || lower.endsWith(".txz")) {
            if (recognized.detectedExtension in setOf("xz", "tar.xz")) return ArchiveFormat.TAR_XZ
        }
        if (lower.endsWith(".tar.zst") || lower.endsWith(".tzst")) {
            if (recognized.detectedExtension in setOf("zst", "tar.zst")) return ArchiveFormat.TAR_ZSTD
        }

        return when (recognized.detectedExtension) {
            "zip" -> ArchiveFormat.ZIP
            "rar" -> if (recognized.formatLabel.contains("RAR5")) ArchiveFormat.RAR5 else ArchiveFormat.RAR
            "7z" -> ArchiveFormat.SEVEN_Z
            "tar" -> ArchiveFormat.TAR
            "gz" -> ArchiveFormat.GZ
            "tgz" -> ArchiveFormat.TGZ
            "tar.gz" -> ArchiveFormat.TAR_GZ
            "bz2" -> ArchiveFormat.BZ2
            "tar.bz2" -> ArchiveFormat.TAR_BZ2
            "xz" -> ArchiveFormat.XZ
            "tar.xz" -> ArchiveFormat.TAR_XZ
            "z" -> ArchiveFormat.Z
            "iso" -> ArchiveFormat.ISO
            "cab" -> ArchiveFormat.CAB
            "arj" -> ArchiveFormat.ARJ
            "lzh" -> ArchiveFormat.LZH
            "lzma" -> ArchiveFormat.LZMA
            "zst", "zstd" -> ArchiveFormat.ZSTD
            "cpio" -> ArchiveFormat.CPIO
            "wim" -> ArchiveFormat.WIM
            "dmg" -> ArchiveFormat.DMG
            "xapk" -> ArchiveFormat.XAPK
            "apks" -> ArchiveFormat.APKS
            "aab" -> ArchiveFormat.AAB
            else -> throw UnsupportedArchiveException("Not a recognized archive: ${file.name}")
        }
    }

    fun inspectArchive(
        archiveFile: File,
        password: String? = null
    ): ArchiveInspectionResult {
        if (!archiveFile.exists()) throw FileNotFoundException("Archive does not exist: ${archiveFile.path}")
        val multiPart = MultiPartResolver.analyze(archiveFile)
        if (multiPart.isMultiPart && multiPart.missingParts.isNotEmpty()) {
            throw MissingVolumeException("Missing archive parts: ${multiPart.missingParts.joinToString(", ")}")
        }

        val effectiveFile = resolveEffectiveArchiveFile(archiveFile, multiPart)
        val format = detectArchiveFormat(effectiveFile)

        val entries = when (format) {
            ArchiveFormat.ZIP, ArchiveFormat.XAPK, ArchiveFormat.APKS, ArchiveFormat.AAB ->
                listZipEntries(effectiveFile)
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TGZ,
            ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZSTD ->
                listTarStreamEntries(effectiveFile, format)
            ArchiveFormat.GZ, ArchiveFormat.BZ2, ArchiveFormat.XZ,
            ArchiveFormat.Z, ArchiveFormat.LZMA, ArchiveFormat.ZSTD ->
                listSingleCompressedStreamEntry(effectiveFile, format)
            ArchiveFormat.CPIO, ArchiveFormat.ARJ ->
                listCommonsStreamEntries(effectiveFile, format)
            ArchiveFormat.RAR, ArchiveFormat.RAR5, ArchiveFormat.SEVEN_Z,
            ArchiveFormat.ISO, ArchiveFormat.CAB, ArchiveFormat.LZH,
            ArchiveFormat.WIM, ArchiveFormat.DMG ->
                listSevenZipEntries(effectiveFile, format, password)
        }

        val warnings = mutableListOf<String>()
        var fileCount = 0
        var folderCount = 0
        var nestedCount = 0
        var totalUncompressed = 0L
        var anyEncrypted = false

        for (e in entries) {
            if (e.isDirectory) folderCount++ else fileCount++
            if (e.uncompressedSize > 0) totalUncompressed += e.uncompressedSize
            if (e.isNestedArchive) nestedCount++
            if (e.isEncrypted) anyEncrypted = true
            val threat = FileThreatInspector.assess(e.name)
            if (threat.level == FileThreatInspector.RiskLevel.EXECUTABLE_WARNING) {
                warnings.add("Executable file inside archive: ${e.name}")
            }
        }

        return ArchiveInspectionResult(
            format = format,
            archiveName = archiveFile.name,
            archiveSizeBytes = multiPart.parts.sumOf { it.length() },
            totalUncompressedBytes = totalUncompressed,
            fileCount = fileCount,
            folderCount = folderCount,
            nestedArchiveCount = nestedCount,
            isEncrypted = anyEncrypted,
            isMultiPart = multiPart.isMultiPart,
            multiPartFiles = multiPart.parts,
            entries = entries,
            warnings = warnings.distinct().take(10)
        )
    }

    suspend fun extractArchive(
        request: ExtractionRequest,
        pauseController: PauseController = PauseController(),
        onConflict: (File) -> ConflictPolicy = { request.conflictPolicy },
        onProgress: (OperationProgress) -> Unit = {}
    ): ExtractionOutcome {
        val archiveFile = request.archiveFile
        if (!archiveFile.exists()) throw FileNotFoundException("Archive not found: ${archiveFile.path}")

        val multiPart = MultiPartResolver.analyze(archiveFile)
        if (multiPart.isMultiPart && multiPart.missingParts.isNotEmpty()) {
            throw MissingVolumeException("Missing archive volume(s): ${multiPart.missingParts.joinToString(", ")}")
        }

        val mergedTempFile: File? = if (multiPart.kind == MultiPartKind.NUMERIC_SPLIT) {
            mergeSplitVolumesToTemp(archiveFile, multiPart.parts)
        } else null

        try {
            val effectiveFile = mergedTempFile ?: if (multiPart.kind == MultiPartKind.ZIP_SPLIT || multiPart.kind == MultiPartKind.RAR_LEGACY) {
                multiPart.parts.firstOrNull {
                    it.name.endsWith(".zip", true) || it.name.endsWith(".rar", true)
                } ?: archiveFile
            } else archiveFile

            val format = detectArchiveFormat(effectiveFile)
            request.destinationDir.mkdirs()

            val budgetGuard = ArchiveBudgetGuard(request.safetyLimits)
            val warnings = mutableListOf<String>()
            val sourceBytes = multiPart.parts.sumOf { it.length() }

            val result = when (format) {
                ArchiveFormat.ZIP, ArchiveFormat.XAPK, ArchiveFormat.APKS, ArchiveFormat.AAB ->
                    extractZipWithZip4j(
                        effectiveFile, request, pauseController, budgetGuard, sourceBytes, onConflict, onProgress
                    )
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TGZ,
                ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZSTD,
                ArchiveFormat.GZ, ArchiveFormat.BZ2, ArchiveFormat.XZ,
                ArchiveFormat.Z, ArchiveFormat.LZMA, ArchiveFormat.ZSTD,
                ArchiveFormat.CPIO, ArchiveFormat.ARJ ->
                    extractWithCommonsCompress(
                        effectiveFile, format, request, pauseController, budgetGuard, sourceBytes, onConflict, onProgress
                    )
                ArchiveFormat.RAR, ArchiveFormat.RAR5, ArchiveFormat.SEVEN_Z,
                ArchiveFormat.ISO, ArchiveFormat.CAB, ArchiveFormat.LZH,
                ArchiveFormat.WIM, ArchiveFormat.DMG ->
                    extractWithSevenZip(
                        effectiveFile, format, request, pauseController, budgetGuard, sourceBytes, onConflict, onProgress
                    )
            }

            onProgress(
                OperationProgress(
                    state = OperationState.SUCCEEDED,
                    processedBytes = result.second,
                    totalBytes = result.second,
                    processedEntries = result.first,
                    totalEntries = result.first,
                    currentEntryName = ""
                )
            )
            return ExtractionOutcome(
                format = format,
                destinationDir = request.destinationDir,
                extractedFilesCount = result.first,
                totalExtractedBytes = result.second,
                warnings = warnings
            )
        } finally {
            mergedTempFile?.delete()
        }
    }

    suspend fun createArchive(
        request: CompressionRequest,
        pauseController: PauseController = PauseController(),
        onProgress: (OperationProgress) -> Unit = {}
    ): File {
        val output = request.outputFile
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()

        val allItems = collectFilesRecursively(request.sourceFiles)
        val totalBytes = allItems.sumOf { (_, f) -> if (f.isFile) f.length() else 0L }
        val totalEntries = allItems.size
        val startTime = System.currentTimeMillis()
        var processedBytes = 0L
        var processedEntries = 0

        when (request.format) {
            ArchiveFormat.ZIP -> {
                val zipFile = if (!request.password.isNullOrEmpty()) {
                    ZipFile(output, request.password.toCharArray())
                } else {
                    ZipFile(output)
                }
                val params = ZipParameters().apply {
                    compressionLevel = when (request.level) {
                        CompressionLevelOption.STORE -> CompressionLevel.NO_COMPRESSION
                        CompressionLevelOption.FAST -> CompressionLevel.FAST
                        CompressionLevelOption.NORMAL -> CompressionLevel.NORMAL
                        CompressionLevelOption.MAXIMUM -> CompressionLevel.ULTRA
                    }
                    if (!request.password.isNullOrEmpty()) {
                        isEncryptFiles = true
                        encryptionMethod = EncryptionMethod.AES
                        aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                    }
                }
                for ((relPath, file) in allItems) {
                    pauseController.awaitIfPaused()
                    if (file.isDirectory) {
                        if (file.listFiles().isNullOrEmpty()) {
                            val dirParams = ZipParameters(params).apply {
                                fileNameInZip = if (relPath.endsWith("/")) relPath else "$relPath/"
                                isEncryptFiles = false
                            }
                            zipFile.addStream(ByteArrayInputStream(ByteArray(0)), dirParams)
                        }
                    } else {
                        val entryParams = ZipParameters(params).apply {
                            fileNameInZip = relPath
                        }
                        zipFile.addFile(file, entryParams)
                        processedBytes += file.length()
                    }
                    processedEntries++
                    emitProgress(onProgress, processedBytes, totalBytes, processedEntries, totalEntries, relPath, startTime)
                }
            }

            ArchiveFormat.SEVEN_Z -> {
                SevenZOutputFile(output).use { sevenZ ->
                    sevenZ.setContentCompression(
                        if (request.level == CompressionLevelOption.STORE) SevenZMethod.COPY else SevenZMethod.LZMA2
                    )
                    val buffer = ByteArray(64 * 1024)
                    for ((relPath, file) in allItems) {
                        pauseController.awaitIfPaused()
                        val entry = sevenZ.createArchiveEntry(file, relPath)
                        sevenZ.putArchiveEntry(entry)
                        if (file.isFile) {
                            file.inputStream().use { input ->
                                while (true) {
                                    pauseController.awaitIfPaused()
                                    val n = input.read(buffer)
                                    if (n <= 0) break
                                    sevenZ.write(buffer, 0, n)
                                    processedBytes += n
                                }
                            }
                        }
                        sevenZ.closeArchiveEntry()
                        processedEntries++
                        emitProgress(onProgress, processedBytes, totalBytes, processedEntries, totalEntries, relPath, startTime)
                    }
                    sevenZ.finish()
                }
            }

            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TGZ,
            ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZSTD -> {
                val baseStream = BufferedOutputStream(FileOutputStream(output), 64 * 1024)
                val compressedStream: OutputStream = when (request.format) {
                    ArchiveFormat.TAR_GZ, ArchiveFormat.TGZ -> GzipCompressorOutputStream(baseStream)
                    ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(baseStream)
                    ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(baseStream)
                    ArchiveFormat.TAR_ZSTD -> ZstdOutputStream(baseStream)
                    else -> baseStream
                }
                TarArchiveOutputStream(compressedStream, StandardCharsets.UTF_8.name()).use { tarOut ->
                    tarOut.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    tarOut.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                    val buffer = ByteArray(64 * 1024)
                    for ((relPath, file) in allItems) {
                        pauseController.awaitIfPaused()
                        val entryName = if (file.isDirectory && !relPath.endsWith("/")) "$relPath/" else relPath
                        val entry = TarArchiveEntry(file, entryName)
                        tarOut.putArchiveEntry(entry)
                        if (file.isFile) {
                            file.inputStream().use { input ->
                                while (true) {
                                    pauseController.awaitIfPaused()
                                    val n = input.read(buffer)
                                    if (n <= 0) break
                                    tarOut.write(buffer, 0, n)
                                    processedBytes += n
                                }
                            }
                        }
                        tarOut.closeArchiveEntry()
                        processedEntries++
                        emitProgress(onProgress, processedBytes, totalBytes, processedEntries, totalEntries, relPath, startTime)
                    }
                    tarOut.finish()
                }
            }

            ArchiveFormat.GZ, ArchiveFormat.BZ2, ArchiveFormat.XZ, ArchiveFormat.ZSTD -> {
                val firstFile = request.sourceFiles.firstOrNull { it.isFile }
                    ?: throw UnsupportedArchiveException("${request.format.displayName} compresses a single file; use TAR.${request.format.extension.uppercase()} for multiple files.")
                val baseOut = BufferedOutputStream(FileOutputStream(output), 64 * 1024)
                val compressor: OutputStream = when (request.format) {
                    ArchiveFormat.GZ -> GzipCompressorOutputStream(baseOut)
                    ArchiveFormat.BZ2 -> BZip2CompressorOutputStream(baseOut)
                    ArchiveFormat.XZ -> XZCompressorOutputStream(baseOut)
                    ArchiveFormat.ZSTD -> ZstdOutputStream(baseOut)
                    else -> baseOut
                }
                compressor.use { out ->
                    val buffer = ByteArray(64 * 1024)
                    firstFile.inputStream().use { input ->
                        while (true) {
                            pauseController.awaitIfPaused()
                            val n = input.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                            processedBytes += n
                            emitProgress(onProgress, processedBytes, firstFile.length(), 0, 1, firstFile.name, startTime)
                        }
                    }
                }
            }

            else -> throw UnsupportedArchiveException("Creation is not supported for ${request.format.displayName}")
        }

        onProgress(
            OperationProgress(
                state = OperationState.SUCCEEDED,
                processedBytes = totalBytes,
                totalBytes = totalBytes,
                processedEntries = totalEntries,
                totalEntries = totalEntries
            )
        )
        return output
    }

    // --- Listing helpers ---

    private fun listZipEntries(file: File): List<ArchiveEntryNode> {
        return try {
            val zip = ZipFile(file)
            if (!zip.isValidZipFile) {
                throw CorruptedArchiveException("Corrupted or invalid ZIP structure: ${file.name}")
            }
            zip.fileHeaders.map { header ->
                val cleanPath = PathSecurityGuard.sanitizeEntryRelativePath(header.fileName)
                val name = cleanPath.substringAfterLast('/', cleanPath)
                val parent = cleanPath.substringBeforeLast('/', "")
                ArchiveEntryNode(
                    path = cleanPath,
                    name = name,
                    parentPath = parent,
                    isDirectory = header.isDirectory,
                    compressedSize = header.compressedSize,
                    uncompressedSize = header.uncompressedSize,
                    lastModified = header.lastModifiedTimeEpoch,
                    isEncrypted = header.isEncrypted,
                    crc = header.crc.toString(16),
                    isNestedArchive = !header.isDirectory && looksLikeArchiveByName(name)
                )
            }
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: Exception) {
            throw CorruptedArchiveException("Failed to read ZIP archive: ${e.message}", e)
        }
    }

    private fun listTarStreamEntries(file: File, format: ArchiveFormat): List<ArchiveEntryNode> {
        val nodes = mutableListOf<ArchiveEntryNode>()
        try {
            openTarInputStream(file, format).use { tar ->
                var entry: TarArchiveEntry? = tar.nextEntry
                while (entry != null) {
                    val cleanPath = PathSecurityGuard.sanitizeEntryRelativePath(entry.name)
                    if (cleanPath.isNotEmpty()) {
                        val name = cleanPath.substringAfterLast('/', cleanPath)
                        val parent = cleanPath.substringBeforeLast('/', "")
                        nodes.add(
                            ArchiveEntryNode(
                                path = cleanPath,
                                name = name,
                                parentPath = parent,
                                isDirectory = entry.isDirectory,
                                compressedSize = -1L,
                                uncompressedSize = entry.size,
                                lastModified = entry.modTime.time,
                                isEncrypted = false,
                                isNestedArchive = !entry.isDirectory && looksLikeArchiveByName(name)
                            )
                        )
                    }
                    entry = tar.nextEntry
                }
            }
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: Exception) {
            throw CorruptedArchiveException("Corrupted ${format.displayName} stream: ${e.message}", e)
        }
        return nodes
    }

    private fun listSingleCompressedStreamEntry(file: File, format: ArchiveFormat): List<ArchiveEntryNode> {
        val innerName = file.name.substringBeforeLast('.').ifEmpty { "${file.name}.out" }
        // Validate stream header quickly
        try {
            openSingleDecompressor(file, format).use { stream ->
                val buf = ByteArray(64)
                stream.read(buf)
            }
        } catch (e: Exception) {
            throw CorruptedArchiveException("Corrupted ${format.displayName} file: ${e.message}", e)
        }
        return listOf(
            ArchiveEntryNode(
                path = innerName,
                name = innerName,
                parentPath = "",
                isDirectory = false,
                compressedSize = file.length(),
                uncompressedSize = -1L,
                lastModified = file.lastModified(),
                isEncrypted = false,
                isNestedArchive = looksLikeArchiveByName(innerName)
            )
        )
    }

    private fun listCommonsStreamEntries(file: File, format: ArchiveFormat): List<ArchiveEntryNode> {
        val nodes = mutableListOf<ArchiveEntryNode>()
        try {
            val stream = BufferedInputStream(FileInputStream(file), 64 * 1024)
            val archiveStream = when (format) {
                ArchiveFormat.CPIO -> CpioArchiveInputStream(stream)
                ArchiveFormat.ARJ -> ArjArchiveInputStream(stream)
                else -> throw UnsupportedArchiveException("Unsupported stream format: $format")
            }
            archiveStream.use { ais ->
                var entry: ArchiveEntry? = ais.nextEntry
                while (entry != null) {
                    val cleanPath = PathSecurityGuard.sanitizeEntryRelativePath(entry.name)
                    if (cleanPath.isNotEmpty()) {
                        val name = cleanPath.substringAfterLast('/', cleanPath)
                        val parent = cleanPath.substringBeforeLast('/', "")
                        nodes.add(
                            ArchiveEntryNode(
                                path = cleanPath,
                                name = name,
                                parentPath = parent,
                                isDirectory = entry.isDirectory,
                                compressedSize = -1L,
                                uncompressedSize = entry.size,
                                lastModified = entry.lastModifiedDate?.time ?: 0L,
                                isEncrypted = false,
                                isNestedArchive = !entry.isDirectory && looksLikeArchiveByName(name)
                            )
                        )
                    }
                    entry = ais.nextEntry
                }
            }
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: Exception) {
            throw CorruptedArchiveException("Failed to read ${format.displayName}: ${e.message}", e)
        }
        return nodes
    }

    private fun listSevenZipEntries(
        file: File,
        format: ArchiveFormat,
        password: String?
    ): List<ArchiveEntryNode> {
        if (!ensureSevenZipInitialized()) {
            if (format == ArchiveFormat.SEVEN_Z) {
                return listSevenZWithCommons(file, password)
            }
            throw UnsupportedArchiveException("Native 7-Zip engine unavailable on this runtime for ${format.displayName}")
        }
        return try {
            val volumeCallback = VolumeOpenCallback(file, password)
            val raf = RandomAccessFile(file, "r")
            raf.use {
                val sevenZipFormat = mapToSevenZipFormat(format)
                val inArchive = SevenZip.openInArchive(
                    sevenZipFormat,
                    RandomAccessFileInStream(raf),
                    volumeCallback
                )
                inArchive.use { archive ->
                    val simple = archive.simpleInterface
                    simple.archiveItems.mapNotNull { item ->
                        val cleanPath = PathSecurityGuard.sanitizeEntryRelativePath(item.path ?: "")
                        if (cleanPath.isEmpty()) return@mapNotNull null
                        val name = cleanPath.substringAfterLast('/', cleanPath)
                        val parent = cleanPath.substringBeforeLast('/', "")
                        ArchiveEntryNode(
                            path = cleanPath,
                            name = name,
                            parentPath = parent,
                            isDirectory = item.isFolder,
                            compressedSize = item.packedSize ?: -1L,
                            uncompressedSize = item.size ?: -1L,
                            lastModified = item.lastWriteTime?.time ?: 0L,
                            isEncrypted = item.isEncrypted,
                            crc = item.crc?.toString(16).orEmpty(),
                            isNestedArchive = !item.isFolder && looksLikeArchiveByName(name)
                        )
                    }
                }
            }
        } catch (e: SevenZipException) {
            val msg = e.message.orEmpty()
            if (msg.contains("password", ignoreCase = true) || msg.contains("encrypted", ignoreCase = true)) {
                if (password.isNullOrEmpty()) throw PasswordRequiredException()
                else throw WrongPasswordException()
            }
            throw CorruptedArchiveException("Corrupted ${format.displayName} archive: ${e.message}", e)
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: Exception) {
            throw CorruptedArchiveException("Unable to open ${format.displayName}: ${e.message}", e)
        }
    }

    private fun listSevenZWithCommons(file: File, password: String?): List<ArchiveEntryNode> {
        val nodes = mutableListOf<ArchiveEntryNode>()
        try {
            val builder = SevenZFile.builder().setFile(file)
            if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
            builder.get().use { sz ->
                var entry: SevenZArchiveEntry? = sz.nextEntry
                while (entry != null) {
                    val cleanPath = PathSecurityGuard.sanitizeEntryRelativePath(entry.name)
                    if (cleanPath.isNotEmpty()) {
                        val name = cleanPath.substringAfterLast('/', cleanPath)
                        val parent = cleanPath.substringBeforeLast('/', "")
                        nodes.add(
                            ArchiveEntryNode(
                                path = cleanPath,
                                name = name,
                                parentPath = parent,
                                isDirectory = entry.isDirectory,
                                compressedSize = -1L,
                                uncompressedSize = entry.size,
                                lastModified = if (entry.hasLastModifiedDate) entry.lastModifiedDate.time else 0L,
                                isEncrypted = !password.isNullOrEmpty(),
                                isNestedArchive = !entry.isDirectory && looksLikeArchiveByName(name)
                            )
                        )
                    }
                    entry = sz.nextEntry
                }
            }
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("password", ignoreCase = true)) {
                if (password.isNullOrEmpty()) throw PasswordRequiredException() else throw WrongPasswordException()
            }
            throw CorruptedArchiveException("Corrupted 7Z archive: ${e.message}", e)
        }
        return nodes
    }

    // --- Extraction helpers ---

    private suspend fun extractZipWithZip4j(
        file: File,
        request: ExtractionRequest,
        pauseController: PauseController,
        budgetGuard: ArchiveBudgetGuard,
        sourceBytes: Long,
        onConflict: (File) -> ConflictPolicy,
        onProgress: (OperationProgress) -> Unit
    ): Pair<Int, Long> {
        val zipFile = if (!request.password.isNullOrEmpty()) {
            ZipFile(file, request.password.toCharArray())
        } else {
            ZipFile(file)
        }
        if (!zipFile.isValidZipFile) {
            throw CorruptedArchiveException("Invalid or corrupted ZIP file: ${file.name}")
        }

        val allHeaders = zipFile.fileHeaders
        val selected = request.selectedEntryPaths
        val targetHeaders = allHeaders.filter { header ->
            val clean = PathSecurityGuard.sanitizeEntryRelativePath(header.fileName)
            selected == null || clean in selected || selected.any { sel -> clean.startsWith("$sel/") }
        }

        val totalBytes = targetHeaders.sumOf { it.uncompressedSize.coerceAtLeast(0L) }
        val totalEntries = targetHeaders.size
        val startTime = System.currentTimeMillis()
        var extractedCount = 0
        var writtenBytes = 0L
        val buffer = ByteArray(64 * 1024)

        for (header in targetHeaders) {
            pauseController.awaitIfPaused()
            if (header.isEncrypted && request.password.isNullOrEmpty()) {
                throw PasswordRequiredException("Encrypted ZIP entry requires password: ${header.fileName}")
            }

            budgetGuard.registerEntry(header.uncompressedSize)
            val safeTarget = PathSecurityGuard.resolveSafeTargetFile(request.destinationDir, header.fileName)

            if (header.isDirectory) {
                safeTarget.mkdirs()
                extractedCount++
                continue
            }

            val resolvedTarget = resolveConflictTarget(safeTarget, onConflict)
            if (resolvedTarget == null) {
                extractedCount++
                continue
            }
            resolvedTarget.parentFile?.mkdirs()

            try {
                zipFile.getInputStream(header).use { input ->
                    BufferedOutputStream(FileOutputStream(resolvedTarget), 64 * 1024).use { out ->
                        while (true) {
                            pauseController.awaitIfPaused()
                            val n = input.read(buffer)
                            if (n <= 0) break
                            budgetGuard.recordBytesWritten(n.toLong(), sourceBytes)
                            out.write(buffer, 0, n)
                            writtenBytes += n
                        }
                    }
                }
            } catch (e: net.lingala.zip4j.exception.ZipException) {
                resolvedTarget.delete()
                if (e.type == net.lingala.zip4j.exception.ZipException.Type.WRONG_PASSWORD) {
                    throw WrongPasswordException("Wrong password for ZIP archive")
                }
                throw CorruptedArchiveException("Corrupted ZIP entry '${header.fileName}': ${e.message}", e)
            } catch (e: ArchiveEngineException) {
                throw e
            } catch (e: SecurityException) {
                resolvedTarget.delete()
                throw e
            } catch (e: Exception) {
                resolvedTarget.delete()
                throw CorruptedArchiveException("Failed extracting '${header.fileName}': ${e.message}", e)
            }

            extractedCount++
            emitProgress(onProgress, writtenBytes, totalBytes, extractedCount, totalEntries, header.fileName, startTime)
        }
        return extractedCount to writtenBytes
    }

    private suspend fun extractWithCommonsCompress(
        file: File,
        format: ArchiveFormat,
        request: ExtractionRequest,
        pauseController: PauseController,
        budgetGuard: ArchiveBudgetGuard,
        sourceBytes: Long,
        onConflict: (File) -> ConflictPolicy,
        onProgress: (OperationProgress) -> Unit
    ): Pair<Int, Long> {
        val startTime = System.currentTimeMillis()
        val buffer = ByteArray(64 * 1024)
        var extractedCount = 0
        var writtenBytes = 0L

        if (format in setOf(ArchiveFormat.GZ, ArchiveFormat.BZ2, ArchiveFormat.XZ, ArchiveFormat.Z, ArchiveFormat.LZMA, ArchiveFormat.ZSTD)) {
            pauseController.awaitIfPaused()
            val innerName = file.name.substringBeforeLast('.').ifEmpty { "${file.name}.extracted" }
            val safeTarget = PathSecurityGuard.resolveSafeTargetFile(request.destinationDir, innerName)
            val resolved = resolveConflictTarget(safeTarget, onConflict) ?: return 0 to 0L
            resolved.parentFile?.mkdirs()

            try {
                openSingleDecompressor(file, format).use { input ->
                    BufferedOutputStream(FileOutputStream(resolved), 64 * 1024).use { out ->
                        while (true) {
                            pauseController.awaitIfPaused()
                            val n = input.read(buffer)
                            if (n <= 0) break
                            budgetGuard.recordBytesWritten(n.toLong(), sourceBytes)
                            out.write(buffer, 0, n)
                            writtenBytes += n
                            emitProgress(onProgress, writtenBytes, sourceBytes * 2, 0, 1, innerName, startTime)
                        }
                    }
                }
            } catch (e: SecurityException) {
                resolved.delete()
                throw e
            } catch (e: ArchiveEngineException) {
                resolved.delete()
                throw e
            } catch (e: Exception) {
                resolved.delete()
                throw CorruptedArchiveException("Corrupted ${format.displayName}: ${e.message}", e)
            }
            return 1 to writtenBytes
        }

        val archiveInputStream = when (format) {
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TGZ,
            ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZSTD -> openTarInputStream(file, format)
            ArchiveFormat.CPIO -> CpioArchiveInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024))
            ArchiveFormat.ARJ -> ArjArchiveInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024))
            else -> throw UnsupportedArchiveException("Unsupported format: $format")
        }

        val selected = request.selectedEntryPaths
        try {
            archiveInputStream.use { ais ->
                var entry: ArchiveEntry? = ais.nextEntry
                while (entry != null) {
                    pauseController.awaitIfPaused()
                    val cleanPath = PathSecurityGuard.sanitizeEntryRelativePath(entry.name)
                    if (cleanPath.isNotEmpty() &&
                        (selected == null || cleanPath in selected || selected.any { sel -> cleanPath.startsWith("$sel/") })
                    ) {
                        budgetGuard.registerEntry(entry.size)
                        val safeTarget = PathSecurityGuard.resolveSafeTargetFile(request.destinationDir, entry.name)
                        if (entry.isDirectory) {
                            safeTarget.mkdirs()
                            extractedCount++
                        } else {
                            val resolved = resolveConflictTarget(safeTarget, onConflict)
                            if (resolved != null) {
                                resolved.parentFile?.mkdirs()
                                BufferedOutputStream(FileOutputStream(resolved), 64 * 1024).use { out ->
                                    while (true) {
                                        pauseController.awaitIfPaused()
                                        val n = ais.read(buffer)
                                        if (n <= 0) break
                                        budgetGuard.recordBytesWritten(n.toLong(), sourceBytes)
                                        out.write(buffer, 0, n)
                                        writtenBytes += n
                                    }
                                }
                            }
                            extractedCount++
                            emitProgress(onProgress, writtenBytes, sourceBytes * 2, extractedCount, extractedCount + 1, cleanPath, startTime)
                        }
                    }
                    entry = ais.nextEntry
                }
            }
        } catch (e: SecurityException) {
            throw e
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: Exception) {
            throw CorruptedArchiveException("Corrupted ${format.displayName} archive: ${e.message}", e)
        }
        return extractedCount to writtenBytes
    }

    private suspend fun extractWithSevenZip(
        file: File,
        format: ArchiveFormat,
        request: ExtractionRequest,
        pauseController: PauseController,
        budgetGuard: ArchiveBudgetGuard,
        sourceBytes: Long,
        onConflict: (File) -> ConflictPolicy,
        onProgress: (OperationProgress) -> Unit
    ): Pair<Int, Long> {
        if (!ensureSevenZipInitialized()) {
            if (format == ArchiveFormat.SEVEN_Z) {
                return extractSevenZWithCommons(file, request, pauseController, budgetGuard, sourceBytes, onConflict, onProgress)
            }
            throw UnsupportedArchiveException("Native 7-Zip engine unavailable for ${format.displayName}")
        }

        val startTime = System.currentTimeMillis()
        var extractedCount = 0
        var writtenBytes = 0L

        val volumeCallback = VolumeOpenCallback(file, request.password)
        val raf = RandomAccessFile(file, "r")
        try {
            raf.use {
                val inArchive = SevenZip.openInArchive(
                    mapToSevenZipFormat(format),
                    RandomAccessFileInStream(raf),
                    volumeCallback
                )
                inArchive.use { archive ->
                    val simple = archive.simpleInterface
                    val items: Array<ISimpleInArchiveItem> = simple.archiveItems
                    val selected = request.selectedEntryPaths
                    val targetItems = items.filter { item ->
                        val clean = PathSecurityGuard.sanitizeEntryRelativePath(item.path ?: "")
                        clean.isNotEmpty() && (selected == null || clean in selected || selected.any { sel -> clean.startsWith("$sel/") })
                    }

                    val totalBytes = targetItems.sumOf { (it.size ?: 0L).coerceAtLeast(0L) }
                    val totalEntries = targetItems.size
                    val indices = targetItems.map { it.itemIndex }.toIntArray()

                    if (indices.isEmpty()) return 0 to 0L

                    val extractCallback = object : IArchiveExtractCallback, ICryptoGetTextPassword {
                        private var currentOut: BufferedOutputStream? = null
                        private var currentFile: File? = null
                        private var currentSkip = false
                        private var currentEntryPath = ""

                        override fun setTotal(total: Long) {}
                        override fun setCompleted(complete: Long) {}

                        override fun getStream(index: Int, extractAskMode: ExtractAskMode): ISequentialOutStream? {
                            currentOut?.close()
                            currentOut = null
                            currentSkip = false

                            if (pauseController.isCancelled) {
                                throw SevenZipException("Cancelled")
                            }
                            while (pauseController.isPaused && !pauseController.isCancelled) {
                                Thread.sleep(100)
                            }

                            val item = archive.simpleInterface.getArchiveItem(index)
                            currentEntryPath = item.path ?: ""
                            if (extractAskMode != ExtractAskMode.EXTRACT) return null

                            budgetGuard.registerEntry(item.size ?: -1L)
                            val safeTarget = PathSecurityGuard.resolveSafeTargetFile(request.destinationDir, currentEntryPath)
                            if (item.isFolder) {
                                safeTarget.mkdirs()
                                extractedCount++
                                return null
                            }

                            val resolved = resolveConflictTarget(safeTarget, onConflict)
                            if (resolved == null) {
                                currentSkip = true
                                return null
                            }
                            resolved.parentFile?.mkdirs()
                            currentFile = resolved
                            val outStream = BufferedOutputStream(FileOutputStream(resolved), 64 * 1024)
                            currentOut = outStream

                            return ISequentialOutStream { data ->
                                if (pauseController.isCancelled) throw SevenZipException("Cancelled")
                                budgetGuard.recordBytesWritten(data.size.toLong(), sourceBytes)
                                outStream.write(data)
                                writtenBytes += data.size
                                data.size
                            }
                        }

                        override fun prepareOperation(extractAskMode: ExtractAskMode) {}

                        override fun setOperationResult(extractOperationResult: ExtractOperationResult) {
                            currentOut?.close()
                            currentOut = null
                            if (!currentSkip && extractOperationResult != ExtractOperationResult.OK) {
                                currentFile?.delete()
                                when (extractOperationResult) {
                                    ExtractOperationResult.WRONG_PASSWORD ->
                                        throw WrongPasswordException("Wrong password for ${format.displayName}")
                                    ExtractOperationResult.CRCERROR,
                                    ExtractOperationResult.DATAERROR,
                                    ExtractOperationResult.UNEXPECTED_END ->
                                        throw CorruptedArchiveException("Corrupted data in '$currentEntryPath' ($extractOperationResult)")
                                    else ->
                                        throw CorruptedArchiveException("Extraction failed for '$currentEntryPath': $extractOperationResult")
                                }
                            }
                            extractedCount++
                            emitProgress(onProgress, writtenBytes, totalBytes, extractedCount, totalEntries, currentEntryPath, startTime)
                        }

                        override fun cryptoGetTextPassword(): String {
                            return request.password ?: throw PasswordRequiredException("Password required for ${format.displayName}")
                        }
                    }

                    archive.extract(indices, false, extractCallback)
                }
            }
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: SecurityException) {
            throw e
        } catch (e: SevenZipException) {
            val cause = e.cause
            if (cause is ArchiveEngineException) throw cause
            if (cause is SecurityException) throw cause
            if (pauseController.isCancelled) throw ArchiveCancelledException()
            val msg = e.message.orEmpty()
            if (msg.contains("password", ignoreCase = true)) {
                if (request.password.isNullOrEmpty()) throw PasswordRequiredException() else throw WrongPasswordException()
            }
            throw CorruptedArchiveException("7-Zip extraction error: ${e.message}", e)
        }
        return extractedCount to writtenBytes
    }

    private suspend fun extractSevenZWithCommons(
        file: File,
        request: ExtractionRequest,
        pauseController: PauseController,
        budgetGuard: ArchiveBudgetGuard,
        sourceBytes: Long,
        onConflict: (File) -> ConflictPolicy,
        onProgress: (OperationProgress) -> Unit
    ): Pair<Int, Long> {
        val startTime = System.currentTimeMillis()
        var extractedCount = 0
        var writtenBytes = 0L
        val buffer = ByteArray(64 * 1024)
        val selected = request.selectedEntryPaths

        val builder = SevenZFile.builder().setFile(file)
        if (!request.password.isNullOrEmpty()) builder.setPassword(request.password.toCharArray())

        try {
            builder.get().use { sz ->
                var entry: SevenZArchiveEntry? = sz.nextEntry
                while (entry != null) {
                    pauseController.awaitIfPaused()
                    val clean = PathSecurityGuard.sanitizeEntryRelativePath(entry.name)
                    if (clean.isNotEmpty() && (selected == null || clean in selected || selected.any { sel -> clean.startsWith("$sel/") })) {
                        budgetGuard.registerEntry(entry.size)
                        val safeTarget = PathSecurityGuard.resolveSafeTargetFile(request.destinationDir, entry.name)
                        if (entry.isDirectory) {
                            safeTarget.mkdirs()
                            extractedCount++
                        } else {
                            val resolved = resolveConflictTarget(safeTarget, onConflict)
                            if (resolved != null) {
                                resolved.parentFile?.mkdirs()
                                BufferedOutputStream(FileOutputStream(resolved), 64 * 1024).use { out ->
                                    while (true) {
                                        pauseController.awaitIfPaused()
                                        val n = sz.read(buffer)
                                        if (n <= 0) break
                                        budgetGuard.recordBytesWritten(n.toLong(), sourceBytes)
                                        out.write(buffer, 0, n)
                                        writtenBytes += n
                                    }
                                }
                            }
                            extractedCount++
                            emitProgress(onProgress, writtenBytes, sourceBytes * 2, extractedCount, extractedCount + 1, clean, startTime)
                        }
                    }
                    entry = sz.nextEntry
                }
            }
        } catch (e: SecurityException) {
            throw e
        } catch (e: ArchiveEngineException) {
            throw e
        } catch (e: Exception) {
            throw CorruptedArchiveException("Corrupted 7Z archive: ${e.message}", e)
        }
        return extractedCount to writtenBytes
    }

    // --- Stream & utility helpers ---

    private fun openTarInputStream(file: File, format: ArchiveFormat): TarArchiveInputStream {
        val raw = BufferedInputStream(FileInputStream(file), 64 * 1024)
        val wrapped: InputStream = when (format) {
            ArchiveFormat.TAR_GZ, ArchiveFormat.TGZ -> GzipCompressorInputStream(raw)
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorInputStream(raw)
            ArchiveFormat.TAR_XZ -> XZCompressorInputStream(raw)
            ArchiveFormat.TAR_ZSTD -> ZstdInputStream(raw)
            else -> raw
        }
        return TarArchiveInputStream(wrapped, StandardCharsets.UTF_8.name())
    }

    private fun openSingleDecompressor(file: File, format: ArchiveFormat): InputStream {
        val raw = BufferedInputStream(FileInputStream(file), 64 * 1024)
        return when (format) {
            ArchiveFormat.GZ -> GzipCompressorInputStream(raw)
            ArchiveFormat.BZ2 -> BZip2CompressorInputStream(raw)
            ArchiveFormat.XZ -> XZCompressorInputStream(raw)
            ArchiveFormat.Z -> ZCompressorInputStream(raw)
            ArchiveFormat.LZMA -> LZMACompressorInputStream(raw)
            ArchiveFormat.ZSTD -> ZstdInputStream(raw)
            else -> raw
        }
    }

    private fun resolveEffectiveArchiveFile(file: File, multiPart: MultiPartAnalysis): File {
        if (!multiPart.isMultiPart) return file
        return when (multiPart.kind) {
            MultiPartKind.ZIP_SPLIT -> multiPart.parts.firstOrNull { it.name.endsWith(".zip", true) } ?: file
            MultiPartKind.RAR_LEGACY -> multiPart.parts.firstOrNull { it.name.endsWith(".rar", true) } ?: file
            MultiPartKind.RAR_PART -> multiPart.parts.firstOrNull() ?: file
            else -> file
        }
    }

    private fun mergeSplitVolumesToTemp(primary: File, parts: List<File>): File {
        val temp = File.createTempFile("mamo_split_", "_" + primary.name.substringBeforeLast('.'))
        BufferedOutputStream(FileOutputStream(temp), 128 * 1024).use { out ->
            val buf = ByteArray(128 * 1024)
            for (part in parts) {
                FileInputStream(part).use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
        }
        return temp
    }

    private fun mapToSevenZipFormat(format: ArchiveFormat): net.sf.sevenzipjbinding.ArchiveFormat? {
        return when (format) {
            ArchiveFormat.RAR -> net.sf.sevenzipjbinding.ArchiveFormat.RAR
            ArchiveFormat.RAR5 -> net.sf.sevenzipjbinding.ArchiveFormat.RAR5
            ArchiveFormat.SEVEN_Z -> net.sf.sevenzipjbinding.ArchiveFormat.SEVEN_ZIP
            ArchiveFormat.ISO -> net.sf.sevenzipjbinding.ArchiveFormat.ISO
            ArchiveFormat.CAB -> net.sf.sevenzipjbinding.ArchiveFormat.CAB
            ArchiveFormat.ARJ -> net.sf.sevenzipjbinding.ArchiveFormat.ARJ
            ArchiveFormat.LZH -> net.sf.sevenzipjbinding.ArchiveFormat.LZH
            ArchiveFormat.WIM -> net.sf.sevenzipjbinding.ArchiveFormat.WIM
            ArchiveFormat.DMG -> null // Auto-detected by 7-Zip engine (HFS+/UDIF/XAR)
            else -> null
        }
    }

    private fun resolveConflictTarget(target: File, onConflict: (File) -> ConflictPolicy): File? {
        if (!target.exists()) return target
        return when (onConflict(target)) {
            ConflictPolicy.OVERWRITE -> target
            ConflictPolicy.SKIP -> null
            ConflictPolicy.RENAME, ConflictPolicy.ASK -> uniqueFileName(target)
        }
    }

    private fun uniqueFileName(target: File): File {
        val parent = target.parentFile ?: return target
        val base = target.nameWithoutExtension
        val ext = target.extension
        var index = 1
        while (true) {
            val candidateName = if (ext.isNotEmpty()) "${base}_($index).$ext" else "${base}_($index)"
            val candidate = File(parent, candidateName)
            if (!candidate.exists()) return candidate
            index++
        }
    }

    private fun collectFilesRecursively(roots: List<File>): List<Pair<String, File>> {
        val collected = mutableListOf<Pair<String, File>>()
        fun walk(basePrefix: String, current: File) {
            val rel = if (basePrefix.isEmpty()) current.name else "$basePrefix/${current.name}"
            collected.add(rel to current)
            if (current.isDirectory) {
                current.listFiles()?.sortedBy { it.name }?.forEach { child ->
                    walk(rel, child)
                }
            }
        }
        roots.forEach { walk("", it) }
        return collected
    }

    private fun looksLikeArchiveByName(name: String): Boolean {
        val lower = name.lowercase()
        return archiveExtensions.any { ext -> lower.endsWith(".$ext") } ||
            lower.endsWith(".tar.gz") || lower.endsWith(".tar.bz2") ||
            lower.endsWith(".tar.xz") || lower.endsWith(".tar.zst")
    }

    private fun emitProgress(
        onProgress: (OperationProgress) -> Unit,
        processedBytes: Long,
        totalBytes: Long,
        processedEntries: Int,
        totalEntries: Int,
        currentName: String,
        startTimeMs: Long
    ) {
        val elapsed = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)
        val eta = if (processedBytes > 0 && totalBytes > processedBytes) {
            val rate = processedBytes.toDouble() / elapsed.toDouble()
            ((totalBytes - processedBytes) / rate).toLong()
        } else null
        onProgress(
            OperationProgress(
                state = OperationState.RUNNING,
                processedBytes = processedBytes,
                totalBytes = totalBytes,
                processedEntries = processedEntries,
                totalEntries = totalEntries,
                currentEntryName = currentName,
                etaMillis = eta
            )
        )
    }

    private class VolumeOpenCallback(
        private val baseFile: File,
        private val password: String?
    ) : IArchiveOpenCallback, IArchiveOpenVolumeCallback, ICryptoGetTextPassword {
        private val openedStreams = mutableListOf<RandomAccessFile>()

        override fun setTotal(files: Long?, bytes: Long?) {}
        override fun setCompleted(files: Long?, bytes: Long?) {}

        override fun getProperty(propID: PropID): Any? {
            return when (propID) {
                PropID.NAME -> baseFile.absolutePath
                else -> null
            }
        }

        override fun getStream(filename: String): IInStream? {
            val candidate = File(filename).takeIf { it.exists() }
                ?: File(baseFile.parentFile, File(filename).name).takeIf { it.exists() }
                ?: return null
            val raf = RandomAccessFile(candidate, "r")
            openedStreams.add(raf)
            return RandomAccessFileInStream(raf)
        }

        override fun cryptoGetTextPassword(): String {
            return password ?: throw PasswordRequiredException("Archive requires a password")
        }
    }
}
