package com.example.authvault

import android.app.KeyguardManager
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.authvault.commerce.*
import com.example.authvault.otp.*
import com.example.authvault.transfer.TransferScreen

@Composable fun VaultApp(activity: MainActivity, model: VaultModel, covered: Boolean) {
    val options by model.options.collectAsStateWithLifecycle()
    val commerce by model.commerce.state.collectAsStateWithLifecycle()
    val premium = commerce.entitlement == Entitlement.PREMIUM
    LaunchedEffect(commerce.entitlement) {
        if (commerce.entitlement == Entitlement.FREE && model.nightLauncherEnabled()) model.launcher(false)
    }
    // Observe lock transitions even while stopped so sensitive composition state is disposed.
    val session by model.vault.state.collectAsState()
    VaultTheme(options, premium) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                val state = options
                val snapshot = session
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    Box(Modifier.widthIn(max = 840.dp).fillMaxSize().then(if (covered) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)) {
                        if (state == null) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center))
                        } else if (!state.onboarded) {
                            Intro { model.settings.flag("onboarded", true) }
                        } else if (snapshot == null) {
                            Locked(activity, model)
                        } else {
                            Routes(activity, model, snapshot, state, premium)
                        }
                    }
                }
                if (covered) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }
        }
    }
}

@Composable private fun Intro(continueSetup: suspend () -> Unit) {
    val action = rememberAction()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Spacer(Modifier.height(24.dp))
        Mark(84)
        Text(tr(R.string.app_name), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(tr(R.string.intro), style = MaterialTheme.typography.titleMedium)
        Section(R.string.backup_first)
        Text(tr(R.string.backup_intro))
        Action(R.string.get_started, { action { continueSetup() } })
    }
}

@Composable private fun Locked(activity: MainActivity, model: VaultModel) {
    var recovery by remember { mutableStateOf(false) }
    val action = rememberAction()
    val selection by activity.picker.selection.destination.collectAsState(initial = null)
    LaunchedEffect(selection) { if (selection == "recovery") recovery = true }
    if (recovery) {
        BackHandler { recovery = false }
        TransferScreen("recovery", activity, model.vault, activity.picker, null, { recovery = false }, { recovery = false }, { recovery = false })
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(32.dp))
            Mark(80)
            Text(tr(R.string.your_vault), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(tr(R.string.unlock_hint))
            Action(R.string.unlock, { action { model.vault.authenticate(activity) } })
            if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                Text(tr(R.string.lock_required))
                OutlinedButton({ activity.startActivity(Intent(AndroidSettings.ACTION_SECURITY_SETTINGS)) }) { Text(tr(R.string.security_settings)) }
            }
            TextButton({ recovery = true }) { Text(tr(R.string.recover)) }
        }
    }
}

@Composable private fun Routes(activity: MainActivity, model: VaultModel, snapshot: VaultSnapshot, options: Options, premium: Boolean) {
    val nav = rememberNavController()
    // NavHost retains destination content. Read current session data inside its destinations.
    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentOptions by rememberUpdatedState(options)
    val currentPremium by rememberUpdatedState(premium)
    // Only a UUID lives in this in-memory selection. No account object or secret is a navigation argument.
    var selected by remember { mutableStateOf<String?>(null) }
    val go: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }
    val home: () -> Unit = { nav.popBackStack("accounts", false) }
    val pendingRoute by activity.picker.selection.destination.collectAsState(initial = null)
    LaunchedEffect(pendingRoute) {
        pendingRoute?.takeIf { it != "recovery" && nav.currentDestination?.route != it }?.let(go)
    }
    NavHost(nav, "accounts") {
        composable("accounts") {
            Accounts(activity, model, currentSnapshot, currentOptions, currentPremium, go, {
                selected = it.id
                go("edit")
            }, {
                selected = it.id
                go("export")
            })
        }
        composable("add") {
            Page(R.string.add_account, back) {
                Entry(R.string.scan_qr, R.string.scan_hint) { go("scanner") }
                Entry(R.string.image_qr, R.string.image_hint) { go("image") }
                Entry(R.string.manual_entry, R.string.manual_hint) {
                    selected = null
                    go("edit")
                }
                Entry(R.string.migration, R.string.migration_hint) { go("migration") }
            }
        }
        composable("edit") { Editor(activity, model, currentSnapshot, currentSnapshot.accounts.find { it.id == selected }, home) }
        composable("settings") { SettingsScreen(activity, model, currentOptions, currentPremium, go, back) }
        composable("folders") { Folders(model, currentSnapshot, back) }
        composable("help") { Help(activity, back) }
        composable("about") {
            Page(R.string.about, back) {
                Text(tr(R.string.app_name) + " " + BuildConfig.VERSION_NAME)
                Section(R.string.licenses)
                val notices = remember { activity.assets.open("notices.txt").bufferedReader().use { it.readText() } }
                Text(notices)
            }
        }
        composable("premium") { PremiumScreen(model.commerce, activity, back) }
        listOf("backup", "migration", "scanner", "image", "export").forEach { route ->
            composable(route) {
                TransferScreen(route, activity, model.vault, activity.picker, selected, back, {
                    selected = null
                    go("edit")
                }, home)
            }
        }
    }
}
