package tech.arnav.twofac.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import tech.arnav.twofac.components.accounts.AccountColorSelector
import tech.arnav.twofac.components.accounts.AccountListItem
import tech.arnav.twofac.components.otp.OTPCard
import tech.arnav.twofac.hub.DesktopBridgeClient
import tech.arnav.twofac.hub.DesktopPhase
import tech.arnav.twofac.hub.DesktopState
import tech.arnav.twofac.hub.MigrationPhase
import tech.arnav.twofac.lib.hub.HubOtpResult
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.action_cancel
import twofac.composeapp.generated.resources.action_save
import twofac.composeapp.generated.resources.action_unlock
import twofac.composeapp.generated.resources.app_name
import twofac.composeapp.generated.resources.desktop_link_account_delete
import twofac.composeapp.generated.resources.desktop_link_account_title
import twofac.composeapp.generated.resources.desktop_link_action_auto
import twofac.composeapp.generated.resources.desktop_link_action_import
import twofac.composeapp.generated.resources.desktop_link_action_keep_desktop
import twofac.composeapp.generated.resources.desktop_link_action_lock
import twofac.composeapp.generated.resources.desktop_link_action_open_desktop
import twofac.composeapp.generated.resources.desktop_link_action_pair
import twofac.composeapp.generated.resources.desktop_link_action_retry
import twofac.composeapp.generated.resources.desktop_link_action_standalone
import twofac.composeapp.generated.resources.desktop_link_action_stay_standalone
import twofac.composeapp.generated.resources.desktop_link_action_unlock_desktop
import twofac.composeapp.generated.resources.desktop_link_action_unlock_password
import twofac.composeapp.generated.resources.desktop_link_action_wipe_browser
import twofac.composeapp.generated.resources.desktop_link_add_title
import twofac.composeapp.generated.resources.desktop_link_add_uri_label
import twofac.composeapp.generated.resources.desktop_link_add_uri_placeholder
import twofac.composeapp.generated.resources.desktop_link_connecting_body
import twofac.composeapp.generated.resources.desktop_link_connecting_title
import twofac.composeapp.generated.resources.desktop_link_error_body
import twofac.composeapp.generated.resources.desktop_link_error_operation_failed
import twofac.composeapp.generated.resources.desktop_link_error_title
import twofac.composeapp.generated.resources.desktop_link_home_empty
import twofac.composeapp.generated.resources.desktop_link_locked_body
import twofac.composeapp.generated.resources.desktop_link_locked_title
import twofac.composeapp.generated.resources.desktop_link_migration_body
import twofac.composeapp.generated.resources.desktop_link_migration_password_body
import twofac.composeapp.generated.resources.desktop_link_migration_password_title
import twofac.composeapp.generated.resources.desktop_link_migration_title
import twofac.composeapp.generated.resources.desktop_link_migration_verified_body
import twofac.composeapp.generated.resources.desktop_link_migration_verified_title
import twofac.composeapp.generated.resources.desktop_link_nav_accounts
import twofac.composeapp.generated.resources.desktop_link_nav_home
import twofac.composeapp.generated.resources.desktop_link_nav_settings
import twofac.composeapp.generated.resources.desktop_link_pairing_body
import twofac.composeapp.generated.resources.desktop_link_pairing_title
import twofac.composeapp.generated.resources.desktop_link_password_body
import twofac.composeapp.generated.resources.desktop_link_password_label
import twofac.composeapp.generated.resources.desktop_link_password_title
import twofac.composeapp.generated.resources.desktop_link_settings_body
import twofac.composeapp.generated.resources.desktop_link_settings_repair
import twofac.composeapp.generated.resources.desktop_link_settings_request_import
import twofac.composeapp.generated.resources.desktop_link_settings_title
import twofac.composeapp.generated.resources.desktop_link_stopped_body
import twofac.composeapp.generated.resources.desktop_link_stopped_title
import twofac.composeapp.generated.resources.desktop_link_synced
import twofac.composeapp.generated.resources.otp_copied

