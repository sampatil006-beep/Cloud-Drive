package com.glarry.filemanager.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun getAllFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE id = :id)")
    fun isFavorite(id: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY createdAt DESC")
    fun getAllCollections(): Flow<List<CollectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCollection(collection: CollectionEntity)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: String)

    @Query("SELECT * FROM collection_items WHERE collectionId = :collectionId ORDER BY addedAt DESC")
    fun getItemsForCollection(collectionId: String): Flow<List<CollectionItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: CollectionItemEntity)

    @Query("DELETE FROM collection_items WHERE collectionId = :collectionId AND itemId = :itemId")
    suspend fun removeItem(collectionId: String, itemId: String)
}

@Dao
interface RecentFileDao {
    @Query("SELECT * FROM recent_files ORDER BY openedAt DESC LIMIT 50")
    fun getRecentFiles(): Flow<List<RecentFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordAccess(recentFile: RecentFileEntity)

    @Query("DELETE FROM recent_files")
    suspend fun clearAll()
}

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfers WHERE status IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun finished(): List<TransferEntity>

    @Query("SELECT * FROM transfers ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TransferEntity>>

    @Query("SELECT * FROM transfers WHERE id = :id")
    suspend fun get(id: String): TransferEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TransferEntity)

    @Query("UPDATE transfers SET transferredBytes = :bytes, status = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateProgress(id: String, bytes: Long, status: String, now: Long)

    @Query("UPDATE transfers SET status = :status, errorMessage = :error, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, error: String?, now: Long)

    @Query("DELETE FROM transfers WHERE status IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun clearFinished()

    @Query("DELETE FROM transfers WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash ORDER BY deletedAt DESC")
    fun observeAll(): Flow<List<TrashEntity>>

    @Query("SELECT * FROM trash WHERE id = :id")
    suspend fun get(id: String): TrashEntity?

    @Query("SELECT * FROM trash WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<TrashEntity>

    @Query("SELECT * FROM trash WHERE deletedAt < :cutoff")
    suspend fun olderThan(cutoff: Long): List<TrashEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TrashEntity)

    @Query("DELETE FROM trash WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM trash")
    suspend fun clear()
}

@Dao
interface DriveAccountDao {
    @Query("SELECT * FROM drive_accounts ORDER BY email ASC")
    fun getAllAccounts(): Flow<List<DriveAccountEntity>>

    @Query("SELECT * FROM drive_accounts WHERE isActive = 1 LIMIT 1")
    fun getActiveAccount(): Flow<DriveAccountEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(account: DriveAccountEntity)

    @Query("UPDATE drive_accounts SET isActive = (CASE WHEN id = :activeId THEN 1 ELSE 0 END)")
    suspend fun setActiveAccount(activeId: String)

    @Query("UPDATE drive_accounts SET totalStorageBytes = :total, usedStorageBytes = :used WHERE id = :id")
    suspend fun updateQuota(id: String, total: Long, used: Long)

    @Query("UPDATE drive_accounts SET lastSyncedAt = :timestamp WHERE id = :id")
    suspend fun updateLastSynced(id: String, timestamp: Long)

    @Query("DELETE FROM drive_accounts WHERE id = :id")
    suspend fun deleteAccount(id: String)
}

@Dao
interface DriveIndexDao {
    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND thumbnailLink IS NOT NULL AND (mimeType LIKE 'image/%' OR mimeType LIKE 'video/%') " +
            "ORDER BY fileId LIMIT :limit OFFSET :offset"
    )
    suspend fun previewPage(accountId: String, offset: Int, limit: Int): List<DriveIndexEntity>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND parentId = :parentId ORDER BY isFolder DESC, name COLLATE NOCASE ASC LIMIT :limit"
    )
    fun observeFolder(accountId: String, parentId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND (mimeType LIKE 'image/%' OR extension IN ('jpg','jpeg','png','webp','gif','svg','bmp','heic')) " +
            "ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeImages(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND (mimeType LIKE 'video/%' OR extension IN ('mp4','mkv','webm','avi','mov','3gp','flv')) " +
            "ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeVideos(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND (mimeType LIKE 'image/%' OR mimeType LIKE 'video/%' OR extension IN " +
            "('jpg','jpeg','png','webp','gif','svg','bmp','heic','mp4','mkv','webm','avi','mov','3gp','flv')) " +
            "ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeMedia(accountId: String, limit: Int = 10000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND (mimeType = 'application/vnd.android.package-archive' OR extension = 'apk') " +
            "ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeApk(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND (mimeType IN ('application/zip','application/x-zip-compressed') " +
            "OR extension IN ('zip','rar','7z','tar','gz','tgz','bz2','xz')) " +
            "ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeArchives(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND isFolder = 0 ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeRecent(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND isStarred = 1 ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeStarred(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND isShared = 1 ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeShared(accountId: String, limit: Int = 5000): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE accountId = :accountId AND isTrashed = 0 " +
            "AND name LIKE '%' || :query || '%' ORDER BY modifiedAt DESC LIMIT :limit"
    )
    fun observeSearch(accountId: String, query: String, limit: Int = 500): Flow<List<DriveIndexEntity>>

    @Query(
        "SELECT * FROM drive_index WHERE isTrashed = 0 " +
            "AND name LIKE '%' || :query || '%' ORDER BY modifiedAt DESC LIMIT :limit"
    )
    suspend fun searchAllAccounts(query: String, limit: Int = 300): List<DriveIndexEntity>

    @Query("SELECT * FROM drive_index WHERE accountId = :accountId AND fileId = :fileId LIMIT 1")
    suspend fun get(accountId: String, fileId: String): DriveIndexEntity?

    @Query("SELECT COUNT(*) FROM drive_index WHERE accountId = :accountId AND isTrashed = 0")
    fun observeCount(accountId: String): Flow<Int>

    @Query("SELECT fileId FROM drive_index WHERE accountId = :accountId")
    suspend fun getAllIds(accountId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DriveIndexEntity>)

    @Transaction
    suspend fun replaceAccount(accountId: String, items: List<DriveIndexEntity>) {
        clearAccount(accountId)
        items.chunked(500).forEach { upsertAll(it) }
    }

    @Query("DELETE FROM drive_index WHERE accountId = :accountId")
    suspend fun clearAccount(accountId: String)

    @Query("DELETE FROM drive_index WHERE accountId = :accountId AND fileId = :fileId")
    suspend fun delete(accountId: String, fileId: String)

    @Query("DELETE FROM drive_index WHERE accountId = :accountId AND fileId IN (:fileIds)")
    suspend fun deleteMany(accountId: String, fileIds: List<String>)
}

@Dao
interface DriveSyncStateDao {
    @Query("SELECT * FROM drive_sync_state WHERE accountId = :accountId LIMIT 1")
    fun observe(accountId: String): Flow<DriveSyncStateEntity?>

    @Query("SELECT * FROM drive_sync_state WHERE accountId = :accountId LIMIT 1")
    suspend fun get(accountId: String): DriveSyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: DriveSyncStateEntity)

    @Query(
        "UPDATE drive_sync_state SET lastSyncedAt = :timestamp, changesToken = :token, " +
            "indexedCount = :count, lastError = NULL WHERE accountId = :accountId"
    )
    suspend fun markSynced(accountId: String, timestamp: Long, token: String?, count: Int)

    @Query("UPDATE drive_sync_state SET lastError = :error WHERE accountId = :accountId")
    suspend fun markError(accountId: String, error: String?)

    @Query("DELETE FROM drive_sync_state WHERE accountId = :accountId")
    suspend fun clear(accountId: String)
}
