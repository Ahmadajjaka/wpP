package com.example.data.db

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class MamoRepository(private val db: MamoDatabase) {
    val favorites: Flow<List<FavoriteEntity>> = db.favoriteDao().observeAll()
    val history: Flow<List<HistoryEntity>> = db.historyDao().observeAll()
    val trash: Flow<List<TrashEntity>> = db.trashDao().observeAll()
    val safRoots: Flow<List<SafRootEntity>> = db.safRootDao().observeAll()
    val settings: Flow<AppSettingsEntity> = db.settingsDao().observeSettings().map {
        it ?: AppSettingsEntity()
    }

    suspend fun getSettingsOnce(): AppSettingsEntity {
        return db.settingsDao().getSettingsOnce() ?: AppSettingsEntity().also {
            db.settingsDao().save(it)
        }
    }

    suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        val current = getSettingsOnce()
        db.settingsDao().save(transform(current))
    }

    suspend fun toggleFavorite(item: FavoriteEntity, currentlyFavorite: Boolean) {
        if (currentlyFavorite) {
            db.favoriteDao().remove(item.uriOrPath)
        } else {
            db.favoriteDao().upsert(item)
        }
    }

    suspend fun addHistory(
        fileName: String,
        operationType: String,
        status: String,
        outputUriOrPath: String,
        outputSizeBytes: Long,
        details: String = ""
    ) {
        db.historyDao().insert(
            HistoryEntity(
                fileName = fileName,
                operationType = operationType,
                status = status,
                outputUriOrPath = outputUriOrPath,
                outputSizeBytes = outputSizeBytes,
                details = details
            )
        )
    }

    suspend fun deleteHistoryItem(id: Long) = db.historyDao().deleteById(id)
    suspend fun clearHistory() = db.historyDao().clearAll()

    suspend fun addTrashItem(item: TrashEntity): Long = db.trashDao().insert(item)
    suspend fun removeTrashRecord(id: Long) = db.trashDao().deleteById(id)
    suspend fun clearTrashRecords() = db.trashDao().clearAll()

    suspend fun addSafRoot(root: SafRootEntity) = db.safRootDao().upsert(root)
    suspend fun removeSafRoot(treeUri: String) = db.safRootDao().remove(treeUri)
}
