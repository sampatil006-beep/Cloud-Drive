package com.glarry.filemanager.core.common

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.glarry.filemanager.domain.model.StorageItem
import java.io.File

/** Open / share / delete / install helpers shared by every screen. */
object FileActions {

    fun mimeOf(file: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"

    private fun uriFor(context: Context, file: File): Uri? = try {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (_: Exception) {
        null
    }

    private fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast(context, "No app found to do that")
        }
    }

    fun toast(context: Context, message: String) =
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()

    fun open(context: Context, file: File) {
        if (!file.exists()) {
            toast(context, "File no longer exists")
            return
        }
        if (file.extension.equals("apk", true)) {
            installApk(context, file)
            return
        }
        val uri = uriFor(context, file)
        if (uri == null) {
            toast(context, "This storage location can't be shared with another app directly")
            return
        }
        openUri(context, uri, mimeOf(file), file.name)
    }

    fun openItem(context: Context, item: StorageItem) {
        val file = item.file
        if (file != null) open(context, file)
        else if (item.uriString.startsWith("content://", true)) {
            if (item.extension.equals("apk", true)) {
                installApkUri(context, Uri.parse(item.uriString))
            } else {
                openUri(context, Uri.parse(item.uriString), item.mimeType, item.name)
            }
        } else toast(context, "This item has no accessible location")
    }

    fun openUri(context: Context, uri: Uri, mimeType: String = "*/*", title: String = "Open with") {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newUri(context.contentResolver, title, uri)
        }
        launch(context, Intent.createChooser(view, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    fun editImage(context: Context, file: File) {
        if (!file.exists()) {
            toast(context, "File no longer exists")
            return
        }
        val uri = uriFor(context, file)
        if (uri == null) {
            toast(context, "Could not open editor for this file")
            return
        }
        val edit = Intent(Intent.ACTION_EDIT).apply {
            setDataAndType(uri, mimeOf(file).takeIf { it.startsWith("image/") } ?: "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri)
        }
        launch(
            context,
            Intent.createChooser(edit, "Edit screenshot")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        )
    }

    fun share(context: Context, files: List<File>) {
        val existing = files.filter { it.exists() && it.isFile }
        if (existing.isEmpty()) {
            toast(context, "Nothing to share")
            return
        }
        val uris = ArrayList<Uri>()
        val mimes = ArrayList<String>()
        for (file in existing) {
            val uri = uriFor(context, file) ?: continue
            uris.add(uri)
            mimes.add(mimeOf(file))
        }
        if (uris.isEmpty()) {
            toast(context, "Could not prepare files to share")
            return
        }
        shareUris(context, uris, mimes)
    }

    fun shareItems(context: Context, items: List<StorageItem>) {
        val valid = items.mapNotNull { item ->
            val file = item.file
            when {
                file != null && file.isFile -> uriFor(context, file)?.let { it to mimeOf(file) }
                item.uriString.startsWith("content://", true) -> Uri.parse(item.uriString) to item.mimeType
                else -> null
            }
        }
        shareUris(context, valid.map { it.first }, valid.map { it.second })
    }

    fun shareUris(context: Context, uris: List<Uri>, mimeTypes: List<String> = emptyList()) {
        if (uris.isEmpty()) {
            toast(context, "Nothing to share")
            return
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeTypes.firstOrNull()?.ifBlank { "*/*" } ?: "*/*"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = android.content.ClipData.newUri(context.contentResolver, "Shared file", uris.first())
            }
        } else {
            val types = mimeTypes.map { it.substringBefore('/').ifBlank { "*" } }.toSet()
            val clip = android.content.ClipData.newUri(context.contentResolver, "Shared files", uris.first())
            uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = if (types.size == 1 && types.first() != "*") "${types.first()}/*" else "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                clipData = clip
            }
        }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launch(context, Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Deletes and tells MediaStore so the item disappears from Gallery instantly. */
    fun delete(context: Context, file: File): Boolean {
        val ok = if (file.isDirectory) file.deleteRecursively() else file.delete()
        if (ok) scan(context, listOf(file.absolutePath))
        return ok
    }

    fun scan(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null, null)
    }

    // ---- Apps -------------------------------------------------------------------------------

    fun installApk(context: Context, file: File) {
        if (!file.exists() || !file.isFile) {
            toast(context, "APK file is unavailable")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            toast(context, "Allow CLOUD to install apps, then tap Install again")
            launch(
                context,
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
            return
        }
        val uri = uriFor(context, file)
        if (uri == null) {
            toast(context, "Could not prepare APK for installation")
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri)
        }
        launch(context, intent)
    }

    fun installApkUri(context: Context, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            toast(context, "Allow CLOUD to install apps, then tap Install again")
            launch(
                context,
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newUri(context.contentResolver, "APK", uri)
        }
        launch(context, intent)
    }

    fun uninstall(context: Context, packageName: String) {
        launch(context, Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
    }

    fun launchApp(context: Context, packageName: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) toast(context, "This app can't be opened directly") else launch(context, intent)
    }

    fun appInfo(context: Context, packageName: String) {
        launch(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }

    /** Copies an installed app's base APK into Downloads/CLOUD/APKs. */
    fun backupApk(context: Context, label: String, version: String, apkPath: String): File? {
        return try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "CLOUD/APKs"
            ).apply { mkdirs() }
            val safe = label.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val target = File(dir, "$safe-$version.apk")
            File(apkPath).inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            scan(context, listOf(target.absolutePath))
            target
        } catch (e: Exception) {
            null
        }
    }

    fun downloadsDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
}
