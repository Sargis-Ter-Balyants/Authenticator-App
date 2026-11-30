package com.example.authvault.transfer

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.authvault.otp.Account
import com.example.authvault.otp.OtpAuth
import com.example.authvault.otp.OtpType
import com.example.authvault.otp.VaultSnapshot
import com.example.authvault.vault.VaultRepository
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TransferScreen(
    route: String,
    activity: FragmentActivity,
    vault: VaultRepository,
    picker: TransferPicker,
    accountId: String?,
    onBack: () -> Unit,
    onManual: () -> Unit,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val resolver = activity.contentResolver
    val state by vault.state.collectAsState()
    val batch = remember { BatchSession() }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var batchHint by remember { mutableStateOf("") }
    var status by remember { mutableIntStateOf(0) }
    var summary by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(route) }
    var source by remember { mutableStateOf(InputKind.IMAGE) }
    var backupUri by remember { mutableStateOf<Uri?>(null) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    val prefs = remember { activity.getSharedPreferences("backup_status", 0) }
    var lastBackup by remember { mutableLongStateOf(prefs.getLong("last_backup", 0L)) }
    val recovery = route == "recovery"
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, recovery) {
        val observer = LifecycleEventObserver { _, event ->
            if (recovery && event == Lifecycle.Event.ON_STOP) {
                preview = null
                password = ""
                confirm = ""
                showPassword = false
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun work(failure: Int = R.string.invalid_input, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = 0
        scope.launch(Dispatchers.Main.immediate) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = failure
            } finally {
                busy = false
            }
        }
    }
    suspend fun scan(raw: String) {
        if (raw.startsWith("otpauth-migration:", true)) {
            val part = withContext(Dispatchers.Default) { parseGoogle(raw) }
            preview = batch.add(part)
            batchHint = activity.getString(R.string.batch_progress, batch.received, part.count)
        } else {
            require(batch.received == 0)
            preview = withContext(Dispatchers.Default) { ImportPreview(VaultSnapshot(listOf(OtpAuth.parse(raw)))) }
        }
    }
    val selectedDocument by picker.selection.selected.collectAsState()
    LaunchedEffect(selectedDocument) {
        val choice = picker.selection.take(route)
        if (choice != null) {
            val uri = choice.uri
            source = choice.kind
            if (source == InputKind.BACKUP || source == InputKind.CREATE_BACKUP) {
                backupUri = uri
                mode = if (source == InputKind.BACKUP) "read" else "write"
                password = ""
            } else {
                work {
                    val data = withContext(Dispatchers.IO) { requireNotNull(resolver.openInputStream(uri)).readBounded() }
                    try {
                        if (source == InputKind.IMAGE) {
                            scan(withContext(Dispatchers.Default) { decodeImage(data) })
                        } else {
                            try {
                                preview = withContext(Dispatchers.Default) { parseExport(if (source == InputKind.AEGIS) Source.AEGIS else Source.TWOFAS, data) }
                            } catch (_: ImportPasswordRequired) {
                                backupUri = uri
                                mode = "unlockImport"
                                password = ""
                                showPassword = false
                            }
                        }
                    } finally {
                        data.fill(0)
                    }
                }
            }
        }
    }
    fun choose(kind: InputKind) = picker.choose(route, kind)
    fun writeBackup(uri: Uri) {
        work(R.string.export_failed) {
            val grant = vault.freshAuth(activity)
            val snapshot = vault.export(grant)
            val chars = password.toCharArray()
            password = ""
            confirm = ""
            val encrypted = try {
                withContext(Dispatchers.Default) { Backup.write(snapshot, chars) }
            } finally {
                chars.fill('\u0000')
            }
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use {
                        it.write(encrypted)
                        it.flush()
                    }
                }
            } finally {
                encrypted.fill(0)
            }
            lastBackup = System.currentTimeMillis()
            prefs.edit().putLong("last_backup", lastBackup).apply()
            mode = "backup"
            status = R.string.backup_saved
        }
    }
    val currentPreview = preview
    val title = when {
        currentPreview != null -> R.string.preview_title
        recovery -> R.string.recovery_title
        mode == "scanner" -> R.string.scan_title
        mode == "image" -> R.string.image_title
        mode == "export" -> R.string.export_title
        mode == "migration" -> R.string.migration_title
        else -> R.string.backup_title
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onBack) { Text(stringResource(R.string.back)) }
        Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
        if (status != 0) Text(stringResource(status))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (summary.isNotEmpty()) {
            Text(summary)
            Button(onDone) { Text(stringResource(R.string.done)) }
            return@Column
        }
        if (currentPreview != null) {
            Preview(currentPreview, state, recovery || route == "backup", recovery, busy) { selected, replace ->
                work(R.string.import_failed) {
                    val count = if (recovery) {
                        vault.recover(activity, selected)
                        selected.accounts.size
                    } else {
                        vault.importSnapshot(selected, replace, if (replace) vault.freshAuth(activity) else null)
                    }
                    summary = activity.getString(R.string.import_summary, count, currentPreview.snapshot.accounts.size - count, currentPreview.unsupported)
                    preview = null
                }
            }
            return@Column
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (mode) {
                "backup", "recovery" -> {
                    if (lastBackup > 0 && !recovery) Text(stringResource(R.string.last_backup, DateFormat.getDateTimeInstance().format(Date(lastBackup))))
                    Text(stringResource(if (recovery) R.string.recovery_hint else R.string.backup_hint))
                    if (!recovery) {
                        Button({
                            choose(InputKind.CREATE_BACKUP)
                        }, enabled = !busy) { Text(stringResource(R.string.create_backup)) }
                    }
                    OutlinedButton({ choose(InputKind.BACKUP) }, enabled = !busy) { Text(stringResource(R.string.select_backup)) }
                }
                "write", "read", "unlockImport" -> {
                    Text(stringResource(if (mode == "write") R.string.password_guidance else R.string.restore_hint))
                    PasswordInput(password, { password = it }, showPassword, R.string.backup_password)
                    if (mode == "write") PasswordInput(confirm, { confirm = it }, showPassword, R.string.confirm_password)
                    TextButton({ showPassword = !showPassword }) { Text(stringResource(if (showPassword) R.string.hide_password else R.string.show_password)) }
                    if (mode ==
                        "write"
                    ) {
                        Button({
                            backupUri?.let(::writeBackup)
                        }, enabled = !busy && password.length >= 12 && password == confirm) { Text(stringResource(R.string.encrypt_backup)) }
                    } else {
                        Button({
                            work(R.string.decrypt_failed) {
                                val sourceUri = requireNotNull(backupUri)
                                val chars = password.toCharArray()
                                val decoded = try {
                                    withContext(Dispatchers.IO) {
                                        val data = requireNotNull(resolver.openInputStream(sourceUri)).readBounded()
                                        try {
                                            if (mode == "unlockImport") {
                                                parseExport(if (source == InputKind.AEGIS) Source.AEGIS else Source.TWOFAS, data, chars)
                                            } else {
                                                ImportPreview(Backup.read(data, chars))
                                            }
                                        } finally {
                                            data.fill(0)
                                        }
                                    }
                                } finally {
                                    chars.fill('\u0000')
                                    password = ""
                                }
                                preview = decoded
                            }
                        }, enabled = !busy && password.isNotEmpty()) { Text(stringResource(R.string.preview_backup)) }
                    }
                }
                "migration" -> {
                    Text(stringResource(R.string.plaintext_warning))
                    Button({ mode = "scanner" }, enabled = !busy) { Text(stringResource(R.string.scan_migration)) }
                    OutlinedButton({ choose(InputKind.AEGIS) }, enabled = !busy) { Text(stringResource(R.string.aegis)) }
                    OutlinedButton({ choose(InputKind.TWOFAS) }, enabled = !busy) { Text(stringResource(R.string.twofas)) }
                    OutlinedButton({ choose(InputKind.BACKUP) }, enabled = !busy) { Text(stringResource(R.string.select_backup)) }
                }
                "scanner", "image" -> {
                    if (batchHint.isNotEmpty()) Text(batchHint)
                    if (mode == "scanner") CameraScanner(activity, { raw -> work { scan(raw) } }, onManual)
                    OutlinedButton({ choose(InputKind.IMAGE) }, enabled = !busy) { Text(stringResource(R.string.choose_image)) }
                }
                "export" -> {
                    val image = qr
                    if (image == null) {
                        Text(stringResource(R.string.export_warning))
                        Button({
                            work(R.string.export_failed) {
                                val snapshot = vault.export(vault.freshAuth(activity))
                                val account = snapshot.accounts.single { it.id == accountId }
                                qr = withContext(Dispatchers.Default) { exportImage(OtpAuth.format(account)) }
                            }
                        }, enabled = !busy) { Text(stringResource(R.string.reveal_qr)) }
                    } else {
                        Image(image.asImageBitmap(), stringResource(R.string.exported_qr), Modifier.fillMaxWidth().aspectRatio(1f))
                    }
                }
            }
        }
    }
}

