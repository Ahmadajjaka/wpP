package com.example.core.archive

import com.example.core.recognition.FileRecognizer
import com.example.core.recognition.RecognizedFile
import com.example.core.security.ArchiveSafetyLimits
import com.example.core.security.ZipBombException
import java.io.File

data class SmartInspectionReport(
    val sourceFile: File,
    val recognized: RecognizedFile,
    val archiveInspection: ArchiveInspectionResult?,
    val nestedArchiveEntries: List<ArchiveEntryNode>
)

data class SmartExtractionResult(
    val rootOutputDir: File,
    val totalExtractedFiles: Int,
    val totalExtractedBytes: Long,
    val nestedArchivesExtracted: Int,
    val maxDepthReached: Int,
    val warnings: List<String>
)

object SmartExtractorEngine {

    fun analyzeFile(file: File, password: String? = null): SmartInspectionReport {
        val recognized = FileRecognizer.inspectFile(file)
        val inspection = if (recognized.isArchive) {
            runCatching { UniversalArchiveEngine.inspectArchive(file, password) }.getOrNull()
        } else null
        val nested = inspection?.entries?.filter { it.isNestedArchive }.orEmpty()
        return SmartInspectionReport(
            sourceFile = file,
            recognized = recognized,
            archiveInspection = inspection,
            nestedArchiveEntries = nested
        )
    }

    suspend fun extractAllNestedArchives(
        archiveFile: File,
        destinationDir: File,
        password: String? = null,
        selectedEntries: Set<String>? = null,
        safetyLimits: ArchiveSafetyLimits = ArchiveSafetyLimits(),
        pauseController: PauseController = PauseController(),
        onProgress: (OperationProgress) -> Unit = {}
    ): SmartExtractionResult {
        var totalFiles = 0
        var totalBytes = 0L
        var nestedCount = 0
        var maxDepth = 0
        val warnings = mutableListOf<String>()

        suspend fun unpackRecursive(
            currentArchive: File,
            targetDir: File,
            depth: Int,
            filterEntries: Set<String>?
        ) {
            if (depth > safetyLimits.maxNestedDepth) {
                throw ZipBombException("Recursive archive nesting exceeded safety limit (${safetyLimits.maxNestedDepth}).")
            }
            if (depth > maxDepth) maxDepth = depth

            val outcome = UniversalArchiveEngine.extractArchive(
                request = ExtractionRequest(
                    archiveFile = currentArchive,
                    destinationDir = targetDir,
                    selectedEntryPaths = filterEntries,
                    password = password,
                    conflictPolicy = ConflictPolicy.RENAME,
                    safetyLimits = safetyLimits
                ),
                pauseController = pauseController,
                onProgress = onProgress
            )
            totalFiles += outcome.extractedFilesCount
            totalBytes += outcome.totalExtractedBytes
            warnings.addAll(outcome.warnings)

            // Scan newly extracted directory for nested archives
            val children = targetDir.walkTopDown().filter { it.isFile }.toList()
            for (child in children) {
                pauseController.awaitIfPaused()
                val recognized = runCatching { FileRecognizer.inspectFile(child) }.getOrNull()
                if (recognized?.isArchive == true && recognized.category == com.example.core.recognition.FileCategory.ARCHIVE) {
                    val nestedOutDir = File(child.parentFile, child.nameWithoutExtension + "_extracted")
                    if (!nestedOutDir.exists()) {
                        nestedCount++
                        runCatching {
                            unpackRecursive(child, nestedOutDir, depth + 1, null)
                        }.onFailure { err ->
                            if (err is ZipBombException || err is SecurityException) throw err
                            warnings.add("Skipped nested archive ${child.name}: ${err.message}")
                        }
                    }
                }
            }
        }

        unpackRecursive(archiveFile, destinationDir, 0, selectedEntries)

        return SmartExtractionResult(
            rootOutputDir = destinationDir,
            totalExtractedFiles = totalFiles,
            totalExtractedBytes = totalBytes,
            nestedArchivesExtracted = nestedCount,
            maxDepthReached = maxDepth,
            warnings = warnings.distinct()
        )
    }
}
