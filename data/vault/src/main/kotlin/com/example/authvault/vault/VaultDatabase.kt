package com.example.authvault.vault

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

@Entity(tableName = "vault_header")
internal class Header(@PrimaryKey val slot: Int = 1, val alias: String, val iv: ByteArray, val wrapped: ByteArray, val revision: Long)

@Entity(tableName = "vault_record", primaryKeys = ["id", "kind"], indices = [Index(value = ["kind"], name = "vault_record_kind")])
internal class SealedRecord(val id: String, val kind: String, val payload: ByteArray)

@Dao
internal interface VaultDao {
    @Query("SELECT * FROM vault_header WHERE slot=1")
    fun header(): Header?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putHeader(value: Header)

    @Query("UPDATE vault_header SET revision=revision+1 WHERE slot=1 AND revision=:revision AND alias=:alias")
    fun bump(revision: Long, alias: String): Int

    @Query("SELECT * FROM vault_record")
    fun records(): List<SealedRecord>

    @Query("SELECT COUNT(*) FROM vault_record")
    fun size(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(value: SealedRecord)

    @Query("DELETE FROM vault_record WHERE id=:id AND kind=:kind")
    fun delete(id: String, kind: String)

    @Query("DELETE FROM vault_record")
    fun clear()
}

@Database(entities = [Header::class, SealedRecord::class], version = 2, exportSchema = true)
internal abstract class VaultDatabase : RoomDatabase() {
    abstract fun vault(): VaultDao

    companion object {
        val upgrade1 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS vault_record_kind ON vault_record(kind)")
            }
        }
        fun open(context: Context, name: String = "authvault.db") = Room.databaseBuilder(context.applicationContext, VaultDatabase::class.java, name)
            .addMigrations(upgrade1)
            .openHelperFactory(PreserveCorruption)
            .build()
    }
}

/** Framework's default corruption handler deletes the damaged database. Preserve it for recovery. */
private object PreserveCorruption : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val original = configuration.callback
        val handler = object : SupportSQLiteOpenHelper.Callback(original.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = original.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = original.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = original.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = original.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SupportSQLiteDatabase) = original.onOpen(db)
            override fun onCorruption(db: SupportSQLiteDatabase): Unit = throw VaultException(VaultError.CORRUPT)
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
            .name(configuration.name).callback(handler).noBackupDirectory(configuration.useNoBackupDirectory)
            .allowDataLossOnRecovery(false).build()
        return FrameworkSQLiteOpenHelperFactory().create(config)
    }
}
