package com.example.authvault.vault

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyInfo
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.authvault.crypto.RecordCipher
import com.example.authvault.otp.Account
import com.example.authvault.otp.Base32
import com.example.authvault.otp.Folder
import com.example.authvault.otp.VaultSnapshot
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.SecretKeyFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageChecks {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun wrappedKeyOperationRequiresAuthenticationOnDevice() {
        assumeTrue(context.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        val alias = DeviceAuth.newAlias()
        try {
            val cipher = DeviceAuth.create(alias)
            val handle = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as javax.crypto.SecretKey
            val info = SecretKeyFactory.getInstance("AES", "AndroidKeyStore").getKeySpec(handle, KeyInfo::class.java) as KeyInfo
            assertTrue(info.isUserAuthenticationRequired)
            assertEquals(256, info.keySize)
            assertEquals(null, handle.encoded)
            assertTrue(
                runCatching {
                    DeviceAuth.applyBinding(cipher, alias)
                    cipher.doFinal(ByteArray(32))
                }.isFailure
            )
        } finally {
            DeviceAuth.delete(alias)
        }
    }

    @Test fun encryptsAndAuthenticatesOneThousandRecords() {
        val key = RecordCipher.newKey()
        val db = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build()
        try {
            val input = VaultSnapshot(
                (1..1000).map {
                    Account("synthetic-account-$it", Base32.encode(ByteBuffer.allocate(16).putLong(it.toLong()).putLong(641938).array()), "example.invalid")
                }
            )
            val dao = db.vault()
            val start = SystemClock.elapsedRealtime()
            db.runInTransaction { RecordStore.write(dao, key, VaultSnapshot(), input) }
            val stored = SystemClock.elapsedRealtime()
            val restored = RecordStore.read(dao, key)
            val end = SystemClock.elapsedRealtime()
            assertEquals(input.accounts.associateBy(Account::id), restored.accounts.associateBy(Account::id))
            val timing = "1,000 records, encrypted insert ${stored - start} ms, decrypted read ${end - stored} ms"
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", timing + "\n") })
            val record = dao.records().first()
            val blob = record.payload.toString(Charsets.ISO_8859_1)
            assertFalse(blob.contains("synthetic-account-"))
            assertFalse(blob.contains("example.invalid"))
            record.payload[record.payload.lastIndex] = (record.payload.last().toInt() xor 1).toByte()
            dao.put(record)
            val error = assertThrows(VaultException::class.java) { RecordStore.read(dao, key) }
            assertEquals(VaultError.CORRUPT, error.reason)
            assertEquals(1000, dao.size())
        } finally {
            key.fill(0)
            db.close()
        }
    }

    @Test fun rollbackPreservesRowsAndMergeSkipsDuplicates() {
        val db = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build()
        val key = RecordCipher.newKey()
        try {
            val folder = Folder("Lab")
            val original = Account("synthetic", "MY", folderId = folder.id)
            val before = VaultSnapshot(listOf(original), listOf(folder))
            val incomingFolder = folder.copy(name = "Imported")
            val incoming =
                VaultSnapshot(
                    listOf(original.copy(id = UUID.randomUUID().toString()), Account("different", "MZXQ", folderId = folder.id)),
                    listOf(incomingFolder)
                )
            val (merged, count) = mergeSnapshots(before, incoming)
            assertEquals(1, count)
            assertEquals(2, merged.folders.size)
            assertEquals(incomingFolder.name, merged.folders.single { it.id == merged.accounts.last().folderId }.name)
            val dao = db.vault()
            db.runInTransaction { RecordStore.write(dao, key, VaultSnapshot(), before) }
            assertThrows(IllegalStateException::class.java) {
                db.runInTransaction {
                    RecordStore.write(dao, key, before, merged)
                    error("Synthetic transaction interruption")
                }
            }
            assertEquals(before, RecordStore.read(dao, key))
        } finally {
            key.fill(0)
            db.close()
        }
    }

    @Test fun unreadableDatabaseIsPreserved() {
        val name = "damaged-${UUID.randomUUID()}.db"
        val path = context.getDatabasePath(name)
        val original = ByteArray(8192) { ((it * 17 + 81) % 256).toByte() }
        path.parentFile?.mkdirs()
        path.writeBytes(original)
        val db = VaultDatabase.open(context, name)
        try {
            assertTrue(runCatching { db.vault().records() }.isFailure)
            assertTrue(path.exists())
            assertArrayEquals(original, path.readBytes())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun schemaUpgradePreservesOriginalCiphertext() {
        val file = "migration-${UUID.randomUUID()}.db"
        val bytes = ByteArray(64) { it.toByte() }
        context.getDatabasePath(file).parentFile?.mkdirs()
        context.openOrCreateDatabase(file, Context.MODE_PRIVATE, null).use { sql ->
            sql.execSQL(
                "CREATE TABLE vault_header(slot INTEGER NOT NULL PRIMARY KEY, alias TEXT NOT NULL, iv BLOB NOT NULL, wrapped BLOB NOT NULL, revision INTEGER NOT NULL)"
            )
            sql.execSQL("CREATE TABLE vault_record(id TEXT NOT NULL, kind TEXT NOT NULL, payload BLOB NOT NULL, PRIMARY KEY(id,kind))")
            sql.execSQL("INSERT INTO vault_record(id,kind,payload) VALUES(?,?,?)", arrayOf(UUID.randomUUID().toString(), "ACCOUNT", bytes))
            sql.version = 1
        }
        val db = Room.databaseBuilder(context, VaultDatabase::class.java, file).addMigrations(VaultDatabase.upgrade1).build()
        try {
            assertArrayEquals(bytes, db.vault().records().single().payload)
            assertEquals(2, db.openHelper.readableDatabase.version)
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='index' AND name='vault_record_kind'").use {
                assertTrue(it.moveToNext())
            }
        } finally {
            db.close()
            context.deleteDatabase(file)
        }
    }
}
