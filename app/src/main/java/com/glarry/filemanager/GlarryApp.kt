package com.glarry.filemanager

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.glarry.filemanager.data.AppContainer
import com.glarry.filemanager.core.design.ThemePreferences
import com.glarry.filemanager.core.preferences.AppPreferences
import com.glarry.filemanager.core.security.AppLockPreferences
import com.glarry.filemanager.core.tools.PinnedFoldersStore
import com.glarry.filemanager.data.screenshot.ScreenshotAutoDeleteManager
import com.glarry.filemanager.data.local.TrashCleanupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class GlarryApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ThemePreferences.init(this)
        AppPreferences.init(this)
        AppLockPreferences.init(this)
        PinnedFoldersStore.init(this)
        ScreenshotAutoDeleteManager.init(this)
        appScope.launch {
            runCatching { container.trashManager.purgeExpired(30) }
        }
        appScope.launch {
            runCatching {
                container.repository.getActiveDriveAccount().first()?.let { account ->
                    container.driveSyncManager.syncIfStale(account.email)
                }
            }
        }
        scheduleTrashCleanup()
        runCatching { container.autoMoveManager.schedulePeriodic() }
    }

    /** Keeps the 30-day trash window enforced even when the app is rarely opened. */
    private fun scheduleTrashCleanup() {
        runCatching {
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                TrashCleanupWorker.UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<TrashCleanupWorker>(1, TimeUnit.DAYS).build()
            )
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .allowHardware(true)
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
    }
}
