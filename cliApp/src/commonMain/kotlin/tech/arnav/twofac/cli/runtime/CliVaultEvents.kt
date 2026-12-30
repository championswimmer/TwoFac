package tech.arnav.twofac.cli.runtime

import kotlinx.coroutines.channels.ReceiveChannel
import tech.arnav.twofac.lib.hub.HubMethod

data class VaultEventUpdate(
    val clearSensitive: Boolean,
    val refreshAccounts: Boolean,
    val unlocked: Boolean,
)

/** Drains currently queued Hub events without blocking and prioritizes fail-closed security events. */
fun ReceiveChannel<HubMethod>.drainVaultEvents(): VaultEventUpdate {
    var clearSensitive = false
    var refreshAccounts = false
    var unlocked = false
    while (true) {
        val result = tryReceive()
        if (!result.isSuccess) {
            clearSensitive = clearSensitive || result.isClosed
            break
        }
        when (result.getOrNull()) {
            HubMethod.VAULT_LOCKED, HubMethod.HUB_SHUTTING_DOWN -> clearSensitive = true
            HubMethod.ACCOUNTS_CHANGED -> refreshAccounts = true
            HubMethod.VAULT_UNLOCKED -> unlocked = true
            else -> Unit
        }
    }
    return VaultEventUpdate(clearSensitive, refreshAccounts, unlocked)
}
