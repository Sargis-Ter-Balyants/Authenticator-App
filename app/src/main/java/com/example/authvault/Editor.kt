package com.example.authvault

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.example.authvault.otp.*

@Composable fun Editor(model: VaultModel, snapshot: VaultSnapshot, existing: Account?, back: () -> Unit) {
    val activity = androidx.compose.ui.platform.LocalContext.current as MainActivity
    var label by remember { mutableStateOf(existing?.label.orEmpty()) }
    var issuer by remember { mutableStateOf(existing?.issuer.orEmpty()) }
    var secret by remember { mutableStateOf("") }
    var masked by remember { mutableStateOf(true) }
    var type by remember { mutableStateOf(existing?.type ?: OtpType.TOTP) }
    var algorithm by remember { mutableStateOf(existing?.algorithm ?: Algorithm.SHA1) }
    var digits by remember { mutableIntStateOf(existing?.digits ?: 6) }
    var period by remember { mutableStateOf((existing?.period ?: 30).toString()) }
    var counter by remember { mutableStateOf((existing?.counter ?: 0).toString()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var folder by remember { mutableStateOf(existing?.folderId) }
    var icon by remember { mutableStateOf(existing?.icon.orEmpty()) }
    var color by remember { mutableStateOf(existing?.color.orEmpty()) }
    val action = rememberAction()
    Page(if (existing == null) R.string.manual_entry else R.string.edit_account, back) {
        Field(tr(R.string.issuer), issuer, { issuer = it }, 512)
        Field(tr(R.string.label), label, { label = it }, 512)
        if (existing == null) {
            OutlinedTextField(
                secret,
                { if (it.length <= 4096) secret = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(tr(R.string.secret)) },
                visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    autoCorrectEnabled = false
                )
            )
            TextButton({ masked = !masked }) { Text(tr(if (masked) R.string.show else R.string.hide)) }
        }
        if (existing != null) {
            if (secret.isNotEmpty()) {
                OutlinedTextField(secret, {}, Modifier.fillMaxWidth(), readOnly = true, label = { Text(tr(R.string.secret)) })
                TextButton({ secret = "" }) { Text(tr(R.string.hide)) }
            } else {
                TextButton({
                    action {
                        val grant = model.vault.freshAuth(activity)
                        secret = model.vault.export(grant).accounts.single { it.id == existing.id }.secret
                    }
                }) { Text(tr(R.string.reveal_key)) }
            }
            Text(tr(R.string.type) + " · " + type.name)
        } else {
            Choice(tr(R.string.type), type, OtpType.entries.map { it to it.name }) { type = it }
        }
        Choice(tr(R.string.algorithm), algorithm, Algorithm.entries.map { it to it.name }) { algorithm = it }
        Choice(tr(R.string.digits), digits, listOf(6 to "6", 8 to "8")) { digits = it }
        if (type == OtpType.TOTP) {
            Field(tr(R.string.period), period, { period = it }, 10)
        } else if (existing == null) {
            Field(tr(R.string.counter), counter, { counter = it }, 19)
        }
        Choice(tr(R.string.folder), folder, listOf(null to tr(R.string.no_folder)) + snapshot.folders.map { it.id to it.name }) { folder = it }
        Field(tr(R.string.icon), icon, { icon = it }, 4)
        Field(tr(R.string.color), color, { color = it }, 7)
        Field(tr(R.string.notes), notes, { notes = it }, 4096, false)
        Action(R.string.save, {
            action {
                require(color.isBlank() || color.matches(Regex("#[0-9a-fA-F]{6}")))
                val account = existing ?: Account(
                    label.trim(),
                    secret.trim(),
                    issuer.trim(),
                    type,
                    algorithm,
                    digits,
                    if (type == OtpType.TOTP) period.toInt() else 30,
                    if (type == OtpType.HOTP) counter.toLong() else 0
                )
                model.vault.save(
                    account.copy(
                        label = label.trim(), issuer = issuer.trim(), algorithm = algorithm, digits = digits,
                        period = if (type == OtpType.TOTP) period.toInt() else account.period, notes = notes, folderId = folder, icon = icon, color = color
                    )
                )
                back()
            }
        }, label.isNotBlank() && (existing != null || secret.isNotBlank()))
    }
}

@Composable fun Field(label: String, value: String, change: (String) -> Unit, limit: Int, single: Boolean = true) {
    OutlinedTextField(value, { if (it.length <= limit) change(it) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = single)
}

@Composable fun Folders(model: VaultModel, snapshot: VaultSnapshot, back: () -> Unit) {
    var editing by remember { mutableStateOf<Folder?>(null) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Folder?>(null) }
    val action = rememberAction()
    deleting?.let { folder ->
        Confirm(R.string.delete_folder, R.string.folder_warning, {
            deleting = null
            action { model.vault.deleteFolder(folder.id) }
        }, { deleting = null })
    }
    Page(R.string.folders, back) {
        Field(tr(R.string.folder_name), name, { name = it }, 128)
        Action(if (editing == null) R.string.create_folder else R.string.rename_folder, {
            action {
                model.vault.saveFolder(editing?.copy(name = name.trim()) ?: Folder(name.trim()))
                editing = null
                name = ""
            }
        }, name.isNotBlank())
        if (editing != null) {
            TextButton({
                editing = null
                name = ""
            }) { Text(tr(R.string.cancel)) }
        }
        snapshot.folders.sortedBy { it.name.lowercase() }.forEach {
            ListItem(headlineContent = { Text(it.name) }, trailingContent = {
                Row {
                    TextButton({
                        editing = it
                        name = it.name
                    }) { Text(tr(R.string.edit)) }
                    TextButton({ deleting = it }) { Text(tr(R.string.delete)) }
                }
            })
        }
    }
}
