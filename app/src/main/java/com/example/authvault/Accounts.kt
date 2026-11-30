package com.example.authvault

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.authvault.otp.*
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun Accounts(
    activity: MainActivity,
    model: VaultModel,
    snapshot: VaultSnapshot,
    options: Options,
    premium: Boolean,
    navigate: (String) -> Unit,
    edit: (Account) -> Unit,
    export: (Account) -> Unit
) {
    AccountList(
        snapshot, options, premium, model.clock, navigate, edit, export, activity::copyCode, model.vault::lock,
        { model.settings.choice("sort", it) }, { model.vault.delete(it) }, { ids, folder -> model.vault.move(ids, folder) },
        { model.vault.reorder(it) }, { model.vault.save(it) }, { model.vault.advance(it) }
    )
}

@Composable
fun AccountList(
    snapshot: VaultSnapshot,
    options: Options,
    premium: Boolean,
    clock: java.time.Clock,
    navigate: (String) -> Unit,
    edit: (Account) -> Unit,
    export: (Account) -> Unit,
    copy: (String) -> Unit,
    lock: () -> Unit,
    sort: suspend (String) -> Unit,
    delete: suspend (Set<String>) -> Unit,
    move: suspend (Set<String>, String?) -> Unit,
    reorderAccounts: suspend (List<String>) -> Unit,
    save: suspend (Account) -> Unit,
    advance: suspend (String) -> Unit
) {
    var filter by remember { mutableStateOf(AccountFilter()) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf(false) }
    val action = rememberAction()
    val all = remember(snapshot) { AccountFilter().apply(snapshot, "manual") }
    val shown = remember(snapshot, filter, options.sort) { filter.apply(snapshot, options.sort) }
    val owner = LocalLifecycleOwner.current
    val ticks = produceState(clock.instant().epochSecond, clock, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val ms = clock.millis()
                value = ms / 1000
                delay(1000 - Math.floorMod(ms, 1000L))
            }
        }
    }
    if (deleting) {
        Confirm(R.string.delete_accounts, R.string.delete_warning, {
            deleting = false
            action {
                delete(selected)
                selected = emptySet()
            }
        }, { deleting = false })
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(if (options.compact) 6.dp else 12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr(R.string.app_name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(tr(R.string.accounts), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    }
                    TextButton({ navigate("settings") }) { Text(tr(R.string.settings)) }
                    TextButton({ lock() }) { Text(tr(R.string.lock)) }
                }
            }
            item {
                OutlinedTextField(
                    filter.query,
                    { filter = filter.copy(query = it) },
                    Modifier.fillMaxWidth(),
                    label = { Text(tr(R.string.search)) },
                    singleLine = true
                )
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(filter.favorite, { filter = filter.copy(favorite = !filter.favorite) }, { Text(tr(R.string.favorites)) })
                    Choice(
                        tr(R.string.folder),
                        filter.folder,
                        listOf(null to tr(R.string.all)) + snapshot.folders.map { it.id to it.name }
                    ) { filter = filter.copy(folder = it) }
                    Choice(tr(R.string.type), filter.type, listOf(null to tr(R.string.all)) + OtpType.entries.map { it to it.name }) {
                        filter =
                            filter.copy(type = it)
                    }
                    Choice(
                        tr(R.string.sort),
                        options.sort,
                        listOf(
                            "manual" to tr(R.string.manual),
                            "name" to tr(R.string.alphabetical),
                            "newest" to tr(R.string.newest)
                        )
                    ) { action { sort(it) } }
                }
            }
            if (selected.isNotEmpty()) {
                item {
                    Column {
                        Text(stringResourceCount(selected.size))
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton({ selected = shown.mapTo(mutableSetOf()) { it.id } }) { Text(tr(R.string.select_all)) }
                            Choice(
                                tr(R.string.move),
                                "",
                                listOf("" to tr(R.string.choose), "-" to tr(R.string.no_folder)) + snapshot.folders.map { it.id to it.name }
                            ) {
                                if (it.isNotBlank()) {
                                    action {
                                        move(selected, it.takeUnless { id -> id == "-" })
                                        selected = emptySet()
                                    }
                                }
                            }
                            TextButton({ deleting = true }) { Text(tr(R.string.delete)) }
                            TextButton({ selected = emptySet() }) { Text(tr(R.string.cancel)) }
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Mark()
                        Text(tr(if (snapshot.accounts.isEmpty()) R.string.empty else R.string.no_match), style = MaterialTheme.typography.titleLarge)
                        Text(tr(if (snapshot.accounts.isEmpty()) R.string.empty_hint else R.string.filter_hint))
                    }
                }
            }
            items(shown, key = { it.id }) { account ->
                var menu by remember { mutableStateOf(false) }
                var height by remember { mutableIntStateOf(1) }
                val reorder = options.sort == "manual" && filter == AccountFilter() && selected.isEmpty()
                val drag = if (!reorder) {
                    Modifier
                } else {
                    Modifier.pointerInput(account.id, all) {
                        var delta = 0f
                        detectDragGesturesAfterLongPress(onDragStart = { delta = 0f }, onDragEnd = {
                            val ids = all.map { it.id }.toMutableList()
                            val start = ids.indexOf(account.id)
                            val end = (start + (delta / height.coerceAtLeast(1)).roundToInt()).coerceIn(ids.indices)
                            if (start >= 0 && start != end) {
                                ids.add(end, ids.removeAt(start))
                                action { reorderAccounts(ids) }
                            }
                        }) { change, distance ->
                            change.consume()
                            delta += distance.y
                        }
                    }
                }
                val cardColor = if (account.id in
                    selected
                ) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else if (premium &&
                    options.card == "ink"
                ) {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                } else {
                    MaterialTheme.colorScheme.surface
                }
                Surface(
                    Modifier.fillMaxWidth().onSizeChanged { height = it.height }.then(drag),
                    shape = RoundedCornerShape(
                        if (premium &&
                            options.card == "square"
                        ) {
                            6.dp
                        } else {
                            20.dp
                        }
                    ),
                    color = cardColor,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(Modifier.padding(if (options.compact) 10.dp else 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val custom = account.color.takeIf { it.matches(Regex("#[a-fA-F0-9]{6}")) }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color =
                                custom?.let { Color(android.graphics.Color.parseColor(it)) } ?: MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    account.icon.ifBlank { account.issuer.ifBlank { account.label }.take(1).uppercase() }.take(2),
                                    Modifier.padding(9.dp),
                                    color = if (custom ==
                                        null
                                    ) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else if (android.graphics.Color.luminance(android.graphics.Color.parseColor(custom)) >
                                        0.18
                                    ) {
                                        Color.Black
                                    } else {
                                        Color.White
                                    }
                                )
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(account.issuer.ifBlank { account.label }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (account.issuer.isNotBlank()) Text(account.label, style = MaterialTheme.typography.bodySmall)
                            }
                            if (selected.isNotEmpty()) Checkbox(account.id in selected, { selected = if (it) selected + account.id else selected - account.id })
                            Box {
                                TextButton({ menu = true }) { Text(tr(R.string.more)) }
                                DropdownMenu(menu, { menu = false }) {
                                    fun close(f: () -> Unit) {
                                        menu = false
                                        f()
                                    }
                                    DropdownMenuItem({ Text(tr(R.string.edit)) }, { close { edit(account) } })
                                    DropdownMenuItem({
                                        Text(tr(if (account.favorite) R.string.unfavorite else R.string.favorite))
                                    }, { close { action { save(account.copy(favorite = !account.favorite)) } } })
                                    DropdownMenuItem({ Text(tr(R.string.select)) }, { close { selected = selected + account.id } })
                                    DropdownMenuItem({ Text(tr(R.string.export_qr)) }, { close { export(account) } })
                                    DropdownMenuItem({ Text(tr(R.string.delete)) }, {
                                        close {
                                            selected = setOf(account.id)
                                            deleting = true
                                        }
                                    })
                                }
                            }
                        }
                        CodeRow(account, ticks, options.masked, {
                            action {
                                val value = withContext(Dispatchers.Default) { Otp.code(account, clock.instant().epochSecond) }
                                copy(value)
                            }
                        }, { action { advance(account.id) } })
                    }
                }
            }
        }
        ExtendedFloatingActionButton(onClick = {
            navigate("add")
        }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Text(tr(R.string.add_account)) }
    }
}

