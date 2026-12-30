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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import tech.arnav.twofac.settings.DesktopSettingsManager
import tech.arnav.twofac.settings.PairedClientRecord
import tech.arnav.twofac.settings.PairedClientType
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.settings_hub_browser_description
import twofac.composeapp.generated.resources.settings_hub_browser_manifest_status
import twofac.composeapp.generated.resources.settings_hub_browser_title
import twofac.composeapp.generated.resources.settings_hub_cli_description
import twofac.composeapp.generated.resources.settings_hub_cli_status_disabled
import twofac.composeapp.generated.resources.settings_hub_cli_status_enabled
import twofac.composeapp.generated.resources.settings_hub_cli_title
import twofac.composeapp.generated.resources.settings_hub_client_last_seen
import twofac.composeapp.generated.resources.settings_hub_client_last_seen_never
import twofac.composeapp.generated.resources.settings_hub_client_paired
import twofac.composeapp.generated.resources.settings_hub_client_paired_never
import twofac.composeapp.generated.resources.settings_hub_client_type_chrome
import twofac.composeapp.generated.resources.settings_hub_client_type_cli
import twofac.composeapp.generated.resources.settings_hub_client_type_firefox
import twofac.composeapp.generated.resources.settings_hub_client_type_other
import twofac.composeapp.generated.resources.settings_hub_clients_empty
import twofac.composeapp.generated.resources.settings_hub_clients_title
import twofac.composeapp.generated.resources.settings_hub_revoke
import twofac.composeapp.generated.resources.settings_hub_revoke_content_description
import twofac.composeapp.generated.resources.settings_hub_section_title
import twofac.composeapp.generated.resources.settings_hub_status
import twofac.composeapp.generated.resources.settings_hub_tray_guidance_disabled
import twofac.composeapp.generated.resources.settings_hub_tray_guidance_enabled
import twofac.composeapp.generated.resources.settings_quit_app
import twofac.composeapp.generated.resources.settings_tray_linux
import twofac.composeapp.generated.resources.settings_tray_macos
import twofac.composeapp.generated.resources.settings_tray_windows

@Composable
actual fun PlatformSettingsContent(onQuit: (() -> Unit)?) {
    val settingsManager = koinInject<DesktopSettingsManager>()
    // Don't read the store with runBlocking here: composition runs on the UI thread, and the
    // store's coroutines need that same thread, which deadlocks and freezes the Settings screen.
    val isTrayIconEnabled by settingsManager.isTrayIconEnabledFlow.collectAsState(initial = false)
    val isCliIntegrationEnabled by settingsManager.isCliIntegrationEnabledFlow.collectAsState(initial = false)
    val isBrowserIntegrationEnabled by settingsManager.isBrowserIntegrationEnabledFlow.collectAsState(initial = false)
    val pairedClients by settingsManager.pairedClientsFlow.collectAsState(initial = emptyList())
    val coroutineScope = rememberCoroutineScope()

    val osName = System.getProperty("os.name").lowercase()
    val trayLabel = when {
        osName.contains("mac") -> stringResource(Res.string.settings_tray_macos)
        osName.contains("win") -> stringResource(Res.string.settings_tray_windows)
        else -> stringResource(Res.string.settings_tray_linux)
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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

        DesktopHubClientsCard(
            isCliIntegrationEnabled = isCliIntegrationEnabled,
            isBrowserIntegrationEnabled = isBrowserIntegrationEnabled,
            isTrayIconEnabled = isTrayIconEnabled,
            pairedClients = pairedClients,
            onCliIntegrationChanged = { enabled ->
                coroutineScope.launch {
                    settingsManager.setCliIntegrationEnabled(enabled)
                }
            },
            onBrowserIntegrationChanged = { enabled ->
                coroutineScope.launch {
                    settingsManager.setBrowserIntegrationEnabled(enabled)
                }
            },
            onRevokeClient = { clientId ->
                coroutineScope.launch {
                    settingsManager.revokeClient(clientId)
                }
            },
        )
    }
}

