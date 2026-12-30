package com.glarry.filemanager.feature.home

import android.app.Application
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.data.local.db.RecentFileEntity
import com.glarry.filemanager.data.repository.FileRepository
import com.glarry.filemanager.domain.model.DriveAccount
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.StorageItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class StorageVolumeUi(
    val label: String,
    val directory: File,
    val usedBytes: Long,
    val totalBytes: Long
)

data class HomeUiState(
    val usedStorageBytes: Long = 0L,
    val totalStorageBytes: Long = 0L,
    val extraVolumes: List<StorageVolumeUi> = emptyList(),
    val recentFiles: List<RecentFileEntity> = emptyList(),
    val quickImages: List<StorageItem> = emptyList(),
    val connectedDrives: List<DriveAccount> = emptyList(),
    val trashCount: Int = 0,
    val mediaError: String? = null,
    val isLoading: Boolean = true
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as GlarryApp).container
    val repository: FileRepository get() = container.repository

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null

    init {
        // Subscribe once in init so reload calls never leak duplicate infinite collectors.
        viewModelScope.launch {
            repository.getRecentFiles().collect { recents ->
                _uiState.update { it.copy(recentFiles = recents) }
            }
        }
        viewModelScope.launch {
            repository.getDriveAccounts().collect { drives ->
                _uiState.update { it.copy(connectedDrives = drives) }
            }
        }
        viewModelScope.launch {
            container.trashManager.items.collect { trashed ->
                _uiState.update { it.copy(trashCount = trashed.size) }
            }
        }
        loadData()
    }

    fun loadData() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = it.totalStorageBytes == 0L) }

            val (used, total) = withContext(Dispatchers.IO) {
                try {
                    val stat = StatFs(Environment.getDataDirectory().path)
                    val blockSize = stat.blockSizeLong
                    val totalBlocks = stat.blockCountLong
                    val availableBlocks = stat.availableBlocksLong
                    Pair((totalBlocks - availableBlocks) * blockSize, totalBlocks * blockSize)
                } catch (_: Exception) {
                    Pair(0L, 0L)
                }
            }

            val imageResult = try {
                Result.success(withContext(Dispatchers.IO) { repository.getMediaByCategory(FileCategory.IMAGES, limit = 12) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            val images = imageResult.getOrDefault(emptyList())

            val extras = withContext(Dispatchers.IO) {
                repository.getStorageRoots().drop(1).mapNotNull { (label, dir) ->
                    runCatching {
                        val stat = StatFs(dir.path)
                        val blockSize = stat.blockSizeLong
                        val totalBlocks = stat.blockCountLong
                        val availBlocks = stat.availableBlocksLong
                        StorageVolumeUi(
                            label = label,
                            directory = dir,
                            usedBytes = (totalBlocks - availBlocks) * blockSize,
                            totalBytes = totalBlocks * blockSize
                        )
                    }.getOrNull()
                }
            }

            _uiState.update {
                it.copy(
                    usedStorageBytes = used,
                    totalStorageBytes = total,
                    extraVolumes = extras,
                    quickImages = images,
                    mediaError = imageResult.exceptionOrNull()?.message,
                    isLoading = false
                )
            }
        }
    }
}
