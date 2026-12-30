package com.glarry.filemanager.data

import android.content.Context
import com.glarry.filemanager.core.network.NetworkMonitor
import com.glarry.filemanager.data.automove.AutoMoveManager
import com.glarry.filemanager.data.drive.DrivePowerTools
import com.glarry.filemanager.data.drive.DriveSyncManager
import com.glarry.filemanager.data.local.TrashManager
import com.glarry.filemanager.data.local.db.AppDatabase
import com.glarry.filemanager.data.repository.FileRepository
import com.glarry.filemanager.data.transfer.TransferManager

/**
 * One shared object graph for the whole app. ViewModels used to each build their own
 * repository; this keeps Room, Drive auth and the transfer queue consistent.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val repository: FileRepository by lazy { FileRepository(appContext) }
    val transferManager: TransferManager by lazy { TransferManager(appContext) }
    val trashManager: TrashManager by lazy { TrashManager(appContext) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val driveSyncManager: DriveSyncManager by lazy {
        DriveSyncManager(appContext, repository.driveProvider, AppDatabase.getInstance(appContext))
    }
    val autoMoveManager: AutoMoveManager by lazy {
        AutoMoveManager(appContext, repository.driveProvider, driveSyncManager)
    }
    val drivePowerTools: DrivePowerTools by lazy {
        DrivePowerTools(repository.accountManager)
    }
}
