package com.glarry.filemanager.feature.files

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.preferences.AppPreferences
import com.glarry.filemanager.core.security.FastVault
import com.glarry.filemanager.data.repository.FileRepository
import com.glarry.filemanager.domain.model.FileSortField
import com.glarry.filemanager.domain.model.SortDirection
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.operations.ClipboardAction
import com.glarry.filemanager.domain.operations.ClipboardManager
import com.glarry.filemanager.domain.operations.ClipboardState
import com.glarry.filemanager.domain.usecase.ArchiveFormat
import com.glarry.filemanager.domain.usecase.ArchiveManager
import com.glarry.filemanager.domain.usecase.PasswordRequiredException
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

data class FilesUiState(
    val currentDirectory: File,
    val items: List<StorageItem> = emptyList(),
    val filteredItems: List<StorageItem> = emptyList(),
    val searchQuery: String = "",
    val sortField: FileSortField = FileSortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASCENDING,
    val isGridView: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val clipboardState: ClipboardState = ClipboardState(),
    val isLoading: Boolean = true,
    val isAtRoot: Boolean = true,
    val statusMessage: String? = null,
    val canUndo: Boolean = false,
    val safStack: List<SafLocation> = emptyList(),
    val savedSafTreeUri: String? = null
)

data class SafLocation(val uri: String, val name: String)

class FilesViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as GlarryApp).container
    val repository: FileRepository get() = container.repository
    private val trashManager get() = container.trashManager
    private val transfers get() = container.transferManager
    private val rootDir = repository.getRootDirectory()
    private var storageRoots = repository.getStorageRoots()
    private var lastTrashIds: List<String> = emptyList()
    private var loadJob: Job? = null

    private fun buildQuickLinks(): List<Pair<String, File>> {
        storageRoots = repository.getStorageRoots()
        val base = storageRoots.toMutableList()
        listOf(
            "Downloads" to "Download", "DCIM" to "DCIM", "Pictures" to "Pictures",
            "Documents" to "Documents", "Music" to "Music", "Movies" to "Movies"
        ).forEach { (label, folder) ->
            val f = File(rootDir, folder)
            if (f.isDirectory) base.add(label to f)
        }
        return base
    }

    private val _quickLinksFlow = MutableStateFlow(buildQuickLinks())
    val quickLinksFlow: StateFlow<List<Pair<String, File>>> = _quickLinksFlow.asStateFlow()

    /** Shortcuts shown above the file list: storage volumes + the usual folders. */
    val quickLinks: List<Pair<String, File>> get() = _quickLinksFlow.value

    fun refreshStorageRoots() {
        _quickLinksFlow.value = buildQuickLinks()
    }

    private val storageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStorageRoots()
        }
    }

    private fun isRoot(dir: File) = storageRoots.any { it.second.absolutePath == dir.absolutePath }

    private val _uiState = MutableStateFlow(
        FilesUiState(
            currentDirectory = rootDir,
            savedSafTreeUri = repository.safProvider.savedTreeUri()?.toString()
        )
    )
    val uiState: StateFlow<FilesUiState> = _uiState.asStateFlow()

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addDataScheme("file")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getApplication<Application>().registerReceiver(storageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                getApplication<Application>().registerReceiver(storageReceiver, filter)
            }
        }
        loadDirectory(rootDir)
        viewModelScope.launch {
            ClipboardManager.state.collect { clip ->
                _uiState.update { it.copy(clipboardState = clip) }
            }
        }
        var lastHidden = AppPreferences.showHiddenFiles.value
        viewModelScope.launch {
            AppPreferences.showHiddenFiles.collect { showHidden ->
                if (showHidden != lastHidden) {
                    lastHidden = showHidden
                    refreshCurrent()
                }
            }
        }
    }

    fun refreshCurrent() {
        val s = _uiState.value
        if (s.safStack.isNotEmpty()) loadSafStack(s.safStack)
        else loadDirectory(s.currentDirectory)
    }

    fun loadDirectory(dir: File) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    currentDirectory = dir,
                    isAtRoot = isRoot(dir),
                    isLoading = true,
                    safStack = emptyList(),
                    selectedIds = emptySet(),
                    isSelectionMode = false
                )
            }
            try {
                val files = repository.getFiles(
                    dir = dir,
                    sortField = _uiState.value.sortField,
                    direction = _uiState.value.sortDirection,
                    showHidden = AppPreferences.showHiddenFiles.value
                )
                _uiState.update {
                    it.copy(
                        items = files,
                        filteredItems = filterItems(files, it.searchQuery),
                        isLoading = false
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        items = emptyList(),
                        filteredItems = emptyList(),
                        isLoading = false,
                        statusMessage = error.message ?: "Storage is unavailable"
                    )
                }
            }
        }
    }

    fun recordOpened(item: StorageItem) {
        viewModelScope.launch {
            runCatching { repository.recordFileOpen(item) }
        }
    }

    fun navigateUp(): Boolean {
        val stack = _uiState.value.safStack
        if (stack.isNotEmpty()) {
            if (stack.size > 1) loadSafStack(stack.dropLast(1)) else loadDirectory(rootDir)
            return true
        }
        val current = _uiState.value.currentDirectory
        if (!isRoot(current) && current.parentFile != null) {
            loadDirectory(current.parentFile!!)
            return true
        }
        return false
    }

    fun openSafTree(uri: Uri) {
        viewModelScope.launch {
            if (!repository.safProvider.persistTreePermission(uri)) {
                _uiState.update { it.copy(statusMessage = "Could not retain access to that folder. Choose it again.") }
                return@launch
            }
            val root = SafLocation(uri.toString(), "Selected folder")
            _uiState.update { it.copy(savedSafTreeUri = uri.toString()) }
            loadSafStack(listOf(root))
        }
    }

    fun browseSavedSafTree() {
        val uri = _uiState.value.savedSafTreeUri?.let(Uri::parse)
            ?: repository.safProvider.savedTreeUri()
        if (uri == null) {
            _uiState.update { it.copy(statusMessage = "Choose a folder to grant access") }
            return
        }
        loadSafStack(listOf(SafLocation(uri.toString(), "Selected folder")))
    }

    fun openSafDirectory(item: StorageItem) {
        val parent = _uiState.value.safStack
        loadSafStack(parent + SafLocation(item.uriString, item.name))
    }

    fun browseSafStack(index: Int) {
        val stack = _uiState.value.safStack
        if (index in stack.indices) loadSafStack(stack.take(index + 1))
    }

    private fun loadSafStack(stack: List<SafLocation>) {
        val target = stack.lastOrNull() ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    safStack = stack,
                    isAtRoot = false,
                    selectedIds = emptySet(),
                    isSelectionMode = false
                )
            }
            try {
                val items = repository.safProvider.list(Uri.parse(target.uri))
                _uiState.update {
                    it.copy(
                        items = items,
                        filteredItems = filterItems(items, it.searchQuery),
                        isLoading = false,
                        statusMessage = null
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _uiState.update {
                    it.copy(
                        items = emptyList(),
                        filteredItems = emptyList(),
                        isLoading = false,
                        statusMessage = error.message ?: "Selected folder is unavailable"
                    )
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                filteredItems = filterItems(it.items, query)
            )
        }
    }

    fun toggleViewMode() {
        _uiState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun setSort(field: FileSortField, direction: SortDirection) {
        _uiState.update { it.copy(sortField = field, sortDirection = direction) }
        refreshCurrent()
    }

    fun toggleItemSelection(item: StorageItem) {
        _uiState.update { s ->
            val current = s.selectedIds.toMutableSet()
            if (current.contains(item.id)) current.remove(item.id) else current.add(item.id)
            s.copy(selectedIds = current, isSelectionMode = current.isNotEmpty())
        }
    }

    /** Additive selection used by drag-select; never removes an item. */
    fun selectItem(item: StorageItem) {
        _uiState.update { s ->
            if (item.id in s.selectedIds && s.isSelectionMode) s
            else s.copy(selectedIds = s.selectedIds + item.id, isSelectionMode = true)
        }
    }

    fun selectAll() {
        _uiState.update { s ->
            s.copy(selectedIds = s.filteredItems.map { it.id }.toSet(), isSelectionMode = s.filteredItems.isNotEmpty())
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet(), isSelectionMode = false) }
    }

    fun selectedItems(): List<StorageItem> = _uiState.value.let { s ->
        s.items.filter { it.id in s.selectedIds }
    }

    fun copySelected() {
        val selectedItems = selectedItems()
        ClipboardManager.copy(selectedItems)
        clearSelection()
        _uiState.update { it.copy(statusMessage = "Copied ${selectedItems.size} items to clipboard") }
    }

    fun cutSelected() {
        val selectedItems = selectedItems()
        ClipboardManager.cut(selectedItems)
        clearSelection()
        _uiState.update { it.copy(statusMessage = "Cut ${selectedItems.size} items to clipboard") }
    }

    fun pasteClipboard() {
        val clip = _uiState.value.clipboardState
        if (!clip.isActive || clip.items.isEmpty()) return
        val destination = _uiState.value.currentDirectory
        val safDestination = _uiState.value.safStack.lastOrNull()?.uri?.let(Uri::parse)

        if (safDestination != null) {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true) }
                var succeeded = 0
                var failed = 0
                for (item in clip.items) {
                    val result = repository.safProvider.copy(item, safDestination, move = clip.action == ClipboardAction.CUT)
                    if (result.isSuccess) succeeded++ else failed++
                }
                if (clip.action == ClipboardAction.CUT && failed == 0) ClipboardManager.clear()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = if (failed == 0) "Pasted $succeeded item(s) to selected storage"
                        else "Pasted $succeeded item(s); $failed failed. Originals remain available to retry."
                    )
                }
                loadSafStack(_uiState.value.safStack)
            }
            return
        }

        val useTransferCenter = clip.items.all { it.file != null } &&
            clip.items.any { it.isDirectory || it.size > 20L * 1024 * 1024 }
        if (useTransferCenter) {
            var queued = 0
            for (item in clip.items) {
                val sourceFile = item.file ?: continue
                if (!sourceFile.exists()) continue
                if (clip.action == ClipboardAction.COPY) {
                    transfers.enqueueLocalCopy(sourceFile, destination)
                } else {
                    transfers.enqueueLocalMove(sourceFile, destination)
                }
                queued++
            }
            if (clip.action == ClipboardAction.CUT) ClipboardManager.clear()
            _uiState.update {
                it.copy(
                    statusMessage = "Queued $queued transfers – follow them in the Transfer Center",
                    canUndo = false
                )
            }
            loadDirectory(destination)
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            var successCount = 0
            var failedCount = 0

            for (item in clip.items) {
                val sourceFile = item.file
                val res = if (sourceFile != null) {
                    if (clip.action == ClipboardAction.COPY) repository.operationManager.copyItem(sourceFile, destination)
                    else repository.operationManager.moveItem(sourceFile, destination)
                } else repository.safProvider.copyToFile(item, destination, move = clip.action == ClipboardAction.CUT)
                if (res.isSuccess) successCount++ else failedCount++
            }

            if (clip.action == ClipboardAction.CUT && failedCount == 0) {
                ClipboardManager.clear()
            }

            _uiState.update {
                it.copy(
                    statusMessage = if (failedCount == 0) {
                        "Pasted $successCount items"
                    } else {
                        "Pasted $successCount items; $failedCount failed. Failed items remain available to retry."
                    },
                    isLoading = false,
                    canUndo = false
                )
            }
            loadDirectory(destination)
        }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(storageReceiver) }
        super.onCleared()
    }

    fun deleteSelected(deletePermanently: Boolean = false) =
        deleteItems(_uiState.value.items.filter { it.id in _uiState.value.selectedIds }, deletePermanently)

    fun deleteItems(selectedItems: List<StorageItem>, deletePermanently: Boolean = false) {
        if (selectedItems.isEmpty()) return
        val wasInSaf = _uiState.value.safStack.isNotEmpty()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val trashedIds = mutableListOf<String>()
            var trashedMediaCount = 0
            var permanentlyDeleted = 0
            var failed = 0
            val deletedPaths = mutableListOf<String>()
            for (item in selectedItems) {
                val f = item.file
                if (f != null) {
                    if (deletePermanently) {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }.getOrDefault(false)
                        }
                        if (ok) {
                            permanentlyDeleted++
                            deletedPaths.add(f.absolutePath)
                        } else failed++
                    } else {
                        val result = trashManager.trash(item)
                        if (result.isSuccess) result.getOrNull()?.let { trashedIds.add(it.id) } else failed++
                    }
                } else {
                    val uri = Uri.parse(item.uriString)
                    val handledAsTrash = if (!deletePermanently && uri.authority == MediaStore.AUTHORITY) {
                        trashManager.trashMediaUri(uri, item.relativePath, item.name).isSuccess
                    } else false
                    if (handledAsTrash) {
                        trashedMediaCount++
                    } else {
                        val result = repository.safProvider.delete(uri)
                        if (result.getOrDefault(false)) permanentlyDeleted++ else failed++
                    }
                }
            }
            if (deletedPaths.isNotEmpty()) {
                MediaScannerConnection.scanFile(getApplication(), deletedPaths.toTypedArray(), null, null)
            }
            lastTrashIds = trashedIds
            val totalTrashed = trashedIds.size + trashedMediaCount
            clearSelection()
            _uiState.update {
                it.copy(
                    statusMessage = when {
                        totalTrashed == 0 && permanentlyDeleted == 0 -> "Could not delete selected items"
                        failed > 0 -> "Moved $totalTrashed to Trash, permanently deleted $permanentlyDeleted • $failed failed"
                        permanentlyDeleted > 0 && totalTrashed > 0 -> "Moved $totalTrashed to Trash; permanently deleted $permanentlyDeleted"
                        permanentlyDeleted > 0 -> "Permanently deleted $permanentlyDeleted item(s)"
                        totalTrashed == 1 -> "Moved 1 item to Trash"
                        else -> "Moved $totalTrashed items to Trash"
                    },
                    canUndo = trashedIds.isNotEmpty(),
                    isLoading = false
                )
            }
            if (wasInSaf) loadSafStack(_uiState.value.safStack)
            else loadDirectory(_uiState.value.currentDirectory)
        }
    }

    /** Restores the batch that the last delete moved to Trash. */
    fun undoDelete() {
        val ids = lastTrashIds
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val restored = trashManager.restoreByIds(ids)
            lastTrashIds = emptyList()
            _uiState.update {
                it.copy(
                    statusMessage = if (restored == 1) "Restored 1 item" else "Restored $restored items",
                    canUndo = false
                )
            }
            refreshCurrent()
        }
    }

    fun renameItem(item: StorageItem, newName: String) {
        viewModelScope.launch {
            val file = item.file
            val res = if (file != null) repository.operationManager.renameItem(item, newName).map { Uri.fromFile(it).toString() }
            else repository.safProvider.rename(Uri.parse(item.uriString), newName)
            if (res.isSuccess) {
                _uiState.update { it.copy(statusMessage = "Renamed successfully") }
                refreshCurrent()
            } else {
                _uiState.update { it.copy(statusMessage = "Failed to rename: ${res.exceptionOrNull()?.message}") }
            }
        }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            val safCurrent = _uiState.value.safStack.lastOrNull()
            if (safCurrent != null) {
                val res = repository.safProvider.createFolder(Uri.parse(safCurrent.uri), name)
                _uiState.update { it.copy(statusMessage = res.fold({ "Folder created" }, { "Failed: ${it.message}" })) }
                loadSafStack(_uiState.value.safStack)
                return@launch
            }
            val res = repository.operationManager.createFolder(_uiState.value.currentDirectory, name)
            if (res.isSuccess) {
                _uiState.update { it.copy(statusMessage = "Folder created") }
                loadDirectory(_uiState.value.currentDirectory)
            } else {
                _uiState.update { it.copy(statusMessage = "Failed: ${res.exceptionOrNull()?.message}") }
            }
        }
    }

    fun extractHere(item: StorageItem, password: String? = null, onPasswordRequired: () -> Unit = {}) {
        val src = item.file ?: return
        val dest = File(src.parentFile, src.nameWithoutExtension)
        extractTo(item, dest, password, onPasswordRequired)
    }

    fun extractTo(
        item: StorageItem,
        destinationDir: File,
        password: String? = null,
        onPasswordRequired: () -> Unit = {}
    ) {
        val src = item.file ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Extracting ${src.name}…") }
            val res = ArchiveManager.extractArchive(src, destinationDir, password)
            val err = res.exceptionOrNull()
            if (err is PasswordRequiredException) {
                _uiState.update { it.copy(statusMessage = null) }
                onPasswordRequired()
                return@launch
            }
            _uiState.update {
                it.copy(
                    statusMessage = res.fold(
                        { "Extracted $it files to ${destinationDir.name}/" },
                        { "Extract failed: ${it.message}" }
                    )
                )
            }
            refreshCurrent()
        }
    }

    fun compressItems(
        items: List<StorageItem>,
        archiveBaseName: String,
        format: ArchiveFormat,
        password: String?
    ) {
        val sources = items.mapNotNull { it.file }
        if (sources.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Only local files can be compressed") }
            return
        }
        val cleanName = archiveBaseName.trim().ifBlank { "archive" }.removeSuffix(".${format.ext}")
        val outFile = File(_uiState.value.currentDirectory, "$cleanName.${format.ext}")
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, statusMessage = "Compressing to ${outFile.name}…") }
            val res = ArchiveManager.compressFiles(sources, outFile, format, password?.takeIf { it.isNotEmpty() })
            clearSelection()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    statusMessage = res.fold(
                        { "Created ${it.name}" },
                        { "Compress failed: ${it.message}" }
                    )
                )
            }
            refreshCurrent()
        }
    }

    fun moveToVault(items: List<StorageItem>) {
        val files = items.mapNotNull { it.file }.filter { it.isFile }
        if (files.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Select local file(s) to move to Vault") }
            return
        }
        viewModelScope.launch {
            var moved = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                for (f in files) {
                    if (FastVault.moveToVault(getApplication(), f).isSuccess) moved++ else failed++
                }
            }
            clearSelection()
            _uiState.update {
                it.copy(
                    statusMessage = when {
                        moved == 0 -> "Failed to move to Vault"
                        failed > 0 -> "Encrypted $moved file(s) to Vault • $failed failed"
                        moved == 1 -> "Instantly encrypted & moved to Vault"
                        else -> "Instantly encrypted $moved files to Vault"
                    }
                )
            }
            refreshCurrent()
        }
    }

    fun toggleFavorite(item: StorageItem) {
        viewModelScope.launch {
            repository.toggleFavorite(item)
            // Update in-memory immediately for zero-lag star toggle.
            _uiState.update { s ->
                val updated = s.items.map { if (it.id == item.id) it.copy(isFavorite = !it.isFavorite) else it }
                s.copy(items = updated, filteredItems = filterItems(updated, s.searchQuery))
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null, canUndo = false) }
    }

    private fun filterItems(items: List<StorageItem>, query: String): List<StorageItem> {
        return if (query.isBlank()) items
        else items.filter { it.name.contains(query, ignoreCase = true) }
    }
}
