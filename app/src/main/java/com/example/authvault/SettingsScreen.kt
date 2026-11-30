package com.example.authvault

import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.authvault.commerce.SettingsAdvertising

@Composable fun SettingsScreen(activity: MainActivity, model: VaultModel, options: Options, premium: Boolean, nav: (String) -> Unit, back: () -> Unit) {
    val action = rememberAction()
    var accent by remember(options.accent) { mutableStateOf(options.accent) }
    Page(R.string.settings, back) {
        Section(R.string.security)
        Choice(
            tr(R.string.timeout),
            options.timeout,
            listOf(
                0 to tr(R.string.immediately),
                15 to tr(R.string.sec15),
                30 to tr(R.string.sec30),
                60 to tr(R.string.min1),
                300 to tr(R.string.min5)
            )
        ) {
            action { model.settings.timeout(it) }
        }
        Toggle(tr(R.string.mask_codes), options.masked) { action { model.settings.flag("masked", it) } }
        ReminderSetting()
        Section(R.string.appearance)
        Choice(
            tr(R.string.theme),
            options.theme,
            listOf("system" to tr(R.string.system), "light" to tr(R.string.light), "dark" to tr(R.string.dark)) +
                (if (Build.VERSION.SDK_INT >= 31) listOf("dynamic" to tr(R.string.dynamic)) else emptyList()) +
                (if (premium) listOf("amoled" to tr(R.string.amoled)) else emptyList())
        ) { action { model.settings.choice("theme", it) } }
        Toggle(tr(R.string.compact), options.compact) { action { model.settings.flag("compact", it) } }
        if (premium) {
            Field(tr(R.string.accent), accent, { accent = it }, 7)
            TextButton({
                action {
                    require(accent.isEmpty() || accent.matches(Regex("#[0-9a-fA-F]{6}")))
                    model.settings.choice("accent", accent)
                }
            }) { Text(tr(R.string.save)) }
            Choice(tr(R.string.cards), options.card, listOf("tonal" to tr(R.string.rounded), "square" to tr(R.string.square), "ink" to tr(R.string.ink))) {
                action { model.settings.choice("card", it) }
            }
            Choice(tr(R.string.launcher), optionsLauncher(activity), listOf(false to tr(R.string.classic), true to tr(R.string.night))) { model.launcher(it) }
        }
        Entry(R.string.folders, R.string.folders_help) { nav("folders") }
        Entry(R.string.backup, R.string.backup_hint) { nav("backup") }
        Entry(R.string.migration, R.string.migration_hint) { nav("migration") }
        Entry(R.string.premium, R.string.premium_hint) { nav("premium") }
        Entry(R.string.help, R.string.help_hint) { nav("help") }
        Entry(R.string.about, R.string.about_hint) { nav("about") }
        SettingsAdvertising(model.commerce, activity)
    }
}
private fun optionsLauncher(activity: MainActivity) =
    activity.packageManager.getComponentEnabledSetting(android.content.ComponentName(activity.packageName, "com.example.authvault.NightLauncher")) ==
        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED

@Composable private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change)
    }
}

@Composable fun Section(title: Int) {
    Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable fun Help(activity: MainActivity, back: () -> Unit) {
    Page(R.string.help, back) {
        Section(R.string.setup_help)
        Text(tr(R.string.setup_body))
        Section(R.string.incorrect)
        Text(tr(R.string.time_help))
        TextButton({ activity.startActivity(Intent(AndroidSettings.ACTION_DATE_SETTINGS)) }) { Text(tr(R.string.date_settings)) }
        Section(R.string.migration)
        Text(tr(R.string.migrate_body))
        Section(R.string.lost)
        Text(tr(R.string.lost_body))
        Section(R.string.premium)
        Text(tr(R.string.restore_help))
    }
}
