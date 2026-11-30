package com.example.authvault.transfer

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class InputKind { IMAGE, BACKUP, AEGIS, TWOFAS, CREATE_BACKUP }

internal class FileChoice(val route: String, val kind: InputKind, val uri: Uri)

/** Only picker intent and a temporary document reference survive a vault lock or rotation. */
class DocumentSelection : ViewModel() {
    private var requested: Pair<String, InputKind>? = null
    private val mutable = MutableStateFlow<FileChoice?>(null)
    internal val selected = mutable.asStateFlow()
    val destination = selected.map { it?.route }.distinctUntilChanged()

    internal fun request(route: String, kind: InputKind) {
        requested = route to kind
        mutable.value = null
    }

    internal fun receive(uri: Uri?) {
        val request = requested
        requested = null
        mutable.value = if (request != null && uri?.scheme == "content") FileChoice(request.first, request.second, uri) else null
    }

    internal fun take(route: String): FileChoice? {
        val value = mutable.value ?: return null
        return if (value.route == route && mutable.compareAndSet(value, null)) value else null
    }
}

class TransferPicker(activity: FragmentActivity, val selection: DocumentSelection) {
    private val open = activity.activityResultRegistry.register(
        "authvault.open.document",
        activity,
        ActivityResultContracts.OpenDocument(),
        selection::receive
    )
    private val create = activity.activityResultRegistry.register(
        "authvault.create.backup",
        activity,
        ActivityResultContracts.CreateDocument("application/octet-stream"),
        selection::receive
    )

    internal fun choose(route: String, kind: InputKind) {
        selection.request(route, kind)
        if (kind == InputKind.CREATE_BACKUP) {
            create.launch("AuthVault.avbk")
        } else {
            open.launch(if (kind == InputKind.IMAGE) arrayOf("image/*") else arrayOf("*/*"))
        }
    }
}