private enum class RemoteDestination { HOME, ACCOUNTS, SETTINGS }
private enum class RemotePasswordMode { NONE, UNLOCK, IMPORT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteDesktopScreen(
    state: DesktopState,
    client: DesktopBridgeClient,
) {
    var destination by remember { mutableStateOf(RemoteDestination.HOME) }
    var passwordMode by remember { mutableStateOf(RemotePasswordMode.NONE) }

    LaunchedEffect(state.phase) {
        if (state.phase == DesktopPhase.MANUAL) passwordMode = RemotePasswordMode.UNLOCK
        if (state.phase != DesktopPhase.CONNECTED) destination = RemoteDestination.HOME
    }

    when (state.phase) {
        DesktopPhase.CONNECTING -> RemoteStatusScreen(
            title = stringResource(Res.string.desktop_link_connecting_title),
            body = stringResource(Res.string.desktop_link_connecting_body),
            busy = true,
            failed = state.failed,
        )

        DesktopPhase.STOPPED -> RemoteStatusScreen(
            title = stringResource(Res.string.desktop_link_stopped_title),
            body = stringResource(Res.string.desktop_link_stopped_body),
            busy = state.busy,
            failed = state.failed,
            primaryLabel = stringResource(Res.string.desktop_link_action_open_desktop),
            onPrimary = client::launchDesktop,
            secondaryLabel = stringResource(Res.string.desktop_link_action_standalone),
            onSecondary = client::standalone,
            tertiaryLabel = stringResource(Res.string.desktop_link_action_retry),
            onTertiary = client::retry,
        )

        DesktopPhase.PAIRING -> RemoteStatusScreen(
            title = stringResource(Res.string.desktop_link_pairing_title),
            body = stringResource(Res.string.desktop_link_pairing_body),
            busy = state.busy,
            failed = state.failed,
            primaryLabel = stringResource(Res.string.desktop_link_action_pair),
            onPrimary = client::pair,
            secondaryLabel = stringResource(Res.string.desktop_link_action_open_desktop),
            onSecondary = client::launchDesktop,
            tertiaryLabel = stringResource(Res.string.desktop_link_action_standalone),
            onTertiary = client::standalone,
            tertiaryAlwaysEnabled = true,
        )

        DesktopPhase.LOCKED,
        DesktopPhase.MANUAL -> {
            val biometricAvailable = state.phase == DesktopPhase.LOCKED && state.biometric
            RemoteStatusScreen(
                title = stringResource(Res.string.desktop_link_locked_title),
                body = stringResource(Res.string.desktop_link_locked_body),
                busy = state.busy,
                failed = state.failed,
                primaryLabel = if (biometricAvailable) {
                    stringResource(Res.string.desktop_link_action_unlock_desktop)
                } else {
                    stringResource(Res.string.desktop_link_action_unlock_password)
                },
                onPrimary = {
                    if (biometricAvailable) client.unlock() else passwordMode = RemotePasswordMode.UNLOCK
                },
                secondaryLabel = if (biometricAvailable) {
                    stringResource(Res.string.desktop_link_action_unlock_password)
                } else {
                    stringResource(Res.string.desktop_link_action_standalone)
                },
                onSecondary = {
                    if (biometricAvailable) passwordMode = RemotePasswordMode.UNLOCK else client.standalone()
                },
                tertiaryLabel = stringResource(Res.string.desktop_link_action_standalone),
                onTertiary = if (biometricAvailable) client::standalone else null,
            )
        }

        DesktopPhase.ERROR -> RemoteStatusScreen(
            title = stringResource(Res.string.desktop_link_error_title),
            body = stringResource(Res.string.desktop_link_error_body),
            busy = state.busy,
            failed = state.failed,
            primaryLabel = stringResource(Res.string.desktop_link_action_retry),
            onPrimary = client::retry,
            secondaryLabel = stringResource(Res.string.desktop_link_action_standalone),
            onSecondary = client::standalone,
            tertiaryLabel = stringResource(Res.string.desktop_link_action_pair),
            onTertiary = client::pair,
        )

        DesktopPhase.CONNECTED -> Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(Res.string.app_name)) },
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    actions = {
                        IconButton(onClick = client::lock, enabled = !state.busy) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = stringResource(Res.string.desktop_link_action_lock),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    RemoteDestination.entries.forEach { item ->
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { destination = item },
                            icon = {
                                Icon(
                                    item.icon,
                                    contentDescription = stringResource(item.label),
                                )
                            },
                            label = { Text(stringResource(item.label)) },
                        )
                    }
                }
            },
        ) { padding ->
            when (destination) {
                RemoteDestination.HOME -> RemoteCodes(
                    accounts = state.accounts,
                    failed = state.failed,
                    onDismissError = client::dismissError,
                    modifier = Modifier.padding(padding),
                )
                RemoteDestination.ACCOUNTS -> RemoteAccounts(
                    accounts = state.accounts,
                    busy = state.busy,
                    onAdd = client::add,
                    onDelete = client::delete,
                    onRecolor = client::recolor,
                    modifier = Modifier.padding(padding),
                )
                RemoteDestination.SETTINGS -> RemoteDesktopSettings(
                    busy = state.busy,
                    failed = state.failed,
                    onAuto = client::auto,
                    onStandalone = client::standalone,
                    onPair = client::pair,
                    onRetry = client::retry,
                    onRequestImport = client::requestImport,
                    modifier = Modifier.padding(padding),
                )
            }
        }

        DesktopPhase.UNSUPPORTED,
        DesktopPhase.STANDALONE,
        DesktopPhase.MISSING -> Unit
    }

    DesktopMigrationDialogs(
        phase = state.migration,
        busy = state.busy,
        passwordMode = passwordMode,
        onPasswordModeChange = { passwordMode = it },
        onImport = client::importAccounts,
        onArchive = client::archive,
        onWipe = client::wipe,
        onStandalone = client::standalone,
    )

    DesktopPasswordDialog(
        visible = passwordMode == RemotePasswordMode.UNLOCK,
        busy = state.busy,
        title = stringResource(Res.string.desktop_link_password_title),
        description = stringResource(Res.string.desktop_link_password_body),
        onSubmit = { password -> client.unlock(password) },
        onDismiss = { passwordMode = RemotePasswordMode.NONE },
    )
}

