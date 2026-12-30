package tech.arnav.twofac.cli.tui

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.prompt
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.hub.CliVaultClient
import tech.arnav.twofac.cli.runtime.cliVaultSession
import tech.arnav.twofac.cli.storage.CliConfig
import tech.arnav.twofac.cli.storage.CliConfigStore
import tech.arnav.twofac.cli.theme.CliTheme
import tech.arnav.twofac.cli.theme.CliThemeStyles
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState
import tech.arnav.twofac.lib.hub.HubMethod
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class TuiApp(
    private val terminal: Terminal = Terminal(),
    private val navigator: TuiNavigator = TuiNavigator(),
    private val screens: Map<TuiScreenId, TuiScreen> = defaultScreens(),
    private val renderLoop: TuiRenderLoop = TuiRenderLoop(terminal),
) : KoinComponent {
    private val styles: CliThemeStyles = CliTheme.styles(terminal)
    private lateinit var client: CliVaultClient

    @OptIn(ExperimentalTime::class)
    fun run() {
        val session = cliVaultSession()
        try {
            val resolved = runBlocking { session.resolve() }
            client = resolved.client
            runCatching {
                runBlocking {
                    client.unlock(null) { terminal.prompt("Enter passkey", hideInput = true) }
                }
            }.getOrElse { error ->
                terminal.println("Failed to unlock vault: ${error.message}")
                return
            }

            val config = CliConfigStore.read()
            val warning = if (!client.desktop && resolved.state == DesktopHubDetectionState.DESKTOP_RUNNING) {
                "Desktop is running; standalone changes can compete with its session."
            } else null
            val initialState = TuiAppState(
                nowEpochSeconds = Clock.System.now().epochSeconds,
                home = HomeScreenState(accounts = runCatching { runBlocking { fetchOtpEntries() } }.getOrDefault(emptyList())),
                settings = SettingsScreenState(config.storageBackend, config.issuerIconsEnabled),
                activeBackend = if (client.desktop) "desktop" else "standalone",
                endpoint = resolved.endpoint,
                message = warning,
            )

            terminal.println()
            runCatching {
                renderLoop.run(
                    initialState = initialState,
                    render = { state -> screenFor(state).render(state, styles) },
                    onKey = { event, state -> applyAction(state, screenFor(state).onKey(event, state)) },
                    onTick = ::onTick,
                )
            }.onFailure { error -> terminal.println("Failed to run interactive mode: ${error.message}") }
        } finally {
            session.close()
        }
    }

    private fun screenFor(state: TuiAppState) = screens[state.navigator.current] ?: screens.getValue(TuiScreenId.HOME)

    private fun applyAction(state: TuiAppState, action: TuiAction): TuiAppState = when (action) {
        TuiAction.LockVault -> lockVault(state)
        TuiAction.UnlockVault -> unlockVault(state)
        TuiAction.ConfirmRemoveSelectedAccount -> removeSelectedAccount(state)
        TuiAction.ConfirmSelectedAccountColor -> updateSelectedAccountColor(state)
        TuiAction.SubmitNewAccount -> submitNewAccount(state)
        TuiAction.CycleStorageBackend, TuiAction.ToggleIssuerIcons -> persistSettings(navigator.reduce(state, action))
        else -> navigator.reduce(state, action)
    }

    private fun lockVault(state: TuiAppState): TuiAppState = runCatching {
        runBlocking { client.lock() }
        clearSensitiveState(state, "Vault locked; press u to unlock")
    }.getOrElse { state.copy(message = "Lock failed: ${it.message}") }

    private fun unlockVault(state: TuiAppState): TuiAppState = runCatching {
        runBlocking { client.unlock(null) { terminal.prompt("Enter passkey", hideInput = true) } }
        refreshHomeAccounts(state.copy(isVaultUnlocked = true, message = "Vault unlocked"))
    }.getOrElse { clearSensitiveState(state, "Unlock failed: ${it.message}") }

    private fun persistSettings(state: TuiAppState): TuiAppState = if (
        CliConfigStore.write(CliConfig(state.settings.backend, state.settings.issuerIconsEnabled))
    ) state else state.copy(message = "Failed to persist CLI settings")

    private fun removeSelectedAccount(state: TuiAppState): TuiAppState {
        val id = state.selectedAccountId ?: return state.copy(message = "No account selected")
        val removed = runCatching { runBlocking { client.deleteAccount(id) } }
            .getOrElse { return state.copy(message = "Remove failed: ${it.message}") }
        if (!removed) return state.copy(message = "Account not found")
        return navigator.reduce(
            refreshHomeAccounts(state.copy(selectedAccountId = null, account = AccountScreenState(), message = "Account removed")),
            TuiAction.Back,
        )
    }

    private fun updateSelectedAccountColor(state: TuiAppState): TuiAppState {
        val id = state.selectedAccountId ?: return state.copy(message = "No account selected")
        val updated = runCatching { runBlocking { client.updateAccountColor(id, state.account.selectedPendingColor) } }
            .getOrElse { return state.copy(message = "Color update failed: ${it.message}") }
        if (!updated) return state.copy(message = "Account not found")
        return refreshHomeAccounts(state.copy(account = state.account.copy(isColorPickerActive = false), message = "Account color updated"))
    }

    private fun submitNewAccount(state: TuiAppState): TuiAppState {
        val uri = state.addAccount.uriInput.trim()
        if (uri.isBlank()) return state.copy(addAccount = state.addAccount.copy(message = "URI cannot be empty"))
        val added = runCatching { runBlocking { client.addAccount(uri) } }
            .getOrElse { return state.copy(addAccount = state.addAccount.copy(message = "Failed: ${it.message}")) }
        if (!added) return state.copy(addAccount = state.addAccount.copy(message = "Failed to add account"))
        return navigator.reduce(
            refreshHomeAccounts(state.copy(addAccount = AddAccountScreenState(), message = "Account added")),
            TuiAction.Back,
        )
    }

    private fun onTick(state: TuiAppState): TuiAppState {
        var next = state
        var accountChanged = false
        while (true) {
            val result = client.events.tryReceive()
            if (!result.isSuccess) {
                if (result.isClosed) return clearSensitiveState(next, "Vault connection closed; sensitive data cleared")
                break
            }
            when (result.getOrNull()) {
                HubMethod.VAULT_LOCKED, HubMethod.HUB_SHUTTING_DOWN ->
                    return clearSensitiveState(next, "Vault locked or Desktop stopped; sensitive data cleared")
                HubMethod.VAULT_UNLOCKED -> next = next.copy(isVaultUnlocked = true, message = "Vault unlocked")
                HubMethod.ACCOUNTS_CHANGED -> accountChanged = true
                else -> Unit
            }
        }
        return if (
            next.isVaultUnlocked &&
            (accountChanged || next.nowEpochSeconds != next.lastRefreshEpochSeconds)
        ) refreshHomeAccounts(next) else next
    }

    private fun clearSensitiveState(state: TuiAppState, message: String) = state.copy(
        isVaultUnlocked = false,
        home = HomeScreenState(),
        account = AccountScreenState(),
        addAccount = AddAccountScreenState(),
        selectedAccountId = null,
        navigator = TuiNavigatorState(),
        message = message,
    )

    private fun refreshHomeAccounts(state: TuiAppState): TuiAppState {
        if (!state.isVaultUnlocked) return clearSensitiveState(state, "Vault is locked")
        return runCatching {
            val accounts = runBlocking { fetchOtpEntries() }
            navigator.reduce(
                state.copy(lastRefreshEpochSeconds = state.nowEpochSeconds),
                TuiAction.RefreshHomeAccounts(accounts),
            )
        }.getOrElse { clearSensitiveState(state, "Refresh failed; sensitive data cleared") }
    }

    private suspend fun fetchOtpEntries() = client.getAllAccountOTPs().map { (account, otp) ->
        TuiOtpEntry(account.accountID, account.accountLabel, account.issuer, otp, account.nextCodeAt, account.color)
    }

    companion object {
        fun defaultScreens(): Map<TuiScreenId, TuiScreen> = listOf(
            HomeScreen(), AccountScreen(), SettingsScreen(), AddAccountScreen(),
        ).associateBy { it.id }
    }
}
