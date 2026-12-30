package tech.arnav.twofac.cli.tui

import com.github.ajalt.mordant.input.KeyboardEvent
import com.github.ajalt.mordant.rendering.Widget
import tech.arnav.twofac.cli.storage.CliStorageBackend
import tech.arnav.twofac.cli.theme.CliThemeStyles
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.theme.AccountColorTag

enum class TuiScreenId {
    HOME,
    ACCOUNT,
    SETTINGS,
    ADD_ACCOUNT,
}

data class AddAccountScreenState(
    val uriInput: String = "",
    val message: String? = null,
)

data class TuiOtpEntry(
    val accountId: String,
    val accountLabel: String,
    val issuer: String?,
    val otp: OtpCodes,
    val nextCodeAt: Long,
    val color: AccountColorTag? = null,
)

data class HomeScreenState(
    val accounts: List<TuiOtpEntry> = emptyList(),
    val filterQuery: String = "",
    val isFilterInputActive: Boolean = false,
    val selectedIndex: Int = 0,
)

data class TuiNavigatorState(
    val stack: List<TuiScreenId> = listOf(TuiScreenId.HOME),
) {
    val current: TuiScreenId
        get() = stack.lastOrNull() ?: TuiScreenId.HOME
}

data class AccountScreenState(
    val isRemoveConfirmationActive: Boolean = false,
    val isColorPickerActive: Boolean = false,
    val selectedColorIndex: Int = 0,
    val message: String? = null,
) {
    val selectedPendingColor: AccountColorTag?
        get() = accountColorChoices[selectedColorIndex.coerceIn(accountColorChoices.indices)]
}

val accountColorChoices: List<AccountColorTag?> = listOf(null) + AccountColorTag.entries

data class SettingsScreenState(
    val backend: CliStorageBackend = CliStorageBackend.AUTO,
    val issuerIconsEnabled: Boolean = true,
)

data class TuiAppState(
    val navigator: TuiNavigatorState = TuiNavigatorState(),
    val home: HomeScreenState = HomeScreenState(),
    val account: AccountScreenState = AccountScreenState(),
    val settings: SettingsScreenState = SettingsScreenState(),
    val addAccount: AddAccountScreenState = AddAccountScreenState(),
    val selectedAccountId: String? = null,
    val shouldExit: Boolean = false,
    val isVaultUnlocked: Boolean = true,
    val activeBackend: String = "standalone",
    val endpoint: String? = null,
    val tick: Long = 0,
    val nowEpochSeconds: Long = 0,
    val lastRefreshEpochSeconds: Long = 0,
    val message: String? = null,
)

sealed interface TuiAction {
    data object NoOp : TuiAction
    data object Quit : TuiAction
    data object LockVault : TuiAction
    data object UnlockVault : TuiAction
    data object Back : TuiAction
    data class Navigate(val destination: TuiScreenId) : TuiAction

    data object SelectNextAccount : TuiAction
    data object SelectPreviousAccount : TuiAction
    data object ActivateFilterInput : TuiAction
    data object DeactivateFilterInput : TuiAction
    data class AppendFilterCharacter(val character: Char) : TuiAction
    data object RemoveFilterCharacter : TuiAction
    data object OpenSelectedAccount : TuiAction
    data class RefreshHomeAccounts(val accounts: List<TuiOtpEntry>) : TuiAction

    data object ActivateRemoveConfirmation : TuiAction
    data object DeactivateRemoveConfirmation : TuiAction
    data object ConfirmRemoveSelectedAccount : TuiAction
    data object ActivateColorPicker : TuiAction
    data object DeactivateColorPicker : TuiAction
    data object SelectNextAccountColor : TuiAction
    data object SelectPreviousAccountColor : TuiAction
    data object ConfirmSelectedAccountColor : TuiAction

    data class AppendAddAccountCharacter(val character: Char) : TuiAction
    data object RemoveAddAccountCharacter : TuiAction
    data object SubmitNewAccount : TuiAction

    data object CycleStorageBackend : TuiAction
    data object ToggleIssuerIcons : TuiAction
}

interface TuiScreen {
    val id: TuiScreenId

    fun render(state: TuiAppState, styles: CliThemeStyles): Widget

    fun onKey(event: KeyboardEvent, state: TuiAppState): TuiAction = TuiAction.NoOp
}

fun HomeScreenState.filteredAccounts(): List<TuiOtpEntry> {
    val normalizedQuery = filterQuery.trim().lowercase()
    if (normalizedQuery.isBlank()) return accounts

    return accounts.filter { account ->
        account.accountLabel.lowercase().contains(normalizedQuery) ||
            (account.issuer?.lowercase()?.contains(normalizedQuery) == true)
    }
}
