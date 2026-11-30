package com.example.authvault

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.authvault.vault.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable fun tr(@StringRes id: Int) = stringResource(id)

@Composable fun VaultTheme(options: Options?, premium: Boolean, content: @Composable () -> Unit) {
    val mode = options?.theme.takeUnless { it == "amoled" && !premium }
    val dark = when (mode) {
        "dark", "amoled" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val accent = if (premium) options?.accent?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }?.let { Color(android.graphics.Color.parseColor(it)) } else null
    val scheme = when {
        mode == "dynamic" && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = Color(0xFF8CF4D7),
            background = if (mode ==
                "amoled"
            ) {
                Color.Black
            } else {
                Color(0xFF101A29)
            },
            surface = Color(0xFF152338),
            surfaceContainer = Color(0xFF1B2D42)
        )
        else -> lightColorScheme(primary = Color(0xFF006B5C), background = Color(0xFFF5F8FA), surface = Color.White, surfaceContainer = Color(0xFFE9F1F2))
    }
    MaterialTheme(
        colorScheme = if (accent == null) {
            scheme
        } else {
            scheme.copy(
                primary = accent,
                onPrimary = if (android.graphics.Color.luminance(android.graphics.Color.parseColor(options!!.accent)) >
                    0.18
                ) {
                    Color.Black
                } else {
                    Color.White
                }
            )
        },
        content = content
    )
}

@Composable fun Mark(size: Int = 70) {
    Surface(shape = RoundedCornerShape((size / 4).dp), color = Color(0xFF12283D)) {
        Image(painterResource(R.drawable.vault_mark), null, Modifier.size(size.dp))
    }
}

@Composable fun Page(@StringRes title: Int, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TextButton(onClick = back) { Text(tr(R.string.back)) }
        Text(tr(title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        content()
        Spacer(Modifier.height(20.dp))
    }
}

@Composable fun Action(@StringRes label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(14.dp)) { Text(tr(label)) }
}

@Composable fun Entry(@StringRes title: Int, @StringRes description: Int, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr(title), style = MaterialTheme.typography.titleMedium)
            Text(tr(description), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable fun Confirm(@StringRes title: Int, @StringRes body: Int, confirm: () -> Unit, dismiss: () -> Unit) {
    AlertDialog(
        dismiss,
        title = { Text(tr(title)) },
        text = { Text(tr(body)) },
        confirmButton = { TextButton(confirm) { Text(tr(R.string.confirm)) } },
        dismissButton = { TextButton(dismiss) { Text(tr(R.string.cancel)) } }
    )
}

@Composable fun <T> Choice(label: String, value: T, choices: List<Pair<T, String>>, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text(label + " · " + choices.firstOrNull { it.first == value }?.second.orEmpty()) }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (id, text) ->
                DropdownMenuItem({ Text(text) }, {
                    open = false
                    select(id)
                })
            }
        }
    }
}

@Composable fun rememberAction(): ((suspend () -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    if (message != 0) AlertDialog({ message = 0 }, text = { Text(tr(message)) }, confirmButton = { TextButton({ message = 0 }) { Text(tr(R.string.ok)) } })
    return { work ->
        if (!busy) {
            busy = true
            scope.launch(Dispatchers.Main.immediate) {
                try {
                    work()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: VaultException) {
                    message = when (e.reason) {
                        VaultError.DEVICE_LOCK_REQUIRED -> R.string.lock_required
                        VaultError.AUTH_CANCELED -> R.string.auth_cancelled
                        VaultError.AUTH_LOCKOUT -> R.string.auth_lockout
                        VaultError.KEY_INVALIDATED, VaultError.CORRUPT -> R.string.unreadable
                        VaultError.DUPLICATE -> R.string.duplicate
                        VaultError.COUNTER_OVERFLOW -> R.string.overflow
                        VaultError.LOCKED -> R.string.session_ended
                        VaultError.AUTH_UNAVAILABLE -> R.string.unavailable
                        else -> R.string.operation_failed
                    }
                } catch (_: Exception) {
                    message = R.string.invalid
                } finally {
                    busy = false
                }
            }
        }
    }
}
