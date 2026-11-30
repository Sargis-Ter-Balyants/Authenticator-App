package com.example.authvault.vault

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.fragment.app.FragmentActivity
import com.example.authvault.crypto.RecordCipher
import com.example.authvault.otp.Account
import com.example.authvault.otp.Folder
import com.example.authvault.otp.OtpType
import com.example.authvault.otp.VaultSnapshot
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.ProviderException
import java.util.concurrent.Callable
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DeviceVault(context: Context) : VaultRepository {
    private val application = context.applicationContext
    private val db by lazy { VaultDatabase.open(application) }
    private val changes = Mutex()
    private val guard = Any()
    private val snapshots = MutableStateFlow<VaultSnapshot?>(null)
    override val state = snapshots.asStateFlow()
    private var epoch = 0L
    private var session: Session? = null
    private var pending: Deferred<Cipher>? = null
    private var permit: FreshAuth? = null
    private var permitExpires = 0L

    private class Session(val key: ByteArray, val alias: String, var revision: Long)

    override fun lock() {
        val prompt = synchronized(guard) {
            epoch++
            session?.key?.fill(0)
            session = null
            permit = null
            snapshots.value = null
            pending.also { pending = null }
        }
        prompt?.cancel()
    }

    private fun checkEpoch(expected: Long) {
        synchronized(guard) {
            if (epoch != expected) throw VaultException(VaultError.LOCKED)
        }
    }

    private suspend fun <T> operation(block: suspend (Long) -> T): T {
        val expected = synchronized(guard) { epoch }
        return withContext(Dispatchers.IO) {
            changes.withLock {
                checkEpoch(expected)
                try {
                    block(expected)
                } catch (
                    error: CancellationException
                ) {
                    throw error
                } catch (
                    error: VaultException
                ) {
                    throw error
                } catch (
                    _: KeyPermanentlyInvalidatedException
                ) {
                    throw VaultException(VaultError.KEY_INVALIDATED)
                } catch (
                    _: AEADBadTagException
                ) {
                    throw VaultException(VaultError.CORRUPT)
                } catch (
                    _: SQLiteDatabaseCorruptException
                ) {
                    throw VaultException(VaultError.CORRUPT)
                } catch (
                    _: SQLiteException
                ) {
                    throw VaultException(VaultError.STORAGE)
                } catch (_: ProviderException) {
                    throw VaultException(VaultError.AUTH_UNAVAILABLE)
                } catch (
                    _: GeneralSecurityException
                ) {
                    throw VaultException(VaultError.AUTH_UNAVAILABLE)
                } catch (
                    _: IllegalArgumentException
                ) {
                    throw VaultException(VaultError.INVALID_INPUT)
                } catch (_: java.io.IOException) {
                    throw VaultException(VaultError.STORAGE)
                }
            }
        }
    }

    private suspend fun prompt(activity: FragmentActivity, title: Int, cipher: Cipher, expected: Long) = coroutineScope {
        val job = async(start = CoroutineStart.LAZY) { DeviceAuth.authorize(activity, title, cipher) }
        synchronized(guard) {
            checkEpoch(expected)
            pending = job
        }
        try {
            job.await()
        } finally {
            synchronized(guard) { if (pending === job) pending = null }
        }
    }

    private fun install(expected: Long, header: Header, key: ByteArray, snapshot: VaultSnapshot) = synchronized(guard) {
        checkEpoch(expected)
        session?.key?.fill(0)
        permit = null
        session = Session(key.copyOf(), header.alias, header.revision)
        snapshots.value = snapshot
    }

    override suspend fun authenticate(activity: FragmentActivity) = operation { expected ->
        DeviceAuth.requireDeviceLock(application)
        val header = db.vault().header()
        if (header == null) {
            if (db.vault().size() != 0) throw VaultException(VaultError.CORRUPT)
            initialize(activity, VaultSnapshot(), null, expected, false)
        } else {
            val key = unwrap(activity, header, R.string.vault_auth_title, expected)
            try {
                db.runInTransaction {
                    val current = db.vault().header() ?: throw VaultException(VaultError.CONFLICT)
                    if (header.alias != current.alias) throw VaultException(VaultError.CONFLICT)
                    install(expected, current, key, RecordStore.read(db.vault(), key))
                }
            } finally {
                key.fill(0)
            }
        }
    }

    private suspend fun unwrap(activity: FragmentActivity, header: Header, title: Int, expected: Long): ByteArray {
        val cipher = prompt(activity, title, DeviceAuth.open(header), expected)
        checkEpoch(expected)
        DeviceAuth.applyBinding(cipher, header.alias)
        return cipher.doFinal(header.wrapped).also {
            if (it.size != 32) {
                it.fill(0)
                throw VaultException(VaultError.CORRUPT)
            }
        }
    }

    override suspend fun recover(activity: FragmentActivity, snapshot: VaultSnapshot) = operation { expected ->
        DeviceAuth.requireDeviceLock(application)
        val validated = snapshot.frozen().also { it.validate() }
        initialize(activity, validated, db.vault().header(), expected, true)
    }

    private suspend fun initialize(activity: FragmentActivity, snapshot: VaultSnapshot, original: Header?, expected: Long, recover: Boolean) {
        val alias = DeviceAuth.newAlias()
        val key = RecordCipher.newKey()
        var committed = false
        try {
            val cipher = prompt(activity, if (recover) R.string.vault_recover_title else R.string.vault_auth_title, DeviceAuth.create(alias), expected)
            checkEpoch(expected)
            DeviceAuth.applyBinding(cipher, alias)
            val header = Header(alias = alias, iv = cipher.iv, wrapped = cipher.doFinal(key), revision = 0)
            db.runInTransaction {
                val current = db.vault().header()
                if (current?.alias != original?.alias || current?.revision != original?.revision) throw VaultException(VaultError.CONFLICT)
                if (recover) {
                    db.vault().clear()
                } else if (db.vault().size() != 0) {
                    throw VaultException(VaultError.CORRUPT)
                }
                RecordStore.write(db.vault(), key, VaultSnapshot(), snapshot)
                db.vault().putHeader(header)
                checkEpoch(expected)
            }
            committed = true
            install(expected, header, key, snapshot)
        } finally {
            key.fill(0)
            val obsolete = if (committed) original?.alias else alias
            if (obsolete != null) runCatching { DeviceAuth.delete(obsolete) }
        }
    }

    override suspend fun freshAuth(activity: FragmentActivity): FreshAuth = operation { expected ->
        val active = synchronized(guard) { session ?: throw VaultException(VaultError.LOCKED) }
        val header = db.vault().header() ?: throw VaultException(VaultError.CORRUPT)
        if (active.alias != header.alias) throw VaultException(VaultError.CONFLICT)
        val proof = unwrap(activity, header, R.string.vault_confirm_title, expected)
        try {
            synchronized(guard) {
                checkEpoch(expected)
                if (!MessageDigest.isEqual(proof, active.key)) throw VaultException(VaultError.CORRUPT)
                FreshAuth().also {
                    permit = it
                    permitExpires = SystemClock.elapsedRealtime() + 60_000L
                }
            }
        } finally {
            proof.fill(0)
        }
    }

    private fun consume(proof: FreshAuth?) = synchronized(guard) {
        if (proof == null || proof !== permit || SystemClock.elapsedRealtime() >= permitExpires) throw VaultException(VaultError.LOCKED)
        permit = null
    }

    override suspend fun export(authorization: FreshAuth) = operation { expected ->
        synchronized(guard) {
            checkEpoch(expected)
            consume(authorization)
            state.value ?: throw VaultException(VaultError.LOCKED)
        }
    }

    private suspend fun <T> edit(transform: (VaultSnapshot) -> Pair<VaultSnapshot, T>): T = operation { expected ->
        val (active, key) = synchronized(guard) {
            val active = session ?: throw VaultException(VaultError.LOCKED)
            active to active.key.copyOf()
        }
        try {
            val (next, result, revision) = db.runInTransaction(
                Callable {
                    val dao = db.vault()
                    val header = dao.header() ?: throw VaultException(VaultError.CORRUPT)
                    if (header.alias != active.alias) throw VaultException(VaultError.CONFLICT)
                    val stored = if (header.revision == active.revision) state.value ?: throw VaultException(VaultError.LOCKED) else RecordStore.read(dao, key)
                    val (updated, result) = transform(stored)
                    updated.validate()
                    val next = updated.frozen()
                    RecordStore.write(dao, key, stored, next)
                    if (dao.bump(header.revision, active.alias) != 1) throw VaultException(VaultError.CONFLICT)
                    checkEpoch(expected)
                    Triple(next, result, header.revision + 1)
                }
            )
            synchronized(guard) {
                checkEpoch(expected)
                active.revision = revision
                snapshots.value = next
            }
            result
        } finally {
            key.fill(0)
        }
    }

    override suspend fun save(account: Account) = edit { old ->
        val existing = old.accounts.find { it.id == account.id }
        if (old.accounts.any { it.id != account.id && it.duplicates(account) }) throw VaultException(VaultError.DUPLICATE)
        val value = if (existing != null) {
            account.copy(
                counter = if (existing.type == OtpType.HOTP) existing.counter else account.counter,
                sortOrder = existing.sortOrder,
                modifiedAt = System.currentTimeMillis(),
                createdAt = existing.createdAt
            )
        } else {
            val last = old.accounts.maxOfOrNull(Account::sortOrder) ?: -1L
            if (last == Long.MAX_VALUE) throw VaultException(VaultError.CONFLICT)
            account.copy(sortOrder = last + 1)
        }
        old.copy(accounts = if (existing == null) old.accounts + value else old.accounts.map { if (it.id == value.id) value else it }) to Unit
    }

    override suspend fun delete(ids: Set<String>) = edit { old -> old.copy(accounts = old.accounts.filterNot { it.id in ids }) to Unit }

    override suspend fun advance(id: String) = edit { old ->
        val value = old.accounts.singleOrNull { it.id == id } ?: throw VaultException(VaultError.CONFLICT)
        require(value.type == OtpType.HOTP)
        if (value.counter == Long.MAX_VALUE) throw VaultException(VaultError.COUNTER_OVERFLOW)
        old.copy(accounts = old.accounts.map { if (it.id == id) value.copy(counter = value.counter + 1, modifiedAt = System.currentTimeMillis()) else it }) to
            Unit
    }

    override suspend fun saveFolder(folder: Folder) = edit { old ->
        if (old.folders.any { it.id != folder.id && it.name.equals(folder.name, ignoreCase = true) }) throw VaultException(VaultError.DUPLICATE)
        old.copy(folders = old.folders.filterNot { it.id == folder.id } + folder) to Unit
    }

    override suspend fun deleteFolder(id: String) = edit { old ->
        old.copy(
            folders = old.folders.filterNot { it.id == id },
            accounts = old.accounts.map {
                if (it.folderId == id) it.copy(folderId = null, modifiedAt = System.currentTimeMillis()) else it
            }
        ) to Unit
    }

    override suspend fun move(ids: Set<String>, folderId: String?) = edit { old ->
        require(folderId == null || old.folders.any { it.id == folderId })
        old.copy(accounts = old.accounts.map { if (it.id in ids) it.copy(folderId = folderId, modifiedAt = System.currentTimeMillis()) else it }) to Unit
    }

    override suspend fun reorder(ids: List<String>) = edit { old ->
        val order = ids.withIndex().associate { it.value to it.index.toLong() }
        require(ids.size == old.accounts.size && order.size == ids.size && old.accounts.all { it.id in order })
        old.copy(accounts = old.accounts.map { it.copy(sortOrder = order.getValue(it.id)) }) to Unit
    }

    override suspend fun importSnapshot(snapshot: VaultSnapshot, replace: Boolean, authorization: FreshAuth?): Int = edit { old ->
        val incoming = snapshot.frozen().also { it.validate() }
        if (replace) {
            consume(authorization)
            incoming to incoming.accounts.size
        } else {
            mergeSnapshots(old, incoming)
        }
    }
}