@Composable private fun stringResourceCount(count: Int) = androidx.compose.ui.res.stringResource(R.string.selected_count, count)

@Composable private fun CodeRow(account: Account, ticks: State<Long>, masked: Boolean, copy: () -> Unit, advance: () -> Unit) {
    var reveal by remember(account.id, masked) { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val now = ticks.value
    val moving = if (account.type == OtpType.TOTP) now / account.period else account.counter
    val placeholder = "•".repeat(account.digits)
    val code = key(account, moving, masked, reveal) {
        if (masked && !reveal || now < 0) {
            placeholder
        } else {
            produceState(placeholder) {
                value = withContext(Dispatchers.Default) { Otp.code(account, now) }
            }.value
        }
    }
    if (confirming) {
        Confirm(R.string.next_code, R.string.counter_hint, {
            confirming = false
            advance()
        }, { confirming = false })
    }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                code.chunked(account.digits / 2).joinToString(" "),
                Modifier.weight(1f),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.headlineMedium
            )
            if (masked) TextButton({ reveal = !reveal }) { Text(tr(if (reveal) R.string.hide else R.string.show)) }
            TextButton(copy) { Text(tr(R.string.copy)) }
        }
        if (account.type == OtpType.TOTP) {
            val remaining = account.period - now % account.period
            LinearProgressIndicator(progress = { remaining.toFloat() / account.period }, modifier = Modifier.fillMaxWidth())
            Text(androidx.compose.ui.res.stringResource(R.string.expires, remaining), style = MaterialTheme.typography.labelSmall)
        } else {
            TextButton({ confirming = true }) { Text(tr(R.string.advance)) }
        }
    }
}
