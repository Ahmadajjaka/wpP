package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val uriOrPath: String,
    val displayName: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val operationType: String, // EXTRACT, COMPRESS, CONVERT, SMART_EXTRACT, COPY, MOVE, DELETE, RESTORE
    val status: String, // SUCCESS, FAILED, CANCELLED
    val outputUriOrPath: String,
    val outputSizeBytes: Long,
    val details: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "trash")
data class TrashEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalName: String,
    val originalParentUriOrPath: String,
    val trashFilePath: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val themeMode: String = "SYSTEM", // SYSTEM, DARK, LIGHT
    val languageMode: String = "SYSTEM", // SYSTEM, AR, EN
    val showHiddenFiles: Boolean = false,
    val largeFileThresholdMb: Int = 50,
    val defaultExtractToSubfolder: Boolean = true,
    val maxExtractSizeMb: Int = 2048,
    val maxNestedDepth: Int = 5
)

@Entity(tableName = "saf_roots")
data class SafRootEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val isSdCard: Boolean,
    val addedAt: Long = System.currentTimeMillis()
)
