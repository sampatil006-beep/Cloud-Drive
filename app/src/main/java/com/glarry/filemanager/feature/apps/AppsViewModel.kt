package com.glarry.filemanager.feature.apps

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.data.apps.AppEntry
import com.glarry.filemanager.data.apps.AppsProvider
import com.glarry.filemanager.data.apps.AppsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AppsTab(val label: String) {
    INSTALLED("Installed"), DEVICE("Device"), NOT_INSTALLED("Not installed"), APK_FILES("APK files")
}

enum class AppsSort(val label: String) { NAME("Name"), SIZE("Size"), UPDATED("Recently updated") }

data class AppsUiState(
    val snapshot: AppsSnapshot? = null,
    val tab: AppsTab = AppsTab.INSTALLED,
    val query: String = "",
    val sort: AppsSort = AppsSort.NAME,
    val isLoading: Boolean = true,
    val message: String? = null
) {
    private fun listFor(t: AppsTab): List<AppEntry> = when (t) {
        AppsTab.INSTALLED -> snapshot?.installed
        AppsTab.DEVICE -> snapshot?.system
        AppsTab.NOT_INSTALLED -> snapshot?.notInstalled
        AppsTab.APK_FILES -> snapshot?.apkFiles
    } ?: emptyList()

    fun countFor(t: AppsTab) = listFor(t).size

    val visible: List<AppEntry>
        get() {
            var l = listFor(tab)
            if (query.isNotBlank()) l = l.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }
            return when (sort) {
                AppsSort.NAME -> l.sortedBy { it.label.lowercase() }
                AppsSort.SIZE -> l.sortedByDescending { it.sizeBytes }
                AppsSort.UPDATED -> l.sortedByDescending { it.updatedAt }
            }
        }
}

class AppsViewModel(application: Application) : AndroidViewModel(application) {
    private val provider = AppsProvider(application)
    private val _uiState = MutableStateFlow(AppsUiState())
    val uiState: StateFlow<AppsUiState> = _uiState.asStateFlow()
    private var started = false

    fun ensureLoaded() { if (!started) refresh() }

    /** Also called when returning from install/uninstall so lists stay accurate. */
    fun refresh() {
        started = true
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = it.snapshot == null) }
            val snap = provider.load()
            _uiState.update { it.copy(snapshot = snap, isLoading = false) }
        }
    }

    fun setTab(t: AppsTab) = _uiState.update { it.copy(tab = t) }
    fun setQuery(q: String) = _uiState.update { it.copy(query = q) }
    fun setSort(s: AppsSort) = _uiState.update { it.copy(sort = s) }
    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    fun backup(entry: AppEntry) {
        val path = entry.apkPath ?: return
        viewModelScope.launch {
            val f = withContext(Dispatchers.IO) { FileActions.backupApk(getApplication(), entry.label, entry.versionName, path) }
            _uiState.update { it.copy(message = if (f != null) "Saved to Downloads/CLOUD/APKs" else "Backup failed") }
        }
    }

    fun shareInstalledApk(entry: AppEntry) {
        val path = entry.apkPath ?: return
        val app = getApplication<GlarryApp>()
        viewModelScope.launch {
            val copy = withContext(Dispatchers.IO) {
                runCatching {
                    val src = File(path)
                    val safeName = "${entry.label.ifBlank { entry.packageName }}_${entry.versionName.ifBlank { "1" }}.apk"
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val dir = File(app.cacheDir, "shared_apks").apply { mkdirs() }
                    val dst = File(dir, safeName)
                    src.inputStream().use { input -> dst.outputStream().use { output -> input.copyTo(output) } }
                    dst
                }.getOrNull()
            }
            if (copy != null) {
                FileActions.share(app, listOf(copy))
            } else {
                _uiState.update { it.copy(message = "Couldn't prepare APK for sharing") }
            }
        }
    }

    fun deleteApk(entry: AppEntry) {
        viewModelScope.launch {
            val container = getApplication<GlarryApp>().container
            val path = entry.apkPath
            val uriStr = entry.apkUri
            val ok = withContext(Dispatchers.IO) {
                when {
                    path != null -> container.trashManager.trash(File(path)).isSuccess
                    uriStr != null -> {
                        val uri = Uri.parse(uriStr)
                        container.trashManager.trashMediaUri(uri, name = entry.label).isSuccess ||
                            container.repository.safProvider.delete(uri).getOrDefault(false)
                    }
                    else -> false
                }
            }
            if (ok) _uiState.update { s ->
                s.copy(
                    snapshot = s.snapshot?.copy(apkFiles = s.snapshot.apkFiles.filterNot { it.key == entry.key }),
                    message = "Moved APK to Trash"
                )
            } else _uiState.update { it.copy(message = "Couldn't delete APK") }
        }
    }
}
