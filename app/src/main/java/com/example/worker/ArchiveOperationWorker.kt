package com.example.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.example.MamoFilesApp
import com.example.core.archive.*
import com.example.core.security.ArchiveSafetyLimits
import com.example.data.db.MamoDatabase
import com.example.data.db.MamoRepository
import java.io.File
import java.util.UUID

/**
 * WorkManager foreground worker for executing heavy archive extractions in the background
 * with persistent notification progress and Room history logging.
 */
class ArchiveOperationWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val archivePath = inputData.getString(KEY_ARCHIVE_PATH) ?: return Result.failure()
        val destPath = inputData.getString(KEY_DEST_PATH) ?: return Result.failure()
        val password = inputData.getString(KEY_PASSWORD)
        val smartNested = inputData.getBoolean(KEY_SMART_NESTED, false)

        val archiveFile = File(archivePath)
        val destDir = File(destPath)
        if (!archiveFile.exists()) return Result.failure()

        setForeground(createForegroundInfo(archiveFile.name, 0))

        val repo = MamoRepository(MamoDatabase.getInstance(applicationContext))
        val settings = repo.getSettingsOnce()
        val limits = ArchiveSafetyLimits(
            maxTotalUncompressedBytes = settings.maxExtractSizeMb.toLong() * 1024L * 1024L,
            maxNestedDepth = settings.maxNestedDepth
        )

        return try {
            if (smartNested) {
                val res = SmartExtractorEngine.extractAllNestedArchives(
                    archiveFile = archiveFile,
                    destinationDir = destDir,
                    password = password,
                    safetyLimits = limits,
                    onProgress = { prog ->
                        setProgressAsync(
                            workDataOf(
                                KEY_PROGRESS_PERCENT to (prog.percent * 100).toInt(),
                                KEY_CURRENT_ENTRY to prog.currentEntryName
                            )
                        )
                    }
                )
                repo.addHistory(
                    fileName = archiveFile.name,
                    operationType = "SMART_EXTRACT",
                    status = "SUCCESS",
                    outputUriOrPath = destDir.absolutePath,
                    outputSizeBytes = res.totalExtractedBytes,
                    details = "${res.totalExtractedFiles} files • ${res.nestedArchivesExtracted} nested"
                )
            } else {
                val outcome = UniversalArchiveEngine.extractArchive(
                    request = ExtractionRequest(
                        archiveFile = archiveFile,
                        destinationDir = destDir,
                        password = password,
                        conflictPolicy = ConflictPolicy.RENAME,
                        safetyLimits = limits
                    ),
                    onProgress = { prog ->
                        setProgressAsync(
                            workDataOf(
                                KEY_PROGRESS_PERCENT to (prog.percent * 100).toInt(),
                                KEY_CURRENT_ENTRY to prog.currentEntryName
                            )
                        )
                    }
                )
                repo.addHistory(
                    fileName = archiveFile.name,
                    operationType = "EXTRACT",
                    status = "SUCCESS",
                    outputUriOrPath = destDir.absolutePath,
                    outputSizeBytes = outcome.totalExtractedBytes,
                    details = "${outcome.format.displayName} • ${outcome.extractedFilesCount} files"
                )
            }
            Result.success(workDataOf(KEY_DEST_PATH to destDir.absolutePath))
        } catch (e: Exception) {
            repo.addHistory(
                fileName = archiveFile.name,
                operationType = if (smartNested) "SMART_EXTRACT" else "EXTRACT",
                status = "FAILED",
                outputUriOrPath = destDir.absolutePath,
                outputSizeBytes = 0L,
                details = e.message ?: "Background extraction failed"
            )
            Result.failure(workDataOf(KEY_ERROR to (e.message ?: "Extraction failed")))
        }
    }

    private fun createForegroundInfo(title: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, MamoFilesApp.CHANNEL_OPERATIONS)
            .setContentTitle("MAMO Files")
            .setContentText(title)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, progress, progress == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_ARCHIVE_PATH = "archive_path"
        const val KEY_DEST_PATH = "dest_path"
        const val KEY_PASSWORD = "password"
        const val KEY_SMART_NESTED = "smart_nested"
        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_CURRENT_ENTRY = "current_entry"
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_ID = 4101

        fun enqueueExtraction(
            context: Context,
            archiveFile: File,
            destDir: File,
            password: String? = null,
            smartNested: Boolean = false
        ): UUID {
            val req = OneTimeWorkRequestBuilder<ArchiveOperationWorker>()
                .setInputData(
                    workDataOf(
                        KEY_ARCHIVE_PATH to archiveFile.absolutePath,
                        KEY_DEST_PATH to destDir.absolutePath,
                        KEY_PASSWORD to password,
                        KEY_SMART_NESTED to smartNested
                    )
                )
                .build()
            WorkManager.getInstance(context).enqueue(req)
            return req.id
        }
    }
}
