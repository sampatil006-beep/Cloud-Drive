package com.glarry.filemanager.data.repository

import android.content.Context
import com.glarry.filemanager.data.drive.DriveAccountManager
import com.glarry.filemanager.data.drive.GoogleDriveProvider
import com.glarry.filemanager.data.local.LocalStorageProvider
import com.glarry.filemanager.data.local.SafStorageProvider
import com.glarry.filemanager.data.local.db.AppDatabase
import com.glarry.filemanager.data.local.db.FavoriteEntity
import com.glarry.filemanager.data.local.db.RecentFileEntity
import com.glarry.filemanager.domain.model.DriveAccount
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.FileSortField
import com.glarry.filemanager.domain.model.SortDirection
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.model.StorageProviderType
import com.glarry.filemanager.domain.operations.FileOperationManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

class FileRepository(private val context: Context) {

    private val localProvider = LocalStorageProvider(context)
    val safProvider = SafStorageProvider(context)
    val accountManager = DriveAccountManager(context)
    val driveProvider = GoogleDriveProvider(context, accountManager)
    val operationManager = FileOperationManager()
    private val db = AppDatabase.getInstance(context)
    private val favoriteDao = db.favoriteDao()
    private val recentDao = db.recentFileDao()

    fun getRootDirectory(): File = localProvider.getRootDirectory()

    suspend fun getFiles(
        dir: File,
        sortField: FileSortField = FileSortField.NAME,
        direction: SortDirection = SortDirection.ASCENDING,
        showHidden: Boolean = false
    ): List<StorageItem> {
        val items = localProvider.listFiles(dir, sortField, direction, showHidden)
        val favorites = favoriteDao.getAllFavorites().first().map { it.id }.toSet()
        return items.map { it.copy(isFavorite = favorites.contains(it.id)) }
    }

    suspend fun getMediaByCategory(category: FileCategory, limit: Int? = null): List<StorageItem> =
        localProvider.queryMediaCategory(category, limit)

    suspend fun getFilesByExtensions(extensions: List<String>): List<StorageItem> =
        localProvider.queryFiles(extensions)

    /** Internal storage plus any SD card / USB OTG volume currently mounted. */
    fun getStorageRoots(): List<Pair<String, File>> {
        val primary = localProvider.getRootDirectory()
        val roots = mutableListOf("Internal storage" to primary)
        val seen = mutableSetOf(primary.absolutePath)

        fun addIfValid(label: String, dir: File?) {
            if (dir == null) return
            val path = dir.absolutePath
            if (path in seen) return
            if (dir.exists() && dir.isDirectory && dir.canRead()) {
                seen.add(path)
                roots.add(label to dir)
            }
        }

        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager
            for (v in sm.storageVolumes) {
                if (!v.isRemovable) continue
                if (v.state != android.os.Environment.MEDIA_MOUNTED &&
                    v.state != android.os.Environment.MEDIA_MOUNTED_READ_ONLY
                ) continue
                val dir: File? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    v.directory
                } else {
                    runCatching {
                        val path = v.javaClass.getMethod("getPath").invoke(v) as? String
                        path?.let { File(it) }
                    }.getOrNull()
                }
                val label = v.getDescription(context)?.takeIf { it.isNotBlank() } ?: "USB / SD"
                addIfValid(label, dir)
            }
        } catch (_: Exception) { /* fall through to /storage scan */ }

        // Fallback scan for OEM ROMs that mount USB OTG directly under /storage/<UUID>
        runCatching {
            val storageDir = File("/storage")
            storageDir.listFiles()?.forEach { child ->
                val name = child.name
                if (child.isDirectory && name != "emulated" && name != "self" &&
                    !name.startsWith("knox", ignoreCase = true)
                ) {
                    addIfValid("USB/SD ($name)", child)
                }
            }
        }
        return roots
    }

    suspend fun search(query: String): List<StorageItem> {
        return localProvider.searchLocalFiles(query)
    }

    suspend fun toggleFavorite(item: StorageItem) {
        val isFav = favoriteDao.isFavorite(item.id).first()
        if (isFav) {
            favoriteDao.deleteById(item.id)
        } else {
            favoriteDao.insert(
                FavoriteEntity(
                    id = item.id,
                    provider = item.provider.name,
                    pathOrUri = item.path,
                    name = item.name,
                    isDirectory = item.isDirectory
                )
            )
        }
    }

    fun getFavorites(): Flow<List<FavoriteEntity>> = favoriteDao.getAllFavorites()

    suspend fun recordFileOpen(item: StorageItem) {
        recentDao.recordAccess(
            RecentFileEntity(
                id = item.id,
                provider = item.provider.name,
                pathOrUri = item.path,
                name = item.name,
                mimeType = item.mimeType,
                size = item.size
            )
        )
    }

    fun getRecentFiles(): Flow<List<RecentFileEntity>> = recentDao.getRecentFiles()

    fun getDriveAccounts(): Flow<List<DriveAccount>> = accountManager.getAccounts()

    fun getActiveDriveAccount(): Flow<DriveAccount?> = accountManager.getActiveAccount()
}
