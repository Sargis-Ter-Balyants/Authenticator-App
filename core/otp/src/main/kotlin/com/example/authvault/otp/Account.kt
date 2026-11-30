package com.example.authvault.otp

import java.util.UUID
import kotlinx.serialization.Serializable

enum class Algorithm { SHA1, SHA256, SHA512 }
enum class OtpType { HOTP, TOTP }

@Serializable
data class Account(
    val label: String,
    val secret: String,
    val issuer: String = "",
    val type: OtpType = OtpType.TOTP,
    val algorithm: Algorithm = Algorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30,
    val counter: Long = 0,
    val id: String = UUID.randomUUID().toString(),
    val folderId: String? = null,
    val favorite: Boolean = false,
    val sortOrder: Long = 0,
    val icon: String = "",
    val color: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = createdAt,
    val schemaVersion: Int = 1,
) {
    init {
        require(schemaVersion == 1 && validId(id) && (folderId == null || validId(folderId)))
        require(label.isNotBlank() && label.length <= 512 && issuer.length <= 512)
        require(':' !in label && ':' !in issuer && label.none(Char::isISOControl) && issuer.none(Char::isISOControl))
        require(digits == 6 || digits == 8)
        require(period > 0 && counter >= 0 && createdAt >= 0 && modifiedAt >= 0)
        require(icon.length <= 64 && color.length <= 64 && notes.length <= 4096)
        Base32.decode(secret).fill(0)
    }

    fun duplicates(other: Account): Boolean =
        type == other.type && algorithm == other.algorithm && digits == other.digits &&
            (type == OtpType.HOTP || period == other.period) &&
            secret.trimEnd('=').equals(other.secret.trimEnd('='), ignoreCase = true)

    override fun toString() = "Account([redacted])"
}

internal fun validId(value: String): Boolean =
    value.length == 36 && runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

@Serializable
data class Folder(val name: String, val id: String = UUID.randomUUID().toString()) {
    init {
        require(validId(id) && name.isNotBlank() && name.length <= 128 && name.none(Char::isISOControl))
    }
    override fun toString() = "Folder([redacted])"
}

@Serializable
data class VaultSnapshot(val accounts: List<Account> = emptyList(), val folders: List<Folder> = emptyList()) {
    fun validate() {
        val folderIds = folders.mapTo(hashSetOf()) { it.id }
        require(folderIds.size == folders.size && accounts.mapTo(hashSetOf()) { it.id }.size == accounts.size)
        require(accounts.all { it.folderId == null || it.folderId in folderIds })
    }

    override fun toString() = "VaultSnapshot([redacted])"
}
