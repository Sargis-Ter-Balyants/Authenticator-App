package com.example.authvault.vault

import androidx.fragment.app.FragmentActivity
import com.example.authvault.otp.Account
import com.example.authvault.otp.Folder
import com.example.authvault.otp.VaultSnapshot
import kotlinx.coroutines.flow.StateFlow

enum class VaultError {
    LOCKED,
    DEVICE_LOCK_REQUIRED,
    AUTH_CANCELED,
    AUTH_UNAVAILABLE,
    AUTH_LOCKOUT,
    KEY_INVALIDATED,
    CORRUPT,
    DUPLICATE,
    COUNTER_OVERFLOW,
    CONFLICT,
    INVALID_INPUT,
    STORAGE
}

class VaultException(val reason: VaultError) : Exception(reason.name)
class FreshAuth internal constructor()

interface VaultRepository {
    val state: StateFlow<VaultSnapshot?>
    suspend fun authenticate(activity: FragmentActivity)
    suspend fun freshAuth(activity: FragmentActivity): FreshAuth
    suspend fun recover(activity: FragmentActivity, snapshot: VaultSnapshot)
    fun lock()
    suspend fun save(account: Account)
    suspend fun delete(ids: Set<String>)
    suspend fun advance(id: String)
    suspend fun saveFolder(folder: Folder)
    suspend fun deleteFolder(id: String)
    suspend fun move(ids: Set<String>, folderId: String?)
    suspend fun reorder(ids: List<String>)
    suspend fun importSnapshot(snapshot: VaultSnapshot, replace: Boolean = false, authorization: FreshAuth? = null): Int
    suspend fun export(authorization: FreshAuth): VaultSnapshot
}
