package com.glarry.filemanager.core.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object AppLockPreferences {
    private const val PREFS = "app_lock_prefs"
    private const val KEY_ENABLED = "enabled"

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = prefs.getBoolean(KEY_ENABLED, false)
    }

    fun setEnabled(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, value).apply()
        _enabled.value = value
    }

    fun canAuthenticate(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isDeviceSecure == true) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(Context.BIOMETRIC_SERVICE) as? BiometricManager
            val res = bm?.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            return res == BiometricManager.BIOMETRIC_SUCCESS
        }
        return false
    }

    fun authenticate(
        activity: Activity,
        title: String = "Unlock CLOUD",
        subtitle: String = "Use fingerprint, face, or screen lock",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()
            prompt.authenticate(
                CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onError(errString?.toString() ?: "Authentication cancelled")
                    }

                    override fun onAuthenticationFailed() {
                        // System prompt remains open for retry.
                    }
                }
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setDeviceCredentialAllowed(true)
                .build()
            prompt.authenticate(
                CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onError(errString?.toString() ?: "Authentication cancelled")
                    }
                }
            )
        } else {
            val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isDeviceSecure == true) {
                onError("Set up Android 9+ biometric lock or disable screen lock prompt")
            } else {
                onSuccess()
            }
        }
    }
}

/**
 * Streaming AES-256-GCM file encryption for the CLOUD Encrypted Vault.
 * File format: "CLDV1" (5 bytes) | salt (16 bytes) | iv (12 bytes) | originalNameLen (int) | originalName (utf8) | ciphertext+tag
 */
object VaultCrypto {
    private val MAGIC = byteArrayOf('C'.code.toByte(), 'L'.code.toByte(), 'D'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val ITERATIONS = 100_000
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    const val VAULT_EXTENSION = ".cldvault"

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        password: String,
        originalName: String
    ) {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val key = deriveKey(password.toCharArray(), salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))

        val dos = DataOutputStream(output)
        dos.write(MAGIC)
        dos.write(salt)
        dos.write(iv)
        val nameBytes = originalName.toByteArray(Charsets.UTF_8)
        dos.writeInt(nameBytes.size)
        dos.write(nameBytes)
        dos.flush()

        CipherOutputStream(output, cipher).use { cos ->
            input.copyTo(cos, bufferSize = 32 * 1024)
            cos.flush()
        }
    }

    fun readOriginalName(input: InputStream): String? = runCatching {
        val dis = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        dis.readFully(magic)
        if (!magic.contentEquals(MAGIC)) return@runCatching null
        dis.skipBytes(SALT_LEN + IV_LEN)
        val nameLen = dis.readInt()
        if (nameLen !in 1..1024) return@runCatching null
        val nameBytes = ByteArray(nameLen)
        dis.readFully(nameBytes)
        String(nameBytes, Charsets.UTF_8)
    }.getOrNull()

    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        password: String
    ): String {
        val dis = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        dis.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "Not a valid CLOUD Vault file" }

        val salt = ByteArray(SALT_LEN)
        dis.readFully(salt)
        val iv = ByteArray(IV_LEN)
        dis.readFully(iv)
        val nameLen = dis.readInt()
        require(nameLen in 1..1024) { "Corrupted Vault file header" }
        val nameBytes = ByteArray(nameLen)
        dis.readFully(nameBytes)
        val originalName = String(nameBytes, Charsets.UTF_8)

        val key = deriveKey(password.toCharArray(), salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))

        CipherInputStream(dis, cipher).use { cis ->
            cis.copyTo(output, bufferSize = 32 * 1024)
            output.flush()
        }
        return originalName
    }
}