/**
 * Settings-only surface. Native messaging host manifest install/removal is issue #213 and is
 * intentionally not performed here. Live socket readiness is not probed; hub classes stay untouched.
 *
 * Expected manager API in [tech.arnav.twofac.settings], not defined in this file:
 * [PairedClientType] CLI, CHROME_EXTENSION, FIREFOX_EXTENSION, OTHER;
 * [PairedClientRecord] clientId, clientType, displayName, pairedAtEpochMillis, lastSeenEpochMillis.
 */
@Composable
private fun DesktopHubClientsCard(
    isCliIntegrationEnabled: Boolean,
    isBrowserIntegrationEnabled: Boolean,
    isTrayIconEnabled: Boolean,
    pairedClients: List<PairedClientRecord>,
    onCliIntegrationChanged: (Boolean) -> Unit,
    onBrowserIntegrationChanged: (Boolean) -> Unit,
    onRevokeClient: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(Res.string.settings_hub_section_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(Res.string.settings_hub_status),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (isTrayIconEnabled) {
                    stringResource(Res.string.settings_hub_tray_guidance_enabled)
                } else {
                    stringResource(Res.string.settings_hub_tray_guidance_disabled)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            IntegrationSwitch(
                title = stringResource(Res.string.settings_hub_cli_title),
                description = stringResource(Res.string.settings_hub_cli_description),
                status = if (isCliIntegrationEnabled) {
                    stringResource(Res.string.settings_hub_cli_status_enabled)
                } else {
                    stringResource(Res.string.settings_hub_cli_status_disabled)
                },
                checked = isCliIntegrationEnabled,
                onCheckedChange = onCliIntegrationChanged,
            )
            IntegrationSwitch(
                title = stringResource(Res.string.settings_hub_browser_title),
                description = stringResource(Res.string.settings_hub_browser_description),
                status = stringResource(Res.string.settings_hub_browser_manifest_status),
                checked = isBrowserIntegrationEnabled,
                onCheckedChange = onBrowserIntegrationChanged,
            )

            Text(
                text = stringResource(Res.string.settings_hub_clients_title),
                style = MaterialTheme.typography.titleSmall
            )
            if (pairedClients.isEmpty()) {
                Text(
                    text = stringResource(Res.string.settings_hub_clients_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                for (client in pairedClients) {
                    PairedClientRow(
                        client = client,
                        onRevoke = { onRevokeClient(client.clientId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun IntegrationSwitch(
    title: String,
    description: String,
    status: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PairedClientRow(
    client: PairedClientRecord,
    onRevoke: () -> Unit,
) {
    val displayName = client.displayName.ifBlank { client.clientId }
    val typeLabel = when (client.clientType) {
        PairedClientType.CLI -> stringResource(Res.string.settings_hub_client_type_cli)
        PairedClientType.CHROME_EXTENSION -> stringResource(Res.string.settings_hub_client_type_chrome)
        PairedClientType.FIREFOX_EXTENSION -> stringResource(Res.string.settings_hub_client_type_firefox)
        PairedClientType.OTHER -> stringResource(Res.string.settings_hub_client_type_other)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = typeLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = lastSeenText(client.lastSeenEpochMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = pairedAtText(client.pairedAtEpochMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val revokeDescription = stringResource(
                Res.string.settings_hub_revoke_content_description,
                displayName,
            )
            TextButton(
                onClick = onRevoke,
                modifier = Modifier.semantics { contentDescription = revokeDescription },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(Res.string.settings_hub_revoke))
            }
        }
    }
}

@Composable
private fun lastSeenText(epochMillis: Long): String {
    val rendered = formatEpochMillis(epochMillis) ?: return stringResource(Res.string.settings_hub_client_last_seen_never)
    return stringResource(Res.string.settings_hub_client_last_seen, rendered)
}

@Composable
private fun pairedAtText(epochMillis: Long): String {
    val rendered = formatEpochMillis(epochMillis) ?: return stringResource(Res.string.settings_hub_client_paired_never)
    return stringResource(Res.string.settings_hub_client_paired, rendered)
}

private fun formatEpochMillis(epochMillis: Long): String? {
    if (epochMillis <= 0L) return null
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMillis))
}
