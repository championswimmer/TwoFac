package tech.arnav.twofac.hub

import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.otp.isEquivalent
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.lib.uri.OtpAuthURI
import tech.arnav.twofac.session.SavedSessionPasskey
import tech.arnav.twofac.session.SessionManager
import tech.arnav.twofac.session.VaultOperationGate
import tech.arnav.twofac.session.VaultUnlockCoordinator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserMigrationTest {
    @Test
    fun `hasAccounts reads standalone storage without a local password session`() = runTest {
        val fixture = fixture()
        fixture.sharedVault.lock()

        assertTrue(fixture.migration.hasAccounts())
        assertFalse(fixture.sharedVault.isUnlocked())
        assertTrue(fixture.storage.deleteAllAccounts())
        assertFalse(fixture.migration.hasAccounts())
    }

    @Test
    fun `wrong password cannot send or wipe local accounts`() = runTest {
        val fixture = fixture()
        var sends = 0

        val imported = fixture.migration.importAccounts(
            password = "wrong-password",
            send = {
                sends++
                HubMutationResult(true, accountIds = listOf("desktop-1"))
            },
            listIds = { setOf("desktop-1") },
        )

        assertFalse(imported)
        assertEquals(0, sends)
        assertFalse(fixture.migration.wipe())
        assertEquals(1, fixture.storage.getAccountList().size)
        assertFalse(fixture.session.disabled)
    }

    @Test
    fun `verified idempotent import can wipe unchanged snapshot and clears local state`() = runTest {
        val fixture = fixture()
        var sent = emptyList<String>()

        val imported = fixture.migration.importAccounts(
            password = PASSWORD,
            send = { accounts ->
                sent = accounts.map { it.otpAuthUri }
                HubMutationResult(changed = false, accountIds = listOf("desktop-existing"))
            },
            listIds = { setOf("desktop-existing") },
        )

        assertTrue(imported)
        assertTrue(fixture.migration.hasVerifiedImport())
        assertEquals(1, sent.size)
        assertTrue(OtpAuthURI.parse(sent.single()).isEquivalent(OtpAuthURI.parse(URI_A)))
        assertTrue(fixture.migration.wipe())
        assertTrue(fixture.storage.getAccountList().isEmpty())
        assertFalse(fixture.sharedVault.isUnlocked())
        assertTrue(fixture.coordinator.state.value.isLocked)
        assertTrue(fixture.session.disabled)
        assertFalse(fixture.migration.hasVerifiedImport())
        assertFalse(fixture.migration.wipe())
    }

    @Test
    fun `incomplete remote result cannot authorize wipe`() = runTest {
        val fixture = fixture()

        val imported = fixture.migration.importAccounts(
            password = PASSWORD,
            send = { HubMutationResult(changed = true, accountIds = emptyList()) },
            listIds = { emptySet() },
        )

        assertFalse(imported)
        assertFalse(fixture.migration.wipe())
        assertEquals(1, fixture.storage.getAccountList().size)
    }

    @Test
    fun `remote result IDs must still be present after import`() = runTest {
        val fixture = fixture()

        val imported = fixture.migration.importAccounts(
            password = PASSWORD,
            send = { HubMutationResult(changed = true, accountIds = listOf("missing")) },
            listIds = { emptySet() },
        )

        assertFalse(imported)
        assertFalse(fixture.migration.wipe())
        assertEquals(1, fixture.storage.getAccountList().size)
    }

    @Test
    fun `local mutation after verified import invalidates wipe authorization`() = runTest {
        val fixture = fixture()

        assertTrue(
            fixture.migration.importAccounts(
                password = PASSWORD,
                send = { HubMutationResult(changed = true, accountIds = listOf("desktop-1")) },
                listIds = { setOf("desktop-1") },
            ),
        )
        assertTrue(fixture.sharedVault.addAccount(URI_B))

        assertFalse(fixture.migration.wipe())
        assertEquals(2, fixture.storage.getAccountList().size)
        assertFalse(fixture.session.disabled)
    }

    @Test
    fun `local mutation during remote import invalidates wipe authorization`() = runTest {
        val fixture = fixture()

        val imported = fixture.migration.importAccounts(
            password = PASSWORD,
            send = { _ ->
                fixture.sharedVault.addAccount(URI_B)
                HubMutationResult(changed = true, accountIds = listOf("desktop-1"))
            },
            listIds = { setOf("desktop-1") },
        )

        assertFalse(imported)
        assertFalse(fixture.migration.wipe())
        assertEquals(2, fixture.storage.getAccountList().size)
        assertTrue(fixture.sharedVault.isUnlocked())
        assertFalse(fixture.session.disabled)
    }

    private suspend fun fixture(): Fixture {
        val storage = MemoryStorage()
        val sharedVault = TwoFacLib.initialise(storage, passKey = PASSWORD)
        assertTrue(sharedVault.addAccount(URI_A))
        val coordinator = VaultUnlockCoordinator(sharedVault)
        val session = FakeSessionManager()
        return Fixture(
            storage = storage,
            sharedVault = sharedVault,
            coordinator = coordinator,
            session = session,
            migration = BrowserMigration(
                storage = storage,
                sessionManager = session,
                vaultUnlockCoordinator = coordinator,
                operationGate = VaultOperationGate(),
            ),
        )
    }

    private data class Fixture(
        val storage: MemoryStorage,
        val sharedVault: TwoFacLib,
        val coordinator: VaultUnlockCoordinator,
        val session: FakeSessionManager,
        val migration: BrowserMigration,
    )

    private class FakeSessionManager : SessionManager {
        var disabled = false

        override fun isAvailable() = true
        override fun isRememberPasskeyEnabled() = !disabled
        override fun setRememberPasskey(enabled: Boolean) {
            disabled = !enabled
        }
        override suspend fun getSavedPasskey(): String = error("Migration must not read sessions")
        override suspend fun getSavedPasskeyForUnlock(): SavedSessionPasskey =
            error("Migration must not read sessions")
        override fun savePasskey(passkey: String) = error("Migration must not cache sessions")
        override fun clearPasskey() {
            disabled = true
        }
    }

    private companion object {
        const val PASSWORD = "correct-password"
        const val URI_A = "otpauth://totp/Test:a?secret=JBSWY3DPEHPK3PXP&issuer=Test"
        const val URI_B = "otpauth://totp/Test:b?secret=GEZDGNBVGY3TQOJQ&issuer=Test"
    }
}
