package com.example.core.archive

import com.example.core.security.ArchiveSafetyLimits
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

enum class ArchiveFormat(
    val displayName: String,
    val extension: String,
    val supportsCreation: Boolean,
    val supportsPassword: Boolean
) {
    ZIP("ZIP", "zip", true, true),
    RAR("RAR", "rar", false, true),
    RAR5("RAR5", "rar", false, true),
    SEVEN_Z("7Z", "7z", true, false),
    TAR("TAR", "tar", true, false),
    GZ("GZ", "gz", true, false),
    TAR_GZ("TAR.GZ", "tar.gz", true, false),
    TGZ("TGZ", "tgz", true, false),
    BZ2("BZ2", "bz2", true, false),
    TAR_BZ2("TAR.BZ2", "tar.bz2", true, false),
    XZ("XZ", "xz", true, false),
    TAR_XZ("TAR.XZ", "tar.xz", true, false),
    Z("Z", "z", false, false),
    ISO("ISO", "iso", false, false),
    CAB("CAB", "cab", false, false),
    ARJ("ARJ", "arj", false, false),
    LZH("LZH", "lzh", false, false),
    LZMA("LZMA", "lzma", false, false),
    ZSTD("ZSTD", "zst", true, false),
    TAR_ZSTD("TAR.ZST", "tar.zst", true, false),
    CPIO("CPIO", "cpio", false, false),
    WIM("WIM", "wim", false, false),
    DMG("DMG", "dmg", false, false),
    XAPK("XAPK", "xapk", false, false),
    APKS("APKS", "apks", false, false),
    AAB("AAB", "aab", false, false);

    companion object {
        val creatableFormats: List<ArchiveFormat> = entries.filter { it.supportsCreation }
    }
}

data class ArchiveEntryNode(
    val path: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val lastModified: Long,
    val isEncrypted: Boolean,
    val crc: String = "",
    val isNestedArchive: Boolean = false
)

data class ArchiveInspectionResult(
    val format: ArchiveFormat,
    val archiveName: String,
    val archiveSizeBytes: Long,
    val totalUncompressedBytes: Long,
    val fileCount: Int,
    val folderCount: Int,
    val nestedArchiveCount: Int,
    val isEncrypted: Boolean,
    val isMultiPart: Boolean,
    val multiPartFiles: List<File>,
    val entries: List<ArchiveEntryNode>,
    val warnings: List<String> = emptyList()
)

enum class ConflictPolicy {
    ASK, RENAME, SKIP, OVERWRITE
}

enum class CompressionLevelOption {
    STORE, FAST, NORMAL, MAXIMUM
}

enum class OperationState {
    IDLE, RUNNING, PAUSED, SUCCEEDED, FAILED, CANCELLED
}

data class OperationProgress(
    val state: OperationState = OperationState.IDLE,
    val processedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val processedEntries: Int = 0,
    val totalEntries: Int = 0,
    val currentEntryName: String = "",
    val etaMillis: Long? = null,
    val errorMessage: String? = null
) {
    val percent: Float
        get() = when {
            state == OperationState.SUCCEEDED -> 1f
            totalBytes > 0L -> (processedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalEntries > 0 -> (processedEntries.toFloat() / totalEntries.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

class PauseController {
    private val _paused = MutableStateFlow(false)
    private val _cancelled = MutableStateFlow(false)

    val isPaused: Boolean get() = _paused.value
    val isCancelled: Boolean get() = _cancelled.value

    fun pause() { _paused.value = true }
    fun resume() { _paused.value = false }
    fun cancel() {
        _cancelled.value = true
        _paused.value = false
    }

    suspend fun awaitIfPaused() {
        while (_paused.value && !_cancelled.value) {
            kotlinx.coroutines.delay(120)
        }
        if (_cancelled.value) {
            throw ArchiveCancelledException()
        }
    }
}

sealed class ArchiveEngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
class PasswordRequiredException(message: String = "Archive requires a password") : ArchiveEngineException(message)
class WrongPasswordException(message: String = "Incorrect archive password") : ArchiveEngineException(message)
class CorruptedArchiveException(message: String, cause: Throwable? = null) : ArchiveEngineException(message, cause)
class MissingVolumeException(message: String) : ArchiveEngineException(message)
class UnsupportedArchiveException(message: String) : ArchiveEngineException(message)
class ArchiveCancelledException : ArchiveEngineException("Operation cancelled by user")

data class ExtractionRequest(
    val archiveFile: File,
    val destinationDir: File,
    val selectedEntryPaths: Set<String>? = null, // null = extract all
    val password: String? = null,
    val conflictPolicy: ConflictPolicy = ConflictPolicy.RENAME,
    val safetyLimits: ArchiveSafetyLimits = ArchiveSafetyLimits()
)

data class ExtractionOutcome(
    val format: ArchiveFormat,
    val destinationDir: File,
    val extractedFilesCount: Int,
    val totalExtractedBytes: Long,
    val warnings: List<String> = emptyList()
)

data class CompressionRequest(
    val sourceFiles: List<File>,
    val outputFile: File,
    val format: ArchiveFormat,
    val level: CompressionLevelOption = CompressionLevelOption.NORMAL,
    val password: String? = null
)
