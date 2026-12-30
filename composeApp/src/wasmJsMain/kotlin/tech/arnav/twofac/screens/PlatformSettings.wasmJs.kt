package tech.arnav.twofac.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import tech.arnav.twofac.hub.DesktopBridgeClient
import tech.arnav.twofac.hub.DesktopPhase
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.desktop_link_action_auto
import twofac.composeapp.generated.resources.desktop_link_action_standalone
import twofac.composeapp.generated.resources.desktop_link_error_operation_failed
import twofac.composeapp.generated.resources.desktop_link_settings_body
import twofac.composeapp.generated.resources.desktop_link_settings_download
import twofac.composeapp.generated.resources.desktop_link_settings_missing
import twofac.composeapp.generated.resources.desktop_link_settings_title
import twofac.composeapp.generated.resources.desktop_link_settings_unsupported

@Composable
actual fun PlatformSettingsContent(onQuit: (() -> Unit)?) {
    val client = koinInject<DesktopBridgeClient>()
    val state by client.state.collectAsState()
    val uriHandler = LocalUriHandler.current
    if (state.phase == DesktopPhase.UNSUPPORTED) {
        DesktopStandaloneSettingsCard(
            body = stringResource(Res.string.desktop_link_settings_unsupported),
            failed = state.failed,
        )
        return
    }

    DesktopStandaloneSettingsCard(
        body = if (state.phase == DesktopPhase.MISSING) {
            stringResource(Res.string.desktop_link_settings_missing)
        } else {
            stringResource(Res.string.desktop_link_settings_body)
        },
        failed = state.failed,
    ) {
        if (state.phase == DesktopPhase.MISSING) {
            OutlinedButton(
                onClick = { uriHandler.openUri(DESKTOP_DOWNLOAD_URL) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.desktop_link_settings_download))
            }
            Button(
                onClick = client::auto,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.desktop_link_action_auto))
            }
        } else if (state.phase == DesktopPhase.STANDALONE) {
            Button(
                onClick = client::auto,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.desktop_link_action_auto))
            }
            OutlinedButton(
                onClick = client::standalone,
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.desktop_link_action_standalone))
            }
        }
    }
}

@Composable
private fun DesktopStandaloneSettingsCard(
    body: String,
    failed: Boolean,
    actions: @Composable () -> Unit = {},
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.desktop_link_settings_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (failed) {
                Text(
                    stringResource(Res.string.desktop_link_error_operation_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            actions()
        }
    }
}

private const val DESKTOP_DOWNLOAD_URL = "https://twofac.app/download"