private val RemoteDestination.icon
    get() = when (this) {
        RemoteDestination.HOME -> Icons.Rounded.Home
        RemoteDestination.ACCOUNTS -> Icons.Rounded.ManageAccounts
        RemoteDestination.SETTINGS -> Icons.Rounded.Settings
    }

private val RemoteDestination.label
    get() = when (this) {
        RemoteDestination.HOME -> Res.string.desktop_link_nav_home
        RemoteDestination.ACCOUNTS -> Res.string.desktop_link_nav_accounts
        RemoteDestination.SETTINGS -> Res.string.desktop_link_nav_settings
    }

@Composable
private fun RemoteStatusScreen(
    title: String,
    body: String,
    busy: Boolean,
    failed: Boolean,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    tertiaryLabel: String? = null,
    onTertiary: (() -> Unit)? = null,
    tertiaryAlwaysEnabled: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = Icons.Rounded.DesktopMac,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp),
        )
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (busy) CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        if (failed) {
            Text(
                stringResource(Res.string.desktop_link_error_operation_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        if (primaryLabel != null && onPrimary != null) {
            Button(onClick = onPrimary, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(primaryLabel)
            }
        }
        if (secondaryLabel != null && onSecondary != null) {
            OutlinedButton(
                onClick = onSecondary,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(secondaryLabel) }
        }
        if (tertiaryLabel != null && onTertiary != null) {
            TextButton(
                onClick = onTertiary,
                enabled = tertiaryAlwaysEnabled || !busy,
            ) { Text(tertiaryLabel) }
        }
    }
}

@Composable
private fun RemoteCodes(
    accounts: List<HubOtpResult>,
    failed: Boolean,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val copied = stringResource(Res.string.otp_copied)

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.DesktopMac, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            stringResource(Res.string.desktop_link_synced),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (failed) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(Res.string.desktop_link_error_operation_failed),
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                IconButton(onClick = onDismissError) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(Res.string.action_cancel))
                                }
                            }
                        }
                    }
                }
            }
            if (accounts.isEmpty()) {
                item {
                    RemoteEmptyState(stringResource(Res.string.desktop_link_home_empty))
                }
            } else {
                items(accounts, key = { it.account.accountId }) { result ->
                    OTPCard(
                        account = result.account.toDisplayAccount(),
                        otpCode = result.codes.currentOTP,
                        nextOtp = result.codes.nextOTP,
                        onCopyOtp = { otp ->
                            clipboard.setText(AnnotatedString(otp))
                            coroutineScope.launch { snackbarHostState.showSnackbar(copied) }
                        },
                    )
                }
                item { Box(Modifier.padding(4.dp)) }
            }
        }
        SnackbarHost(snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun RemoteAccounts(
    accounts: List<HubOtpResult>,
    busy: Boolean,
    onAdd: (String, AccountColorTag?) -> Unit,
    onDelete: (String) -> Unit,
    onRecolor: (String, AccountColorTag?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAdd by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<HubOtpResult?>(null) }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(Res.string.desktop_link_add_title))
            }
        },
    ) { padding ->
        if (accounts.isEmpty()) {
            RemoteEmptyState(
                stringResource(Res.string.desktop_link_home_empty),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(accounts, key = { it.account.accountId }) { result ->
                    AccountListItem(
                        accountLabel = result.account.accountLabel,
                        issuer = result.account.issuer,
                        color = result.account.color,
                        onClick = { selected = result },
                    )
                }
            }
        }
    }

    AddRemoteAccountDialog(
        visible = showAdd,
        busy = busy,
        onAdd = { uri, color ->
            onAdd(uri, color)
            showAdd = false
        },
        onDismiss = { showAdd = false },
    )

    selected?.let { result ->
        ManageRemoteAccountDialog(
            result = result,
            busy = busy,
            onRecolor = { color -> onRecolor(result.account.accountId, color) },
            onDelete = {
                onDelete(result.account.accountId)
                selected = null
            },
            onDismiss = { selected = null },
        )
    }
}

