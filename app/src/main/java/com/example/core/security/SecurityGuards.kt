package com.example.core.security

import java.io.File

/**
 * Prevents Zip Slip, Path Traversal, null-byte injection, and absolute root escape
 * during extraction of any archive format.
 */
object PathSecurityGuard {

    class PathTraversalException(message: String) : SecurityException(message)

    fun sanitizeEntryRelativePath(rawEntryPath: String): String {
        val normalizedSlashes = rawEntryPath.replace('\\', '/').trim()
        if (normalizedSlashes.contains('\u0000')) {
            throw PathTraversalException("Null byte detected in archive entry: $rawEntryPath")
        }
        val strippedRoot = normalizedSlashes.trimStart('/')
        val segments = strippedRoot.split('/')
            .filter { it.isNotEmpty() && it != "." }

        for (segment in segments) {
            if (segment == ".." || segment.contains(":")) {
                throw PathTraversalException("Unsafe path traversal segment '$segment' in: $rawEntryPath")
            }
        }
        return segments.joinToString("/")
    }

    fun resolveSafeTargetFile(destinationDir: File, rawEntryPath: String): File {
        val sanitizedRelative = sanitizeEntryRelativePath(rawEntryPath)
        val canonicalRoot = destinationDir.canonicalFile
        if (sanitizedRelative.isEmpty()) {
            return canonicalRoot
        }
        val candidate = File(canonicalRoot, sanitizedRelative).canonicalFile
        val rootPathWithSep = canonicalRoot.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        if (candidate.path != canonicalRoot.path && !candidate.path.startsWith(rootPathWithSep)) {
            throw PathTraversalException("Zip Slip blocked: $rawEntryPath escapes ${canonicalRoot.path}")
        }
        return candidate
    }
}

/**
 * Protects device storage & memory against Zip Bombs, excessive entry counts,
 * and runaway recursive nested archives.
 */
data class ArchiveSafetyLimits(
    val maxTotalUncompressedBytes: Long = 2L * 1024L * 1024L * 1024L, // 2 GB default
    val maxEntryCount: Int = 50_000,
    val maxCompressionRatio: Double = 1000.0,
    val minCompressedBytesForRatioCheck: Long = 20L * 1024L * 1024L, // check ratio once >20MB written
    val maxNestedDepth: Int = 5
)

class ZipBombException(message: String) : SecurityException(message)

class ArchiveBudgetGuard(
    private val limits: ArchiveSafetyLimits = ArchiveSafetyLimits()
) {
    private var totalWrittenBytes: Long = 0L
    private var entryCount: Int = 0

    fun registerEntry(declaredUncompressedSize: Long = -1L) {
        entryCount++
        if (entryCount > limits.maxEntryCount) {
            throw ZipBombException("Archive exceeds max allowed entries (${limits.maxEntryCount}).")
        }
        if (declaredUncompressedSize > 0 &&
            totalWrittenBytes + declaredUncompressedSize > limits.maxTotalUncompressedBytes
        ) {
            throw ZipBombException("Archive uncompressed size exceeds safety limit (${limits.maxTotalUncompressedBytes / (1024 * 1024)} MB).")
        }
    }

    fun recordBytesWritten(deltaBytes: Long, archiveSourceBytes: Long) {
        if (deltaBytes <= 0) return
        totalWrittenBytes += deltaBytes
        if (totalWrittenBytes > limits.maxTotalUncompressedBytes) {
            throw ZipBombException("Extraction aborted: total bytes exceeded ${limits.maxTotalUncompressedBytes / (1024 * 1024)} MB limit.")
        }
        if (archiveSourceBytes > 0 && totalWrittenBytes > limits.minCompressedBytesForRatioCheck) {
            val ratio = totalWrittenBytes.toDouble() / archiveSourceBytes.coerceAtLeast(1L).toDouble()
            if (ratio > limits.maxCompressionRatio) {
                throw ZipBombException("Suspicious compression ratio (${"%.1f".format(ratio)}:1) blocked as potential Zip Bomb.")
            }
        }
    }

    fun validateNestedDepth(depth: Int) {
        if (depth > limits.maxNestedDepth) {
            throw ZipBombException("Nested archive depth ($depth) exceeds limit (${limits.maxNestedDepth}).")
        }
    }

    fun currentTotalWritten(): Long = totalWrittenBytes
}

/**
 * Flags executable, installer, or script payloads inside archives or explorer
 * so users receive explicit warnings and files are never auto-executed.
 */
object FileThreatInspector {
    private val highRiskExtensions = setOf(
        "apk", "xapk", "apks", "aab", "exe", "msi", "bat", "cmd",
        "sh", "elf", "so", "dex", "jar", "vbs", "ps1", "scr", "com"
    )

    enum class RiskLevel { SAFE, CAUTION, EXECUTABLE_WARNING }

    data class ThreatAssessment(
        val level: RiskLevel,
        val reasonKey: String
    )

    fun assess(fileName: String, magicMime: String? = null): ThreatAssessment {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in highRiskExtensions ||
            magicMime == "application/vnd.android.package-archive" ||
            magicMime == "application/x-dosexec" ||
            magicMime == "application/x-executable"
        ) {
            return ThreatAssessment(
                RiskLevel.EXECUTABLE_WARNING,
                "executable_warning"
            )
        }
        if (ext == "js" || ext == "html" || ext == "htm" || ext == "svg") {
            return ThreatAssessment(RiskLevel.CAUTION, "script_caution")
        }
        return ThreatAssessment(RiskLevel.SAFE, "safe")
    }
}