@Composable private fun PasswordInput(text: String, change: (String) -> Unit, show: Boolean, title: Int) {
    OutlinedTextField(
        text,
        { if (it.length <= 1024) change(it) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
            autoCorrectEnabled = false
        ),
        label = { Text(stringResource(title)) }
    )
}

private class Identity(a: Account) {
    private val value = listOf(
        a.type.name,
        a.algorithm.name,
        a.digits.toString(),
        if (a.type ==
            OtpType.TOTP
        ) {
            a.period.toString()
        } else {
            ""
        },
        a.secret.trimEnd('=').uppercase()
    )
    override fun equals(other: Any?) = other is Identity && value == other.value
    override fun hashCode() = value.hashCode()
}

@Composable private fun ColumnScope.Preview(
    input: ImportPreview,
    local: VaultSnapshot?,
    backup: Boolean,
    recovery: Boolean,
    busy: Boolean,
    apply: (VaultSnapshot, Boolean) -> Unit
) {
    var replace by remember(input) { mutableStateOf(recovery) }
    var confirmation by remember { mutableStateOf(false) }
    val duplicateIds = remember(input, local, replace) {
        val identities = HashSet<Identity>()
        val ids = HashSet<String>()
        if (!replace) {
            local?.accounts?.forEach {
                ids += it.id
                identities += Identity(it)
            }
        }
        input.snapshot.accounts.filter { !ids.add(it.id) || !identities.add(Identity(it)) }.mapTo(HashSet()) { it.id }
    }
    var selected by remember(input, duplicateIds) { mutableStateOf(input.snapshot.accounts.mapTo(HashSet()) { it.id }.minus(duplicateIds)) }
    fun commit() {
        val rows = input.snapshot.accounts.filter { it.id in selected }
        apply(VaultSnapshot(rows, input.snapshot.folders), replace)
    }
    if (confirmation) {
        AlertDialog(
            { confirmation = false },
            title = { Text(stringResource(R.string.confirm_replace)) },
            text = { Text(stringResource(R.string.replace_warning)) },
            confirmButton = {
                TextButton({
                    confirmation = false
                    commit()
                }) { Text(stringResource(R.string.replace_action)) }
            },
            dismissButton = { TextButton({ confirmation = false }) { Text(stringResource(R.string.back)) } }
        )
    }
    Text(stringResource(R.string.preview_count, input.snapshot.accounts.size, duplicateIds.size, input.unsupported))
    if (input.snapshot.accounts.any { it.type == OtpType.HOTP }) Text(stringResource(R.string.hotp_warning))
    if (backup && !recovery) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(replace, { replace = it }, enabled = !busy)
            Text(stringResource(R.string.replace_option))
        }
    }
    LazyColumn(Modifier.weight(1f)) {
        items(input.snapshot.accounts, key = { it.id }) { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    item.id in selected,
                    { checked -> selected = if (checked) selected + item.id else selected - item.id },
                    enabled =
                    !busy && item.id !in duplicateIds
                )
                Column {
                    Text(item.issuer.ifBlank { item.label }, style = MaterialTheme.typography.titleMedium)
                    if (item.issuer.isNotBlank()) Text(item.label)
                    if (item.id in duplicateIds) Text(stringResource(R.string.duplicate))
                }
            }
        }
    }
    Button(
        { if (replace) confirmation = true else commit() },
        Modifier.fillMaxWidth(),
        enabled =
        !busy && (selected.isNotEmpty() || input.snapshot.folders.isNotEmpty() || replace)
    ) {
        Text(stringResource(if (replace) R.string.replace_action else R.string.import_selected))
    }
}
