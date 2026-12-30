package com.glarry.filemanager.domain.usecase

import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.File
import java.io.FileOutputStream

enum class ArchiveFormat(val ext: String, val label: String) {
    ZIP("zip", "ZIP (AES-256 password)"),
    SEVEN_Z("7z", "7z (High compression)")
}

object ArchiveManager {
    val SUPPORTED_EXTRACT_EXTENSIONS = setOf("zip", "7z", "rar")

    fun isExtractable(extension: String): Boolean =
        extension.lowercase() in SUPPORTED_EXTRACT_EXTENSIONS

    /** Safe path guard preventing Zip-Slip / path traversal attacks. */
    private fun safeTarget(destDir: File, entryName: String): File {
        val base = destDir.canonicalFile
        val out = File(base, entryName).canonicalFile
        require(out.path.startsWith(base.path + File.separator) || out == base) {
            "Unsafe archive entry path: $entryName"
        }
        return out
    }

    suspend fun extractArchive(
        archiveFile: File,
        destinationDir: File,
        password: String? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = archiveFile.extension.lowercase()
            if (!destinationDir.exists()) destinationDir.mkdirs()
            when (ext) {
                "zip" -> extractZip(archiveFile, destinationDir, password)
                "7z" -> extract7z(archiveFile, destinationDir, password)
                "rar" -> extractRar(archiveFile, destinationDir)
                else -> error("Unsupported archive format: .$ext")
            }
        }
    }

    private fun extractZip(archive: File, destDir: File, password: String?): Int {
        val zf = if (!password.isNullOrEmpty()) ZipFile(archive, password.toCharArray()) else ZipFile(archive)
        if (zf.isEncrypted && password.isNullOrEmpty()) {
            throw PasswordRequiredException("This ZIP archive is password-protected")
        }
        val headers = try {
            zf.fileHeaders
        } catch (e: ZipException) {
            throw if (e.type == ZipException.Type.WRONG_PASSWORD) IllegalArgumentException("Wrong password") else e
        }
        // Validate every entry before extracting anything.
        for (h in headers) safeTarget(destDir, h.fileName)
        try {
            zf.extractAll(destDir.absolutePath)
        } catch (e: ZipException) {
            throw if (e.type == ZipException.Type.WRONG_PASSWORD) IllegalArgumentException("Wrong password") else e
        }
        return headers.count { !it.isDirectory }
    }

    private fun extract7z(archive: File, destDir: File, password: String?): Int {
        val builder = SevenZFile.builder().setFile(archive)
        if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
        val sz = try {
            builder.get()
        } catch (e: Exception) {
            if (e.message?.contains("password", ignoreCase = true) == true) {
                throw PasswordRequiredException("This 7z archive requires a password")
            }
            throw e
        }
        var count = 0
        sz.use { reader ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val entry = try {
                    reader.nextEntry
                } catch (e: Exception) {
                    if (e.message?.contains("password", ignoreCase = true) == true ||
                        e.cause?.message?.contains("password", ignoreCase = true) == true
                    ) {
                        throw if (password.isNullOrEmpty()) {
                            PasswordRequiredException("This 7z archive is password-protected")
                        } else {
                            IllegalArgumentException("Wrong password for 7z archive")
                        }
                    }
                    throw e
                } ?: break

                val target = safeTarget(destDir, entry.name)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        while (true) {
                            val n = reader.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    count++
                }
            }
        }
        return count
    }

    private fun extractRar(archive: File, destDir: File): Int {
        var count = 0
        try {
            Archive(archive).use { rar ->
                var header = rar.nextFileHeader()
                while (header != null) {
                    if (header.isEncrypted) {
                        throw PasswordRequiredException("Encrypted RAR archives are not supported by junrar")
                    }
                    val target = safeTarget(destDir, header.fileName.replace('\\', '/'))
                    if (header.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out -> rar.extractFile(header, out) }
                        count++
                    }
                    header = rar.nextFileHeader()
                }
            }
        } catch (e: RarException) {
            throw IllegalStateException("Could not extract RAR (RAR5 archives require native unrar): ${e.message}")
        }
        return count
    }

    suspend fun compressFiles(
        sources: List<File>,
        outputFile: File,
        format: ArchiveFormat,
        password: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(sources.isNotEmpty()) { "Select at least one file or folder" }
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()
            when (format) {
                ArchiveFormat.ZIP -> {
                    val zf = if (!password.isNullOrEmpty()) {
                        ZipFile(outputFile, password.toCharArray())
                    } else {
                        ZipFile(outputFile)
                    }
                    val params = ZipParameters().apply {
                        compressionLevel = CompressionLevel.NORMAL
                        if (!password.isNullOrEmpty()) {
                            isEncryptFiles = true
                            encryptionMethod = EncryptionMethod.AES
                            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                        }
                    }
                    for (src in sources) {
                        if (src.isDirectory) zf.addFolder(src, params)
                        else if (src.isFile) zf.addFile(src, params)
                    }
                }
                ArchiveFormat.SEVEN_Z -> {
                    SevenZOutputFile(outputFile).use { sz ->
                        val buf = ByteArray(64 * 1024)
                        fun addEntry(file: File, baseName: String) {
                            if (file.isDirectory) {
                                val children = file.listFiles().orEmpty()
                                for (child in children) {
                                    addEntry(child, "$baseName/${child.name}")
                                }
                            } else if (file.isFile) {
                                val entry = sz.createArchiveEntry(file, baseName)
                                sz.putArchiveEntry(entry)
                                file.inputStream().use { input ->
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n <= 0) break
                                        sz.write(buf, 0, n)
                                    }
                                }
                                sz.closeArchiveEntry()
                            }
                        }
                        for (src in sources) {
                            addEntry(src, src.name)
                        }
                        sz.finish()
                    }
                }
            }
            outputFile
        }
    }
}

class PasswordRequiredException(message: String) : Exception(message)
