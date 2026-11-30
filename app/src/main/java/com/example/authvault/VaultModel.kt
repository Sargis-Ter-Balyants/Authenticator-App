package com.example.authvault

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.authvault.commerce.createCommerceController
import com.example.authvault.otp.*
import com.example.authvault.vault.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@HiltViewModel
class VaultModel @Inject constructor(val vault: DeviceVault, val settings: Settings, val clock: Clock, private val application: Application) : ViewModel() {
    val options = settings.options.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val commerce = createCommerceController(application)
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable { vault.lock() }
    private var deadline: Long? = null

    fun foreground() {
        handler.removeCallbacks(expire)
        if (deadline?.let { SystemClock.elapsedRealtime() >= it } == true) vault.lock()
        deadline = null
    }
    fun background() {
        handler.removeCallbacks(expire)
        if (vault.state.value == null) return
        val delay = (options.value?.timeout ?: 0) * 1_000L
        deadline = SystemClock.elapsedRealtime() + delay
        if (delay == 0L) vault.lock() else handler.postDelayed(expire, delay)
    }
    fun nightLauncherEnabled() = application.packageManager.getComponentEnabledSetting(
        ComponentName(application.packageName, "com.example.authvault.NightLauncher")
    ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun launcher(night: Boolean) {
        val pm = application.packageManager
        val ids = listOf("VaultLauncher", "NightLauncher").map {
            ComponentName(application.packageName, "com.example.authvault.$it")
        }
        pm.setComponentEnabledSetting(ids[if (night) 1 else 0], PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(ids[if (night) 0 else 1], PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }
    override fun onCleared() {
        handler.removeCallbacks(expire)
        vault.lock()
        commerce.close()
    }
}
data class AccountFilter(val query: String = "", val folder: String? = null, val favorite: Boolean = false, val type: OtpType? = null) {
    override fun toString() = "AccountFilter(redacted)"
    fun apply(snapshot: VaultSnapshot, sort: String): List<Account> {
        val comparator = when (sort) {
            "name" -> compareBy<Account, String>(String.CASE_INSENSITIVE_ORDER) { it.issuer.ifBlank { it.label } }.thenBy { it.label }
            "newest" -> compareByDescending { it.createdAt }
            else -> compareBy { it.sortOrder }
        }
        return snapshot.accounts.filter {
            (folder == null || folder == it.folderId) && (!favorite || it.favorite) && (type == null || it.type == type) &&
                (it.issuer.contains(query, true) || it.label.contains(query, true))
        }.sortedWith(comparator.thenBy { it.id })
    }
}
