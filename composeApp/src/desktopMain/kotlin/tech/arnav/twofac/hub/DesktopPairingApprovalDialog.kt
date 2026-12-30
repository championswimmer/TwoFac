package tech.arnav.twofac.hub

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import org.jetbrains.compose.resources.stringResource
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.settings_hub_pair_allow
import twofac.composeapp.generated.resources.settings_hub_pair_deny
import twofac.composeapp.generated.resources.settings_hub_pair_request_message
import twofac.composeapp.generated.resources.settings_hub_pair_request_title

@Composable
fun DesktopPairingApprovalDialog(
    request: DesktopPairingApprovalRequest,
    onDecision: () -> Unit,
) {
    LaunchedEffect(request) {
        request.awaitFinished()
        onDecision()
    }

    AlertDialog(
        onDismissRequest = {
            request.deny()
            onDecision()
        },
        title = { Text(stringResource(Res.string.settings_hub_pair_request_title)) },
        text = {
            Text(
                stringResource(
                    Res.string.settings_hub_pair_request_message,
                    "${request.displayName} (${request.clientType.name.replace('_', ' ')})",
                    request.verificationCode,
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    request.allow()
                    onDecision()
                },
            ) {
                Text(stringResource(Res.string.settings_hub_pair_allow))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    request.deny()
                    onDecision()
                },
            ) {
                Text(stringResource(Res.string.settings_hub_pair_deny))
            }
        },
    )
}
