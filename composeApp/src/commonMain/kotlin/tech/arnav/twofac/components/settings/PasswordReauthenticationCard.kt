package tech.arnav.twofac.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.action_cancel
import twofac.composeapp.generated.resources.settings_password_reauthentication_card_content_description
import twofac.composeapp.generated.resources.settings_password_reauthentication_change
import twofac.composeapp.generated.resources.settings_password_reauthentication_change_content_description
import twofac.composeapp.generated.resources.settings_password_reauthentication_current
import twofac.composeapp.generated.resources.settings_password_reauthentication_description
import twofac.composeapp.generated.resources.settings_password_reauthentication_dialog_description
import twofac.composeapp.generated.resources.settings_password_reauthentication_dialog_title
import twofac.composeapp.generated.resources.settings_password_reauthentication_interval_15_days
import twofac.composeapp.generated.resources.settings_password_reauthentication_interval_2_days
import twofac.composeapp.generated.resources.settings_password_reauthentication_interval_30_days
import twofac.composeapp.generated.resources.settings_password_reauthentication_interval_7_days
import twofac.composeapp.generated.resources.settings_password_reauthentication_interval_90_days
import twofac.composeapp.generated.resources.settings_password_reauthentication_interval_off
import twofac.composeapp.generated.resources.settings_password_reauthentication_next_due
import twofac.composeapp.generated.resources.settings_password_reauthentication_not_scheduled
import twofac.composeapp.generated.resources.settings_password_reauthentication_title
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@Composable
fun PasswordReauthenticationCard(
    interval: PasswordReauthenticationInterval,
    nextRequiredAtEpochSeconds: Long?,
    onChangeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val intervalLabel = passwordReauthenticationIntervalLabel(interval)
    val dueLabel = nextRequiredAtEpochSeconds?.let(::formatPasswordReauthenticationDate)
    val cardDescription = stringResource(
        Res.string.settings_password_reauthentication_card_content_description,
        intervalLabel,
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = cardDescription },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_password_reauthentication_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(Res.string.settings_password_reauthentication_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compact = maxWidth < 480.dp
                val details = @Composable {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = if (compact) Modifier.fillMaxWidth() else Modifier,
                    ) {
                        Text(
                            text = stringResource(
                                Res.string.settings_password_reauthentication_current,
                                intervalLabel,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = if (dueLabel == null) {
                                stringResource(
                                    Res.string.settings_password_reauthentication_not_scheduled,
                                )
                            } else {
                                stringResource(
                                    Res.string.settings_password_reauthentication_next_due,
                                    dueLabel,
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val changeDescription = stringResource(
                    Res.string.settings_password_reauthentication_change_content_description,
                )
                if (compact) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        details()
                        OutlinedButton(
                            onClick = onChangeClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = changeDescription },
                        ) {
                            Text(stringResource(Res.string.settings_password_reauthentication_change))
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        details()
                        OutlinedButton(
                            onClick = onChangeClick,
                            modifier = Modifier.semantics {
                                contentDescription = changeDescription
                            },
                        ) {
                            Text(stringResource(Res.string.settings_password_reauthentication_change))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PasswordReauthenticationIntervalDialog(
    selectedInterval: PasswordReauthenticationInterval,
    onIntervalSelected: (PasswordReauthenticationInterval) -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(stringResource(Res.string.settings_password_reauthentication_dialog_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        Res.string.settings_password_reauthentication_dialog_description,
                    ),
                )
                Column(modifier = Modifier.selectableGroup()) {
                    PasswordReauthenticationInterval.entries.forEach { interval ->
                        val label = passwordReauthenticationIntervalLabel(interval)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = interval == selectedInterval,
                                    onClick = { onIntervalSelected(interval) },
                                    role = Role.RadioButton,
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = interval == selectedInterval,
                                onClick = null,
                            )
                            Text(
                                text = label,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}

@Composable
fun passwordReauthenticationIntervalLabel(
    interval: PasswordReauthenticationInterval,
): String = when (interval) {
    PasswordReauthenticationInterval.OFF ->
        stringResource(Res.string.settings_password_reauthentication_interval_off)
    PasswordReauthenticationInterval.TWO_DAYS ->
        stringResource(Res.string.settings_password_reauthentication_interval_2_days)
    PasswordReauthenticationInterval.SEVEN_DAYS ->
        stringResource(Res.string.settings_password_reauthentication_interval_7_days)
    PasswordReauthenticationInterval.FIFTEEN_DAYS ->
        stringResource(Res.string.settings_password_reauthentication_interval_15_days)
    PasswordReauthenticationInterval.THIRTY_DAYS ->
        stringResource(Res.string.settings_password_reauthentication_interval_30_days)
    PasswordReauthenticationInterval.NINETY_DAYS ->
        stringResource(Res.string.settings_password_reauthentication_interval_90_days)
}

@OptIn(ExperimentalTime::class)
private fun formatPasswordReauthenticationDate(epochSeconds: Long): String =
    Instant.fromEpochSeconds(epochSeconds).toString().take(10)
