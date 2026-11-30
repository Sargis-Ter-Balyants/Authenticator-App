package com.example.authvault.commerce

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Only server-verified purchases enter this cache. A separate key allows offline appearance before vault unlock. */
internal class PurchaseCache(context: Context) {
    private val prefs = context.getSharedPreferences("play-entitlement", Context.MODE_PRIVATE)
    private val alias = "authvault.purchase.receipt.v1"
    private val aad = (context.packageName + "/" + BuildConfig.PRODUCT + "/1").toByteArray()
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
        )
        return generator.generateKey()
    }
    fun read(): String? {
        val value = prefs.getString("receipt", null) ?: return null
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        require(bytes.size in 29..4200)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(bytes, 12, bytes.size - 12)
        return try {
            plaintext.toString(Charsets.UTF_8)
        } finally {
            plaintext.fill(0)
        }
    }
    fun write(token: String?) {
        if (token == null) {
            check(prefs.edit().remove("receipt").commit())
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(aad)
        val plain = token.toByteArray()
        val body = try {
            cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
        check(prefs.edit().putString("receipt", Base64.encodeToString(cipher.iv + body, Base64.NO_WRAP)).commit())
    }
}
