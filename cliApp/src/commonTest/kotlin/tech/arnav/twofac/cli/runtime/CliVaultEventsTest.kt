package tech.arnav.twofac.cli.runtime

import kotlinx.coroutines.channels.Channel
import tech.arnav.twofac.lib.hub.HubMethod
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CliVaultEventsTest {
    @Test
    fun securityEventClearsSensitiveStateEvenWhenAccountsAlsoChanged() {
        val events = Channel<HubMethod>(Channel.UNLIMITED)
        events.trySend(HubMethod.ACCOUNTS_CHANGED)
        events.trySend(HubMethod.VAULT_LOCKED)

        val update = events.drainVaultEvents()

        assertTrue(update.clearSensitive)
        assertTrue(update.refreshAccounts)
    }

    @Test
    fun closedEventChannelFailsClosed() {
        val events = Channel<HubMethod>()
        events.close()

        assertTrue(events.drainVaultEvents().clearSensitive)
    }

    @Test
    fun unlockAndAccountEventsRequestARefresh() {
        val events = Channel<HubMethod>(Channel.UNLIMITED)
        events.trySend(HubMethod.VAULT_UNLOCKED)
        events.trySend(HubMethod.ACCOUNTS_CHANGED)

        val update = events.drainVaultEvents()

        assertFalse(update.clearSensitive)
        assertTrue(update.unlocked)
        assertTrue(update.refreshAccounts)
    }
}
