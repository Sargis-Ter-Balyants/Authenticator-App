package com.example.authvault.commerce

import android.content.Context
import android.util.Base64
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class PurchaseVerifier(private val context: Context) {
    private val manager by lazy { IntegrityManagerFactory.createStandard(context) }
    suspend fun verify(token: String): String = withContext(Dispatchers.IO) {
        val provider = manager.prepareIntegrityToken(
            StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
                .setCloudProjectNumber(BuildConfig.CLOUD_PROJECT.toLong()).build()
        ).await()
        // Org.json escapes slash characters. Bind unambiguously using newline separators instead.
        val binding = listOf(context.packageName, BuildConfig.PRODUCT, token).joinToString("\n")
        val hash = MessageDigest.getInstance("SHA-256").digest(binding.toByteArray())
        val integrity = provider.request(
            StandardIntegrityManager.StandardIntegrityTokenRequest.builder()
                .setRequestHash(Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)).build()
        ).await()
        val connection = URL(BuildConfig.VERIFY_URL).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.setRequestProperty("Content-Type", "application/json")
            val bytes = JSONObject().put("packageName", context.packageName).put("productId", BuildConfig.PRODUCT)
                .put("purchaseToken", token).put("integrityToken", integrity.token()).toString().toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            check(connection.responseCode == 200)
            connection.inputStream.bufferedReader().use { reader ->
                val out = StringBuilder()
                val buffer = CharArray(128)
                var count = reader.read(buffer)
                while (count >= 0) {
                    require(out.length + count <= 1024)
                    out.append(buffer, 0, count)
                    count = reader.read(buffer)
                }
                JSONObject(out.toString()).getString("status")
            }
        } finally {
            connection.disconnect()
        }
    }
}
