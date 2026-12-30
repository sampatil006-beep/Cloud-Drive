package com.glarry.filemanager.core.security

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class FastVaultItem(
    val blobFile: File,
    val originalName: String,
    val originalSize: Long,
    val lockedAt: Long
)

/**
 * Lightning-fast Vault using a hardware-backed Android Keystore AES-256-GCM master key.
 * Zero PBKDF2 delay — encrypts/decrypts at full hardware AES-NI / ARMv8-CE speed using 1 MB chunks.
 * Stored inside a hidden `.cloud_vault` folder with `.nomedia` so Gallery/MediaStore never indexes it.
 */
object FastVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "cloud_fast_vault_key_v1"
    private const val MAGIC = 0x434C5632 // "CLV2"
    private const val CHUNK_SIZE = 1024 * 1024 // 1 MB hardware-accelerated chunks
    private const val TAG_BITS = 128

    private fun vaultDir(): File {
        val dir = File(Environment.getExternalStorageDirectory(), ".cloud_vault")
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    /** Encrypts and moves [source] into the hidden Vault immediately, then removes the original. */
    fun moveToVault(context: Context, source: File): Result<FastVaultItem> = runCatching {
        require(source.isFile) { "Only files can be moved to Vault" }
        val key = getOrCreateKey()
        val target = File(vaultDir(), "${UUID.randomUUID()}.clv2")
        val origName = source.name
        val origSize = source.length()
        val lockedAt = System.currentTimeMillis()
        val nameBytes = origName.toByteArray(Charsets.UTF_8)

        val buf = ByteArray(CHUNK_SIZE)
        target.outputStream().buffered(CHUNK_SIZE).use { fos ->
            val dos = DataOutputStream(fos)
            dos.writeInt(MAGIC)
            dos.writeLong(origSize)
            dos.writeLong(lockedAt)
            dos.writeInt(nameBytes.size)
            dos.write(nameBytes)
            // Chunked AES-GCM: each chunk has its own fresh hardware-generated IV so huge files
            // stream in constant RAM at peak speed.
            source.inputStream().buffered(CHUNK_SIZE).use { fis ->
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, key)
                    val iv = cipher.iv
                    val enc = cipher.doFinal(buf, 0, read)
                    dos.writeInt(iv.size)
                    dos.write(iv)
                    dos.writeInt(enc.size)
                    dos.write(enc)
                }
            }
            dos.writeInt(-1) // EOF marker
            dos.flush()
        }

        // Verify blob exists and is non-empty before removing original file.
        check(target.exists() && target.length() > origSize) { "Vault write verification failed" }
        val origPath = source.absolutePath
        check(source.delete()) { "Encrypted to Vault, but could not remove original file" }
        MediaScannerConnection.scanFile(context, arrayOf(origPath), null, null)
        FastVaultItem(target, origName, origSize, lockedAt)
    }

    fun listItems(): List<FastVaultItem> {
        val dir = vaultDir()
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".clv2") }.orEmpty()
        return files.mapNotNull { readHeader(it) }.sortedByDescending { it.lockedAt }
    }

    private fun readHeader(blob: File): FastVaultItem? = runCatching {
        blob.inputStream().use { fis ->
            val dis = DataInputStream(fis)
            if (dis.readInt() != MAGIC) return@runCatching null
            val origSize = dis.readLong()
            val lockedAt = dis.readLong()
            val nameLen = dis.readInt()
            if (nameLen !in 1..1024) return@runCatching null
            val nameBytes = ByteArray(nameLen)
            dis.readFully(nameBytes)
            FastVaultItem(blob, String(nameBytes, Charsets.UTF_8), origSize, lockedAt)
        }
    }.getOrNull()

    fun decryptToFile(item: FastVaultItem, destFile: File): Result<File> = runCatching {
        val key = getOrCreateKey()
        destFile.parentFile?.mkdirs()
        item.blobFile.inputStream().buffered(CHUNK_SIZE).use { fis ->
            val dis = DataInputStream(fis)
            require(dis.readInt() == MAGIC) { "Invalid Vault blob" }
            dis.readLong() // origSize
            dis.readLong() // lockedAt
            val nameLen = dis.readInt()
            dis.skipBytes(nameLen)
            destFile.outputStream().buffered(CHUNK_SIZE).use { fos ->
                while (true) {
                    val ivLen = dis.readInt()
                    if (ivLen == -1) break
                    val iv = ByteArray(ivLen)
                    dis.readFully(iv)
                    val encLen = dis.readInt()
                    val enc = ByteArray(encLen)
                    dis.readFully(enc)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                    fos.write(cipher.doFinal(enc))
                }
                fos.flush()
            }
        }
        destFile
    }

    fun restoreToDownloads(context: Context, item: FastVaultItem): Result<File> = runCatching {
        val outDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "CLOUD/Restored").apply { mkdirs() }
        val dst = uniqueFile(outDir, item.originalName)
        decryptToFile(item, dst).getOrThrow()
        item.blobFile.delete()
        MediaScannerConnection.scanFile(context, arrayOf(dst.absolutePath), null, null)
        dst
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) ".${name.substringAfterLast('.')}" else ""
        var i = 1
        while (f.exists()) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }
}
