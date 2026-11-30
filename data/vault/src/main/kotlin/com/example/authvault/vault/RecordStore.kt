package com.example.authvault.vault

import com.example.authvault.crypto.RecordCipher
import com.example.authvault.crypto.RecordCipher.Purpose
import com.example.authvault.otp.Account
import com.example.authvault.otp.Folder
import com.example.authvault.otp.VaultSnapshot
import java.util.Collections
import kotlinx.serialization.json.Json

internal fun VaultSnapshot.frozen() = VaultSnapshot(
    Collections.unmodifiableList(ArrayList(accounts)),
    Collections.unmodifiableList(ArrayList(folders))
)

internal object RecordStore {
    private val json = Json { encodeDefaults = true }

    fun read(dao: VaultDao, key: ByteArray): VaultSnapshot {
        val accounts = ArrayList<Account>()
        val folders = ArrayList<Folder>()
        try {
            for (record in dao.records()) {
                val purpose = Purpose.valueOf(record.kind)
                val bytes = RecordCipher.open(key, record.id, purpose, record.payload)
                try {
                    when (purpose) {
                        Purpose.ACCOUNT ->
                            accounts +=
                                json.decodeFromString<Account>(bytes.decodeToString(throwOnInvalidSequence = true)).also { require(it.id == record.id) }
                        Purpose.FOLDER ->
                            folders +=
                                json.decodeFromString<Folder>(bytes.decodeToString(throwOnInvalidSequence = true)).also { require(it.id == record.id) }
                    }
                } finally {
                    bytes.fill(0)
                }
            }
            return VaultSnapshot(accounts, folders).apply { validate() }.frozen()
        } catch (_: IllegalArgumentException) {
            throw VaultException(VaultError.CORRUPT)
        } catch (_: java.security.GeneralSecurityException) {
            throw VaultException(VaultError.CORRUPT)
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw VaultException(VaultError.CORRUPT)
        }
    }

    fun write(dao: VaultDao, key: ByteArray, old: VaultSnapshot, updated: VaultSnapshot) {
        fun <T> delta(left: List<T>, right: List<T>, id: (T) -> String, kind: Purpose, encode: (T) -> String) {
            val previous = left.associateBy(id)
            val ids = right.mapTo(hashSetOf(), id)
            previous.keys.filterNot(ids::contains).forEach { dao.delete(it, kind.name) }
            right.forEach { record ->
                val identifier = id(record)
                if (record != previous[identifier]) {
                    val bytes = encode(record).encodeToByteArray()
                    try {
                        dao.put(SealedRecord(identifier, kind.name, RecordCipher.seal(key, identifier, kind, bytes)))
                    } finally {
                        bytes.fill(0)
                    }
                }
            }
        }
        delta(old.accounts, updated.accounts, Account::id, Purpose.ACCOUNT) { json.encodeToString(it) }
        delta(old.folders, updated.folders, Folder::id, Purpose.FOLDER) { json.encodeToString(it) }
    }
}

internal fun mergeSnapshots(stored: VaultSnapshot, incoming: VaultSnapshot): Pair<VaultSnapshot, Int> {
    incoming.validate()
    val folders = stored.folders.associateByTo(linkedMapOf(), Folder::id)
    val mapping = hashMapOf<String, String>()
    for (folder in incoming.folders) {
        val mapped = when {
            folders[folder.id] == folder -> folder
            else -> folders.values.firstOrNull { it.name == folder.name } ?: if (folder.id in folders) Folder(folder.name) else folder
        }
        folders[mapped.id] = mapped
        mapping[folder.id] = mapped.id
    }
    val accounts = stored.accounts.toMutableList()
    val ids = accounts.mapTo(hashSetOf(), Account::id)
    val identities = accounts.mapTo(hashSetOf(), ::identity)
    var added = 0
    for (account in incoming.accounts) {
        if (account.id in ids || !identities.add(identity(account))) continue
        ids += account.id
        accounts += account.copy(folderId = account.folderId?.let(mapping::getValue))
        added++
    }
    return VaultSnapshot(accounts, folders.values.toList()) to added
}

private class TokenIdentity(
    val secret: String,
    val type: com.example.authvault.otp.OtpType,
    val algorithm: com.example.authvault.otp.Algorithm,
    val digits: Int,
    val period: Int
) {
    override fun equals(other: Any?) = other is TokenIdentity && secret == other.secret && type == other.type &&
        algorithm == other.algorithm && digits == other.digits && period == other.period
    override fun hashCode() = java.util.Objects.hash(secret, type, algorithm, digits, period)
}
private fun identity(account: Account) = TokenIdentity(
    account.secret.trimEnd('=').uppercase(java.util.Locale.ROOT),
    account.type,
    account.algorithm,
    account.digits,
    if (account.type == com.example.authvault.otp.OtpType.TOTP) account.period else 0
)
