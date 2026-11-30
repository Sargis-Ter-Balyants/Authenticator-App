package com.example.authvault.vault

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.biometric.BiometricPrompt.AuthenticationCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal object DeviceAuth {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val PREFIX = "authvault.wrap.v1."
    fun newAlias() = PREFIX + UUID.randomUUID()
    private fun store() = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    fun delete(alias: String) {
        if (alias.startsWith(PREFIX)) store().deleteEntry(alias)
    }
    fun create(alias: String): Cipher {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            .build()
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    }
    fun open(header: Header): Cipher {
        require(header.alias.startsWith(PREFIX) && header.iv.size == 12 && header.wrapped.size == 48)
        val key = store().getKey(header.alias, null) as? SecretKey ?: throw VaultException(VaultError.KEY_INVALIDATED)
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, header.iv)) }
    }
    fun applyBinding(cipher: Cipher, alias: String) = cipher.updateAAD("AuthVault/DEK/1/$alias".toByteArray(Charsets.US_ASCII))
    fun requireDeviceLock(context: Context) {
        val guard = context.getSystemService(KeyguardManager::class.java)
        if (!guard.isDeviceSecure) throw VaultException(VaultError.DEVICE_LOCK_REQUIRED)
        if (guard.isDeviceLocked) throw VaultException(VaultError.AUTH_UNAVAILABLE)
    }
    private fun errorReason(code: Int) = when (code) {
        BiometricPrompt.ERROR_CANCELED, BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON -> VaultError.AUTH_CANCELED
        BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> VaultError.AUTH_LOCKOUT
        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> VaultError.DEVICE_LOCK_REQUIRED
        else -> VaultError.AUTH_UNAVAILABLE
    }

    suspend fun authorize(activity: FragmentActivity, title: Int, cipher: Cipher): Cipher = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            val executor = ContextCompat.getMainExecutor(activity)
            val prompt = BiometricPrompt(
                activity,
                executor,
                object : AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (!continuation.isActive) return
                        if (result.cryptoObject?.cipher === cipher) {
                            continuation.resume(cipher)
                        } else {
                            continuation.resumeWithException(VaultException(VaultError.AUTH_UNAVAILABLE))
                        }
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (!continuation.isActive) return
                        val reason = errorReason(errorCode)
                        continuation.resumeWithException(VaultException(reason))
                    }
                }
            )
            continuation.invokeOnCancellation { executor.execute { prompt.cancelAuthentication() } }
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(activity.getString(title))
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        }
    }
}
