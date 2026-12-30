package com.glarry.filemanager.feature.drives

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.data.drive.DriveAuth
import com.glarry.filemanager.data.drive.DriveConsentRequired
import com.glarry.filemanager.data.drive.DriveReauthRequired
import com.glarry.filemanager.data.drive.DriveSection
import com.glarry.filemanager.data.drive.DriveSyncStatus
import com.glarry.filemanager.data.drive.toStorageItem
import com.glarry.filemanager.data.local.db.AppDatabase
import com.glarry.filemanager.data.local.db.DriveIndexEntity
import com.glarry.filemanager.data.local.db.DriveSyncStateEntity
import com.glarry.filemanager.data.repository.FileRepository
import com.glarry.filemanager.domain.model.DriveAccount
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.model.isMedia
import com.google.android.gms.auth.api.identity.AuthorizationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.URLConnection

data class DrivesUiState(
    val accounts: List<DriveAccount> = emptyList(),
    val activeAccount: DriveAccount? = null,
    val section: DriveSection = DriveSection.MY_DRIVE,
    val files: List<StorageItem> = emptyList(),
    val folderPath: List<Pair<String, String>> = listOf("root" to "My Drive"),
    val nextPageToken: String? = null,
    val query: String = "",
    val token: String? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isSigningIn: Boolean = false,
    val needsReconnect: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val busyLabel: String? = null,
    val consent: PendingIntent? = null,
    val shareUrl: String? = null,
    val sync: DriveSyncStatus = DriveSyncStatus(),
    val syncInfo: DriveSyncStateEntity? = null,
    val indexedCount: Int = 0,
    val isOnline: Boolean = true,
    val selectedIds: Set<String> = emptySet()
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

data class FolderPickerState(
    val items: List<StorageItem>,
    val copy: Boolean,
    val destinationEmail: String = items.firstOrNull()?.accountId ?: "",
    val path: List<Pair<String, String>> = listOf("root" to "My Drive"),
    val folders: List<StorageItem> = emptyList(),
    val isLoading: Boolean = true,
    val isWorking: Boolean = false,
    val error: String? = null
) {
    val item: StorageItem get() = items.first()
}

class DrivesViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as GlarryApp).container
    val repository: FileRepository get() = container.repository
    private val transfers get() = container.transferManager
    private val provider get() = repository.driveProvider
    private val syncManager get() = container.driveSyncManager
    private val indexDao get() = AppDatabase.getInstance(getApplication()).driveIndexDao()

    private val _uiState = MutableStateFlow(DrivesUiState())
    val uiState: StateFlow<DrivesUiState> = _uiState.asStateFlow()

    private val _folderPicker = MutableStateFlow<FolderPickerState?>(null)
    val folderPicker: StateFlow<FolderPickerState?> = _folderPicker.asStateFlow()

    private var loadJob: Job? = null
    private var indexJob: Job? = null
    private var expectedSignInEmail: String? = null

    init {
        viewModelScope.launch {
            repository.getDriveAccounts().collect { accounts ->
                _uiState.update { it.copy(accounts = accounts) }
            }
        }
        viewModelScope.launch {
            container.networkMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOnline = online) }
            }
        }
        viewModelScope.launch {
            syncManager.status.collect { status ->
                _uiState.update { it.copy(sync = status) }
            }
        }
        viewModelScope.launch {
            repository.getActiveDriveAccount().collect { active ->
                val previous = _uiState.value.activeAccount?.email
                _uiState.update { it.copy(activeAccount = active) }
                if (active?.email != previous) {
                    _uiState.update {
                        it.copy(
                            section = DriveSection.MY_DRIVE,
                            folderPath = listOf("root" to "My Drive"),
                            files = emptyList(),
                            query = "",
                            error = null,
                            needsReconnect = false
                        )
                    }
                    observeIndex(active?.email)
                    if (active != null) {
                        load(reset = true)
                        viewModelScope.launch { syncManager.syncIfStale(active.email) }
                    }
                }
            }
        }
    }

    private fun observeIndex(email: String?) {
        indexJob?.cancel()
        if (email == null) {
            _uiState.update { it.copy(syncInfo = null, indexedCount = 0) }
            return
        }
        indexJob = viewModelScope.launch {
            combine(
                syncManager.observeState(email),
                syncManager.observeCount(email)
            ) { state, count -> state to count }.collect { (state, count) ->
                _uiState.update { it.copy(syncInfo = state, indexedCount = count) }
            }
        }
    }

    // ---- Sign-in ---------------------------------------------------------------------------

    /** Authorizes a specific Google account chosen from the system account picker. */
    fun signIn(email: String? = null) {
        if (_uiState.value.isSigningIn) return
        expectedSignInEmail = email
        _uiState.update { it.copy(isSigningIn = true, error = null) }
        viewModelScope.launch {
            try {
                handleAuthorization(DriveAuth.authorize(getApplication(), email))
            } catch (e: Exception) {
                failSignIn(e)
            }
        }
    }

    /** Called when the system Google Account picker returns an email. */
    fun onAccountChosen(email: String?) {
        if (email.isNullOrBlank()) return
        signIn(email)
    }

    private suspend fun handleAuthorization(result: AuthorizationResult) {
        if (result.hasResolution()) {
            _uiState.update { it.copy(consent = result.pendingIntent) }
        } else {
            finishSignIn(result.accessToken)
        }
    }

    /** Called by the screen with whatever Google's consent screen returned. */
    fun onConsentResult(data: Intent?) {
        _uiState.update { it.copy(consent = null) }
        if (data == null) {
            expectedSignInEmail = null
            _uiState.update { it.copy(isSigningIn = false, message = "Sign-in cancelled") }
            return
        }
        viewModelScope.launch {
            try {
                finishSignIn(DriveAuth.resultFromIntent(getApplication(), data).accessToken)
            } catch (e: Exception) {
                failSignIn(e)
            }
        }
    }

    private suspend fun finishSignIn(token: String?) {
        if (token == null) {
            failSignIn(DriveReauthRequired("Google did not return an access token. Please try again."))
            return
        }
        val about = provider.aboutWithToken(token).getOrElse {
            failSignIn(it)
            return
        }
        val expected = expectedSignInEmail
        expectedSignInEmail = null
        if (expected != null && !about.email.equals(expected, ignoreCase = true)) {
            _uiState.update {
                it.copy(
                    isSigningIn = false,
                    message = "Selected $expected, but Google authorized ${about.email}. Switched to ${about.email}."
                )
            }
        }
        repository.accountManager.cacheToken(about.email, token)
        repository.accountManager.saveAccount(
            about.email, about.displayName, about.photoUrl, about.totalBytes, about.usedBytes
        )
        _uiState.update {
            it.copy(
                isSigningIn = false,
                needsReconnect = false,
                error = null,
                selectedIds = emptySet(),
                message = "Signed in as ${about.email}"
            )
        }
        // Build the offline index immediately after signing in.
        syncManager.enqueue(about.email, full = true)
        load(reset = true)
    }

    private fun failSignIn(e: Throwable) {
        expectedSignInEmail = null
        _uiState.update { it.copy(isSigningIn = false, consent = null, message = DriveAuth.friendlyMessage(e)) }
    }

    // ---- Browsing --------------------------------------------------------------------------

    fun load(reset: Boolean = true, refreshing: Boolean = false) {
        val snapshot = _uiState.value
        val email = snapshot.activeAccount?.email ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = reset && it.files.isEmpty(),
                    isRefreshing = refreshing,
                    error = null
                )
            }
            runCatching { provider.accessToken(email) }
                .getOrNull()
                ?.let { token -> _uiState.update { it.copy(token = token) } }
            if (reset && snapshot.folderPath.size == 1) refreshQuota(email)

            if (snapshot.section == DriveSection.TRASH && snapshot.query.isBlank()) {
                loadTrash(email, reset, refreshing)
                return@launch
            }

            val flow: Flow<List<DriveIndexEntity>> = when {
                snapshot.query.isNotBlank() -> indexDao.observeSearch(email, snapshot.query)
                snapshot.section == DriveSection.MY_DRIVE ->
                    indexDao.observeFolder(email, snapshot.folderPath.last().first)
                snapshot.section == DriveSection.PHOTOS -> indexDao.observeImages(email)
                snapshot.section == DriveSection.VIDEOS -> indexDao.observeVideos(email)
                snapshot.section == DriveSection.APK -> indexDao.observeApk(email)
                snapshot.section == DriveSection.ZIP -> indexDao.observeArchives(email)
                snapshot.section == DriveSection.RECENT -> indexDao.observeRecent(email)
                snapshot.section == DriveSection.STARRED -> indexDao.observeStarred(email)
                snapshot.section == DriveSection.SHARED -> indexDao.observeShared(email)
                else -> indexDao.observeRecent(email)
            }

            // First run (or an empty index) starts a full sync automatically.
            if (_uiState.value.indexedCount == 0 &&
                !_uiState.value.sync.isSyncing &&
                !_uiState.value.sync.isPending
            ) {
                syncManager.enqueue(email, full = true)
            }

            flow
                .map { rows -> rows.map { row -> row.toStorageItem() } }
                .flowOn(Dispatchers.Default)
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = DriveAuth.friendlyMessage(e)
                        )
                    }
                }.collect { mapped ->
                    _uiState.update {
                        it.copy(
                            files = mapped,
                            nextPageToken = null,
                            isLoading = false,
                            isRefreshing = false,
                            needsReconnect = false,
                            error = null
                        )
                    }
                }
        }
    }

    private suspend fun loadTrash(email: String, reset: Boolean, refreshing: Boolean) {
        val snapshot = _uiState.value
        val pageToken = if (reset) null else snapshot.nextPageToken
        val result = provider.listSection(email, DriveSection.TRASH, pageToken)
        result.onSuccess { page ->
            _uiState.update {
                it.copy(
                    files = if (reset) page.items else it.files + page.items,
                    nextPageToken = page.nextPageToken,
                    token = repository.accountManager.cachedToken(email),
                    isLoading = false,
                    isRefreshing = false,
                    needsReconnect = false
                )
            }
        }.onFailure { e ->
            val reconnect = e is DriveConsentRequired || e is DriveReauthRequired
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    needsReconnect = reconnect,
                    error = if (e is DriveConsentRequired) "Google needs you to reconnect Drive." else DriveAuth.friendlyMessage(e)
                )
            }
        }
    }

    fun loadMore() {
        val s = _uiState.value
        if (s.section != DriveSection.TRASH || s.nextPageToken == null || s.isLoading || s.isRefreshing) return
        load(reset = false)
    }

    /** Manual/queued sync. Works offline: WorkManager starts it when the network returns. */
    fun syncNow() {
        val email = _uiState.value.activeAccount?.email ?: return
        val full = _uiState.value.indexedCount == 0
        syncManager.enqueue(email, full = full)
        _uiState.update {
            it.copy(
                message = if (it.isOnline) "Syncing Google Drive…"
                else "No internet. Sync will start automatically when you're back online."
            )
        }
    }

    fun refresh() {
        syncNow()
        load(reset = true, refreshing = true)
    }

    private fun refreshQuota(email: String) {
        viewModelScope.launch {
            provider.about(email).onSuccess {
                repository.accountManager.updateQuota(email, it.totalBytes, it.usedBytes)
            }
        }
    }

    fun setSection(section: DriveSection) {
        if (_uiState.value.section == section && _uiState.value.query.isBlank() && _uiState.value.folderPath.size == 1) return
        _uiState.update {
            it.copy(
                section = section,
                folderPath = listOf("root" to "My Drive"),
                files = emptyList(),
                query = "",
                nextPageToken = null,
                selectedIds = emptySet()
            )
        }
        load(reset = true)
    }

    fun search(query: String) {
        _uiState.update { it.copy(query = query.trim(), files = emptyList(), nextPageToken = null, selectedIds = emptySet()) }
        load(reset = true)
    }

    fun clearSearch() {
        if (_uiState.value.query.isBlank()) return
        search("")
    }

    fun openFolderFromSearch(accountEmail: String, folderId: String, folderName: String) {
        val currentEmail = _uiState.value.activeAccount?.email
        if (currentEmail != null && !currentEmail.equals(accountEmail, ignoreCase = true)) {
            viewModelScope.launch { repository.accountManager.switchAccount(accountEmail) }
        }
        _uiState.update {
            it.copy(
                section = DriveSection.MY_DRIVE,
                query = "",
                folderPath = listOf("root" to "My Drive", folderId to folderName),
                files = emptyList(),
                nextPageToken = null,
                selectedIds = emptySet()
            )
        }
        load(reset = true)
    }

    fun navigateIntoFolder(folder: StorageItem) {
        val id = folder.id.removePrefix("drive_")
        _uiState.update {
            val base = if (it.section == DriveSection.MY_DRIVE && it.query.isBlank()) it.folderPath else listOf("root" to "My Drive")
            it.copy(
                section = DriveSection.MY_DRIVE,
                query = "",
                folderPath = base + (id to folder.name),
                files = emptyList(),
                nextPageToken = null,
                selectedIds = emptySet()
            )
        }
        load(reset = true)
    }

    fun navigateTo(index: Int) {
        val path = _uiState.value.folderPath
        if (index !in 0 until path.lastIndex) return
        _uiState.update { it.copy(folderPath = path.take(index + 1), files = emptyList(), nextPageToken = null, selectedIds = emptySet()) }
        load(reset = true)
    }

    /** @return true if the back press was consumed. */
    fun navigateUp(): Boolean {
        val s = _uiState.value
        return when {
            s.query.isNotBlank() -> { clearSearch(); true }
            s.section == DriveSection.MY_DRIVE && s.folderPath.size > 1 -> { navigateTo(s.folderPath.size - 2); true }
            s.section != DriveSection.MY_DRIVE -> { setSection(DriveSection.MY_DRIVE); true }
            else -> false
        }
    }

    fun switchAccount(email: String) {
        viewModelScope.launch { repository.accountManager.switchAccount(email) }
    }

    fun disconnect(email: String) {
        viewModelScope.launch {
            repository.accountManager.disconnectAccount(email)
            _uiState.update { it.copy(message = "Disconnected $email", files = emptyList()) }
        }
    }

    // ---- File actions ----------------------------------------------------------------------

    fun openFile(
        item: StorageItem,
        onOpenMedia: (List<StorageItem>, Int) -> Unit,
        onOpenLocal: (File) -> Unit,
        onOpenAudio: (List<StorageItem>, StorageItem) -> Unit = { _, _ -> }
    ) {
        if (item.isDirectory) {
            navigateIntoFolder(item)
            return
        }
        if (item.isMedia) {
            val media = _uiState.value.files.filter { it.isMedia }
            onOpenMedia(media, media.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
            return
        }
        if (item.isAudio) {
            val audioList = _uiState.value.files.filter { it.isAudio }
            onOpenAudio(audioList.ifEmpty { listOf(item) }, item)
            return
        }
        val email = item.accountId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyLabel = "Opening ${item.name}…") }
            val dir = File(getApplication<Application>().cacheDir, "drive_open")
            val res = provider.download(email, item, dir)
            _uiState.update { it.copy(busyLabel = null) }
            res.onSuccess { onOpenLocal(it) }
                .onFailure { _uiState.update { s -> s.copy(message = DriveAuth.friendlyMessage(it)) } }
        }
    }

    fun download(item: StorageItem) {
        val email = item.accountId ?: return
        transfers.enqueueDownload(email, item)
        _uiState.update { it.copy(message = "Download queued – follow it in the Transfer Center") }
    }

    /** Downloads an APK to the app cache, then hands it to Android's installer. */
    fun installApk(item: StorageItem) {
        val email = item.accountId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyLabel = "Downloading ${item.name}…") }
            val dir = File(getApplication<Application>().cacheDir, "drive_apk")
            val result = provider.download(email, item, dir)
            _uiState.update { it.copy(busyLabel = null) }
            result.onSuccess { file ->
                FileActions.installApk(getApplication(), file)
            }.onFailure { e ->
                _uiState.update { it.copy(message = DriveAuth.friendlyMessage(e)) }
            }
        }
    }

    // ---- Selection -------------------------------------------------------------------------

    /** Additive selection used by drag-select; never removes an item. */
    fun select(id: String) = _uiState.update {
        if (id in it.selectedIds) it else it.copy(selectedIds = it.selectedIds + id)
    }

    fun toggleSelectItem(id: String) = _uiState.update {
        if (id in it.selectedIds) it.copy(selectedIds = it.selectedIds - id)
        else it.copy(selectedIds = it.selectedIds + id)
    }

    fun selectAll() = _uiState.update { s -> s.copy(selectedIds = s.files.map { it.id }.toSet()) }

    fun clearSelection() = _uiState.update { it.copy(selectedIds = emptySet()) }

    fun downloadSelected() {
        val state = _uiState.value
        val chosen = state.files.filter { it.id in state.selectedIds && !it.isDirectory }
        if (chosen.isEmpty()) return
        chosen.forEach { transfers.enqueueDownload(it.accountId ?: return@forEach, it) }
        _uiState.update {
            it.copy(
                selectedIds = emptySet(),
                message = "${chosen.size} downloads queued – follow them in the Transfer Center"
            )
        }
    }

    fun deleteSelected(deleteForever: Boolean = false) {
        val state = _uiState.value
        val chosen = state.files.filter { it.id in state.selectedIds }
        if (chosen.isEmpty()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busyLabel = if (deleteForever) "Deleting ${chosen.size} items forever…"
                    else "Moving ${chosen.size} items to trash…"
                )
            }
            var failed = 0
            val removed = mutableListOf<String>()
            chosen.forEach { item ->
                val email = item.accountId
                if (email == null) {
                    failed++
                    return@forEach
                }
                val fileId = item.id.removePrefix("drive_")
                val result = if (deleteForever) provider.deleteForever(email, fileId) else provider.trash(email, fileId)
                if (result.isSuccess) {
                    indexDao.delete(email, fileId)
                    removed += item.id
                } else {
                    failed++
                }
            }
            val email = state.activeAccount?.email
            if (email != null && removed.isNotEmpty()) syncManager.enqueue(email)
            _uiState.update {
                it.copy(
                    busyLabel = null,
                    selectedIds = emptySet(),
                    files = it.files.filterNot { f -> f.id in removed },
                    message = when {
                        failed == 0 && deleteForever -> "${removed.size} items deleted forever"
                        failed == 0 -> "${removed.size} items moved to Drive trash"
                        removed.isEmpty() -> "Couldn't delete the selected items"
                        else -> "${removed.size} processed, $failed failed"
                    }
                )
            }
        }
    }

    fun trash(item: StorageItem) {
        val email = item.accountId ?: return
        viewModelScope.launch {
            val result = provider.trash(email, item.id.removePrefix("drive_"))
            if (result.isSuccess) {
                indexDao.delete(email, item.id.removePrefix("drive_"))
                syncManager.enqueue(email)
            }
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(files = it.files.filterNot { f -> f.id == item.id }, message = "Moved to Drive trash")
                } else {
                    it.copy(message = DriveAuth.friendlyMessage(result.exceptionOrNull() ?: Exception("Move to trash failed")))
                }
            }
        }
    }

    /** Uploads the document the user picked. The copy runs in the Transfer Center. */
    fun upload(uri: Uri) {
        val email = _uiState.value.activeAccount?.email ?: return
        val resolver = getApplication<Application>().contentResolver
        // Keep read access across app restarts so the queued WorkManager upload can finish later.
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            _uiState.update {
                it.copy(message = "This file provider did not allow access to persist. Choose the file again from a document provider.")
            }
            return
        }
        var name = "upload_${System.currentTimeMillis()}"
        var size = 0L
        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (e: Exception) {
            _uiState.update { it.copy(message = "Could not read the selected file details. Please choose it again.") }
            return
        }
        val mime = try {
            resolver.getType(uri)
                ?: URLConnection.guessContentTypeFromName(name)
                ?: "application/octet-stream"
        } catch (e: Exception) {
            _uiState.update { it.copy(message = "Could not read the selected file type. Please choose it again.") }
            return
        }
        transfers.enqueueUpload(email, uri, name, size, mime, currentParentId())
        _uiState.update { it.copy(message = "Uploading $name – track it in the Transfer Center") }
    }

    fun createFolder(rawName: String) {
        val name = rawName.trim()
        if (name.isEmpty()) return
        val email = _uiState.value.activeAccount?.email ?: return
        val parentId = currentParentId()
        viewModelScope.launch {
            _uiState.update { it.copy(busyLabel = "Creating folder…") }
            val result = provider.createFolder(email, name, parentId)
            _uiState.update {
                it.copy(
                    busyLabel = null,
                    message = result.fold(
                        onSuccess = { "Folder “$name” created" },
                        onFailure = { e -> DriveAuth.friendlyMessage(e) }
                    )
                )
            }
            if (result.isSuccess && _uiState.value.section == DriveSection.MY_DRIVE) {
                syncManager.enqueue(email)
                load(reset = true, refreshing = true)
            }
        }
    }

    fun rename(item: StorageItem, rawName: String) {
        val name = rawName.trim()
        if (name.isEmpty() || name == item.name) return
        val email = item.accountId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyLabel = "Renaming…") }
            val result = provider.rename(email, item.id.removePrefix("drive_"), name)
            _uiState.update {
                it.copy(
                    busyLabel = null,
                    message = result.fold(
                        onSuccess = { "Renamed to “$name”" },
                        onFailure = { e -> DriveAuth.friendlyMessage(e) }
                    )
                )
            }
            if (result.isSuccess) {
                syncManager.enqueue(email)
                load(reset = true, refreshing = true)
            }
        }
    }

    fun restore(item: StorageItem) {
        val email = item.accountId ?: return
        viewModelScope.launch {
            val result = provider.restore(email, item.id.removePrefix("drive_"))
            if (result.isSuccess) syncManager.enqueue(email)
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(files = it.files.filterNot { f -> f.id == item.id }, message = "Restored ${item.name}")
                } else {
                    it.copy(message = DriveAuth.friendlyMessage(result.exceptionOrNull() ?: Exception("Restore failed")))
                }
            }
        }
    }

    fun deleteForever(item: StorageItem) {
        val email = item.accountId ?: return
        viewModelScope.launch {
            val result = provider.deleteForever(email, item.id.removePrefix("drive_"))
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(files = it.files.filterNot { f -> f.id == item.id }, message = "Deleted ${item.name} forever")
                } else {
                    it.copy(message = DriveAuth.friendlyMessage(result.exceptionOrNull() ?: Exception("Delete failed")))
                }
            }
        }
    }

    fun emptyTrash() {
        val email = _uiState.value.activeAccount?.email ?: return
        val targets = _uiState.value.files
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(busyLabel = "Emptying Drive trash…") }
            val removed = mutableSetOf<String>()
            targets.forEach { item ->
                if (provider.deleteForever(email, item.id.removePrefix("drive_")).isSuccess) {
                    removed.add(item.id)
                }
            }
            _uiState.update {
                it.copy(
                    busyLabel = null,
                    files = it.files.filterNot { f -> f.id in removed },
                    selectedIds = emptySet(),
                    message = if (removed.size == targets.size) "Emptied Drive trash" else "Deleted ${removed.size} of ${targets.size}"
                )
            }
        }
    }

    /** Creates an anyone-with-the-link URL and hands it to the share sheet. */
    fun share(item: StorageItem) {
        val email = item.accountId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyLabel = "Creating link…") }
            val result = provider.shareLink(email, item.id.removePrefix("drive_"))
            _uiState.update {
                it.copy(
                    busyLabel = null,
                    shareUrl = result.getOrNull(),
                    message = result.exceptionOrNull()?.let { e -> DriveAuth.friendlyMessage(e) }
                )
            }
        }
    }

    fun consumeShareUrl() = _uiState.update { it.copy(shareUrl = null) }

    // ---- Move / copy folder picker ----------------------------------------------------------

    fun openFolderPicker(item: StorageItem, copy: Boolean) {
        val defaultEmail = item.accountId ?: _uiState.value.activeAccount?.email ?: ""
        _folderPicker.value = FolderPickerState(items = listOf(item), copy = copy, destinationEmail = defaultEmail)
        loadPickerFolders("root")
    }

    fun openFolderPickerMulti(copy: Boolean) {
        val state = _uiState.value
        val chosen = state.files.filter { it.id in state.selectedIds }
        if (chosen.isEmpty()) return
        val defaultEmail = chosen.first().accountId ?: state.activeAccount?.email ?: ""
        _folderPicker.value = FolderPickerState(items = chosen, copy = copy, destinationEmail = defaultEmail)
        loadPickerFolders("root")
    }

    fun pickerSelectAccount(email: String) {
        val picker = _folderPicker.value ?: return
        if (email.equals(picker.destinationEmail, ignoreCase = true)) return
        _folderPicker.value = picker.copy(
            destinationEmail = email,
            path = listOf("root" to "My Drive"),
            folders = emptyList(),
            isLoading = true,
            error = null
        )
        loadPickerFolders("root")
    }

    fun pickerInto(folder: StorageItem) {
        val picker = _folderPicker.value ?: return
        _folderPicker.value = picker.copy(
            path = picker.path + (folder.id.removePrefix("drive_") to folder.name),
            folders = emptyList(),
            isLoading = true,
            error = null
        )
        loadPickerFolders(folder.id.removePrefix("drive_"))
    }

    fun pickerJump(index: Int) {
        val picker = _folderPicker.value ?: return
        if (index !in 0 until picker.path.lastIndex) return
        val path = picker.path.take(index + 1)
        _folderPicker.value = picker.copy(path = path, folders = emptyList(), isLoading = true, error = null)
        loadPickerFolders(path.last().first)
    }

    fun pickerClose() { _folderPicker.value = null }

    private fun loadPickerFolders(parentId: String) {
        val picker = _folderPicker.value ?: return
        val email = picker.destinationEmail.ifBlank { _uiState.value.activeAccount?.email ?: return }
        viewModelScope.launch {
            val result = provider.listFolder(email, parentId)
            _folderPicker.update { current ->
                if (current == null || current.destinationEmail != email) current
                else current.copy(
                    folders = result.getOrNull()?.items?.filter { it.isDirectory }.orEmpty(),
                    isLoading = false,
                    error = result.exceptionOrNull()?.let { DriveAuth.friendlyMessage(it) }
                )
            }
        }
    }

    fun confirmFolderPicker() {
        val picker = _folderPicker.value ?: return
        val targets = picker.items
        if (targets.isEmpty()) return
        val sourceEmail = targets.first().accountId ?: _uiState.value.activeAccount?.email ?: return
        val destinationEmail = picker.destinationEmail.ifBlank { sourceEmail }
        val destination = picker.path.last().first
        val destFolderName = picker.path.last().second
        val isCrossAccount = !sourceEmail.equals(destinationEmail, ignoreCase = true)

        if (!isCrossAccount) {
            if (!picker.copy && targets.size == 1 && destination == (targets.first().parentId ?: currentParentId())) {
                _folderPicker.value = picker.copy(error = "This item is already in that folder")
                return
            }
            viewModelScope.launch {
                _folderPicker.update { it?.copy(isWorking = true, error = null) }
                var okCount = 0
                var failCount = 0
                var lastErr: Throwable? = null
                for (t in targets) {
                    val fileId = t.id.removePrefix("drive_")
                    val result = if (picker.copy) {
                        provider.copyFile(sourceEmail, fileId, "Copy of ${t.name}", destination)
                    } else {
                        provider.move(sourceEmail, fileId, destination)
                    }
                    if (result.isSuccess) okCount++
                    else { failCount++; lastErr = result.exceptionOrNull() }
                }
                if (okCount > 0) {
                    syncManager.enqueue(sourceEmail)
                    _folderPicker.value = null
                    val verb = if (picker.copy) "Copied" else "Moved"
                    val msg = when {
                        failCount == 0 && targets.size == 1 -> "$verb to $destFolderName"
                        failCount == 0 -> "$verb $okCount items to $destFolderName"
                        else -> "$verb $okCount, failed $failCount"
                    }
                    _uiState.update { it.copy(selectedIds = emptySet(), message = msg) }
                    load(reset = true, refreshing = true)
                } else {
                    _folderPicker.update {
                        it?.copy(isWorking = false, error = DriveAuth.friendlyMessage(lastErr ?: Exception("Operation failed")))
                    }
                }
            }
        } else {
            // Cross-account server-side Copy/Move (0 MB phone data) — supports single & multi-select!
            _folderPicker.value = null
            val verb = if (picker.copy) "Copying" else "Moving"
            viewModelScope.launch {
                var okItems = 0
                var failedItems = 0
                var anyTrashed = false
                var firstErr: String? = null
                for ((idx, target) in targets.withIndex()) {
                    val prefix = if (targets.size > 1) "${idx + 1}/${targets.size}: " else ""
                    _uiState.update { it.copy(busyLabel = "$verb $prefix${target.name}…") }
                    val res = provider.crossAccountTransfer(
                        sourceEmail = target.accountId ?: sourceEmail,
                        destEmail = destinationEmail,
                        item = target,
                        destParentId = destination,
                        move = !picker.copy,
                        onProgress = { done, total, currentName ->
                            val label = if (targets.size > 1) "$verb $prefix$currentName…"
                            else if (total > 1) "$verb $done/$total: $currentName…"
                            else "$verb $currentName…"
                            _uiState.update { it.copy(busyLabel = label) }
                        }
                    )
                    res.onSuccess { r ->
                        if (r.failedCount == 0) {
                            okItems++
                            if (r.trashedSource) anyTrashed = true
                        } else {
                            failedItems++
                            if (firstErr == null) firstErr = r.firstError
                        }
                    }.onFailure { e ->
                        failedItems++
                        if (firstErr == null) firstErr = DriveAuth.friendlyMessage(e)
                    }
                }
                syncManager.enqueue(sourceEmail)
                syncManager.enqueue(destinationEmail)
                val msg = when {
                    okItems == 0 -> "Failed: ${firstErr ?: "check permissions"}"
                    failedItems > 0 -> "${if (picker.copy) "Copied" else "Moved"} $okItems, failed $failedItems. Failed originals kept safe."
                    !picker.copy && anyTrashed ->
                        if (targets.size == 1) "Moved to $destFolderName ($destinationEmail). Original in Trash."
                        else "Moved $okItems items to $destFolderName ($destinationEmail). Originals in Trash."
                    else ->
                        if (targets.size == 1) "Copied to $destFolderName ($destinationEmail)"
                        else "Copied $okItems items to $destFolderName ($destinationEmail)"
                }
                _uiState.update { it.copy(busyLabel = null, selectedIds = emptySet(), message = msg) }
                if (!picker.copy && anyTrashed) {
                    load(reset = true, refreshing = true)
                }
            }
        }
    }

    /** Folder new files/folders should go into. */
    fun currentParentId(): String {
        val s = _uiState.value
        return if (s.query.isBlank() && s.section == DriveSection.MY_DRIVE) {
            s.folderPath.last().first
        } else "root"
    }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }
}
