package tech.arnav.twofac.cli.tui

import tech.arnav.twofac.cli.storage.CliStorageBackend

class TuiNavigator {
    fun reduce(state: TuiAppState, action: TuiAction): TuiAppState {
        return when (action) {
            TuiAction.NoOp -> state
            TuiAction.Quit -> state.copy(shouldExit = true)
            TuiAction.LockVault, TuiAction.UnlockVault -> state
            TuiAction.Back -> pop(state)
            is TuiAction.Navigate -> push(state, action.destination)

            TuiAction.SelectNextAccount -> moveSelection(state, delta = 1)
            TuiAction.SelectPreviousAccount -> moveSelection(state, delta = -1)
            TuiAction.ActivateFilterInput -> state.copy(home = state.home.copy(isFilterInputActive = true))
            TuiAction.DeactivateFilterInput -> state.copy(home = state.home.copy(isFilterInputActive = false))
            is TuiAction.AppendFilterCharacter -> updateFilterQuery(state, state.home.filterQuery + action.character)
            TuiAction.RemoveFilterCharacter -> updateFilterQuery(state, state.home.filterQuery.dropLast(1))
            TuiAction.OpenSelectedAccount -> openSelectedAccount(state)
            is TuiAction.RefreshHomeAccounts -> refreshAccounts(state, action.accounts)

            TuiAction.ActivateRemoveConfirmation -> state.copy(
                account = state.account.copy(
                    isRemoveConfirmationActive = true,
                    message = "Press Enter to confirm removal, Escape to cancel",
                ),
            )
            TuiAction.DeactivateRemoveConfirmation -> state.copy(
                account = state.account.copy(
                    isRemoveConfirmationActive = false,
                    message = null,
                ),
            )
            TuiAction.ConfirmRemoveSelectedAccount -> state
            TuiAction.ActivateColorPicker -> activateColorPicker(state)
            TuiAction.DeactivateColorPicker -> state.copy(
                account = state.account.copy(
                    isColorPickerActive = false,
                    message = null,
                ),
            )
            TuiAction.SelectNextAccountColor -> moveColorSelection(state, delta = 1)
            TuiAction.SelectPreviousAccountColor -> moveColorSelection(state, delta = -1)
            TuiAction.ConfirmSelectedAccountColor -> state
            TuiAction.SubmitNewAccount -> state

            is TuiAction.AppendAddAccountCharacter -> {
                state.copy(
                    addAccount = state.addAccount.copy(
                        uriInput = state.addAccount.uriInput + action.character,
                        message = null
                    )
                )
            }
            TuiAction.RemoveAddAccountCharacter -> {
                state.copy(
                    addAccount = state.addAccount.copy(
                        uriInput = state.addAccount.uriInput.dropLast(1),
                        message = null
                    )
                )
            }

            TuiAction.CycleStorageBackend -> {
                val nextBackend = when (state.settings.backend) {
                    CliStorageBackend.AUTO -> CliStorageBackend.DESKTOP
                    CliStorageBackend.DESKTOP -> CliStorageBackend.STANDALONE
                    CliStorageBackend.STANDALONE -> CliStorageBackend.AUTO
                }
                state.copy(
                    settings = state.settings.copy(backend = nextBackend),
                    message = "Default backend set to ${nextBackend.cliValue} (restart to apply)",
                )
            }

            TuiAction.ToggleIssuerIcons -> {
                val issuerIconsEnabled = !state.settings.issuerIconsEnabled
                state.copy(
                    settings = state.settings.copy(issuerIconsEnabled = issuerIconsEnabled),
                    message = if (issuerIconsEnabled) {
                        "Issuer icons enabled"
                    } else {
                        "Issuer icons disabled"
                    },
                )
            }
        }
    }

    private fun pop(state: TuiAppState): TuiAppState {
        val currentStack = state.navigator.stack
        val nextStack = if (currentStack.size > 1) currentStack.dropLast(1) else currentStack
        return state.copy(navigator = state.navigator.copy(stack = nextStack))
    }

    private fun push(state: TuiAppState, destination: TuiScreenId): TuiAppState {
        val currentStack = state.navigator.stack
        if (currentStack.lastOrNull() == destination) return state

        return state.copy(
            navigator = state.navigator.copy(stack = currentStack + destination),
        )
    }

    private fun moveSelection(state: TuiAppState, delta: Int): TuiAppState {
        val filtered = state.home.filteredAccounts()
        if (filtered.isEmpty()) return state

        val nextIndex = (state.home.selectedIndex + delta).coerceIn(0, filtered.lastIndex)
        return state.copy(home = state.home.copy(selectedIndex = nextIndex))
    }

    private fun updateFilterQuery(state: TuiAppState, nextQuery: String): TuiAppState {
        val updatedHome = state.home.copy(filterQuery = nextQuery)
        return state.copy(home = clampSelection(updatedHome))
    }

    private fun openSelectedAccount(state: TuiAppState): TuiAppState {
        val selected = state.home.filteredAccounts().getOrNull(state.home.selectedIndex) ?: return state
        return push(
            state.copy(
                selectedAccountId = selected.accountId,
                account = state.account.copy(
                    isRemoveConfirmationActive = false,
                    message = null,
                ),
            ),
            TuiScreenId.ACCOUNT,
        )
    }

    private fun refreshAccounts(state: TuiAppState, accounts: List<TuiOtpEntry>): TuiAppState {
        val updatedHome = state.home.copy(accounts = accounts)
        return state.copy(home = clampSelection(updatedHome))
    }

    private fun activateColorPicker(state: TuiAppState): TuiAppState {
        val selected = state.home.accounts.firstOrNull { it.accountId == state.selectedAccountId }
        val selectedIndex = accountColorChoices.indexOf(selected?.color).takeIf { it >= 0 } ?: 0
        return state.copy(
            account = state.account.copy(
                isColorPickerActive = true,
                isRemoveConfirmationActive = false,
                selectedColorIndex = selectedIndex,
                message = "Choose a color, then press Enter to save",
            ),
        )
    }

    private fun moveColorSelection(state: TuiAppState, delta: Int): TuiAppState {
        if (!state.account.isColorPickerActive) return state
        val nextIndex = (state.account.selectedColorIndex + delta).floorMod(accountColorChoices.size)
        return state.copy(account = state.account.copy(selectedColorIndex = nextIndex, message = null))
    }

    private fun clampSelection(home: HomeScreenState): HomeScreenState {
        val filteredCount = home.filteredAccounts().size
        if (filteredCount <= 0) {
            return home.copy(selectedIndex = 0)
        }

        return home.copy(selectedIndex = home.selectedIndex.coerceIn(0, filteredCount - 1))
    }
}

private fun Int.floorMod(modulus: Int): Int = ((this % modulus) + modulus) % modulus