@Composable
private fun RemoteDesktopSettings(
    busy: Boolean,
    failed: Boolean,
    onAuto: () -> Unit,
    onStandalone: () -> Unit,
    onPair: () -> Unit,
    onRetry: () -> Unit,
    onRequestImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(Res.string.desktop_link_settings_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(Res.string.desktop_link_settings_body),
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
                Button(onClick = onAuto, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.desktop_link_action_auto))
                }
                OutlinedButton(onClick = onStandalone, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.desktop_link_action_standalone))
                }
                TextButton(onClick = onPair, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.desktop_link_settings_repair))
                }
                TextButton(onClick = onRetry, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.desktop_link_action_retry))
                }
                TextButton(onClick = onRequestImport, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.desktop_link_settings_request_import))
                }
            }
        }
    }
}

@Composable
private fun AddRemoteAccountDialog(
    visible: Boolean,
    busy: Boolean,
    onAdd: (String, AccountColorTag?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var uri by remember(visible) { mutableStateOf("") }
    var color by remember(visible) { mutableStateOf<AccountColorTag?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(Res.string.desktop_link_add_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = uri,
                    onValueChange = { uri = it },
                    label = { Text(stringResource(Res.string.desktop_link_add_uri_label)) },
                    placeholder = { Text(stringResource(Res.string.desktop_link_add_uri_placeholder)) },
                    enabled = !busy,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AccountColorSelector(
                    selectedColor = color,
                    onColorSelected = { color = it },
                    enabled = !busy,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val submitted = uri.trim()
                    uri = ""
                    onAdd(submitted, color)
                },
                enabled = !busy && uri.isNotBlank(),
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ManageRemoteAccountDialog(
    result: HubOtpResult,
    busy: Boolean,
    onRecolor: (AccountColorTag?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(Res.string.desktop_link_account_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(result.account.accountLabel, style = MaterialTheme.typography.titleMedium)
                AccountColorSelector(
                    selectedColor = result.account.color,
                    onColorSelected = onRecolor,
                    enabled = !busy,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDelete,
                enabled = !busy,
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(stringResource(Res.string.desktop_link_account_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}

@Composable
private fun DesktopMigrationDialogs(
    phase: MigrationPhase,
    busy: Boolean,
    passwordMode: RemotePasswordMode,
    onPasswordModeChange: (RemotePasswordMode) -> Unit,
    onImport: (String) -> Unit,
    onArchive: () -> Unit,
    onWipe: () -> Unit,
    onStandalone: () -> Unit,
) {
    when (phase) {
        MigrationPhase.NONE -> Unit
        MigrationPhase.OFFER -> {
            if (passwordMode != RemotePasswordMode.IMPORT) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text(stringResource(Res.string.desktop_link_migration_title)) },
                    text = { Text(stringResource(Res.string.desktop_link_migration_body)) },
                    confirmButton = {
                        TextButton(
                            onClick = { onPasswordModeChange(RemotePasswordMode.IMPORT) },
                            enabled = !busy,
                        ) { Text(stringResource(Res.string.desktop_link_action_import)) }
                    },
                    dismissButton = {
                        Column(horizontalAlignment = Alignment.End) {
                            TextButton(onClick = onArchive, enabled = !busy) {
                                Text(stringResource(Res.string.desktop_link_action_keep_desktop))
                            }
                            TextButton(onClick = onStandalone, enabled = !busy) {
                                Text(stringResource(Res.string.desktop_link_action_stay_standalone))
                            }
                        }
                    },
                )
            }
            DesktopPasswordDialog(
                visible = passwordMode == RemotePasswordMode.IMPORT,
                busy = busy,
                title = stringResource(Res.string.desktop_link_migration_password_title),
                description = stringResource(Res.string.desktop_link_migration_password_body),
                actionLabel = stringResource(Res.string.desktop_link_action_import),
                onSubmit = onImport,
                onDismiss = { onPasswordModeChange(RemotePasswordMode.NONE) },
            )
        }
        MigrationPhase.VERIFIED -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(Res.string.desktop_link_migration_verified_title)) },
            text = { Text(stringResource(Res.string.desktop_link_migration_verified_body)) },
            confirmButton = {
                TextButton(onClick = onArchive, enabled = !busy) {
                    Text(stringResource(Res.string.desktop_link_action_keep_desktop))
                }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onWipe, enabled = !busy) {
                        Text(stringResource(Res.string.desktop_link_action_wipe_browser))
                    }
                    TextButton(onClick = onStandalone, enabled = !busy) {
                        Text(stringResource(Res.string.desktop_link_action_stay_standalone))
                    }
                }
            },
        )
    }
}

/** Passwords deliberately use remember, never rememberSaveable, and are erased at every exit. */
@Composable
private fun DesktopPasswordDialog(
    visible: Boolean,
    busy: Boolean,
    title: String,
    description: String,
    actionLabel: String = stringResource(Res.string.action_unlock),
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var password by remember(visible) { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(visible) {
        if (!visible) password = ""
    }

    AlertDialog(
        onDismissRequest = {
            if (!busy) {
                password = ""
                onDismiss()
            }
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(description)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(Res.string.desktop_link_password_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        keyboardController?.hide()
                        if (password.isNotBlank() && !busy) {
                            val submitted = password
                            password = ""
                            onSubmit(submitted)
                        }
                    }),
                    enabled = !busy,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val submitted = password
                    password = ""
                    onSubmit(submitted)
                },
                enabled = password.isNotBlank() && !busy,
            ) { Text(actionLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    password = ""
                    onDismiss()
                },
                enabled = !busy,
            ) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

@Composable
private fun RemoteEmptyState(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun tech.arnav.twofac.lib.hub.HubDisplayAccount.toDisplayAccount():
    StoredAccount.DisplayAccount = StoredAccount.DisplayAccount(
    accountID = accountId,
    accountLabel = accountLabel,
    nextCodeAt = nextCodeAt,
    issuer = issuer,
    color = color,
)
