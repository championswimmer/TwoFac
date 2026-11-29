package tech.arnav.twofac.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import tech.arnav.twofac.settings.DesktopSettingsManager
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.settings_tray_macos
import twofac.composeapp.generated.resources.settings_tray_windows
import twofac.composeapp.generated.resources.settings_tray_linux
import twofac.composeapp.generated.resources.settings_quit_app

@Composable
actual fun PlatformSettingsContent(onQuit: (() -> Unit)?) {
    val settingsManager = koinInject<DesktopSettingsManager>()
    // Don't read the store with runBlocking here: composition runs on the UI thread, and the
    // store's coroutines need that same thread, which deadlocks and freezes the Settings screen.
    val isTrayIconEnabled by settingsManager.isTrayIconEnabledFlow.collectAsState(initial = false)
    val coroutineScope = rememberCoroutineScope()

    val osName = System.getProperty("os.name").lowercase()
    val trayLabel = when {
        osName.contains("mac") -> stringResource(Res.string.settings_tray_macos)
        osName.contains("win") -> stringResource(Res.string.settings_tray_windows)
        else -> stringResource(Res.string.settings_tray_linux)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = trayLabel,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = isTrayIconEnabled,
                    onCheckedChange = { checked ->
                        coroutineScope.launch {
                            settingsManager.setTrayIconEnabled(checked)
                        }
                    }
                )
            }
            
            OutlinedButton(
                onClick = { onQuit?.invoke() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(Res.string.settings_quit_app))
            }
        }
    }
}
