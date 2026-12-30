package tech.arnav.twofac.hub

import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.HubAddAccountParams
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.lib.storage.Storage
import tech.arnav.twofac.lib.storage.StoredAccount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopHubBatchMigrationTest {
    @Test
    fun `batch deduplicates by OTP seed while preserving input IDs and duplicates`() = runTest {
        val library = TwoFacLib.initialise(MemoryStorage(), passKey = "password")
        assertTrue(
            library.addAccount(
                "otpauth://totp/Existing:alice?secret=JBSWY3DPEHPK3PXP&issuer=Existing",
            ),
        )
        val existingId = library.getAllAccounts().single().accountID

        val result = addAccountsIdempotently(
            library,
            listOf(
                HubAddAccountParams(
                    "otpauth://totp/Renamed:bob?secret=jbswy3dpehpk3pxp&issuer=Renamed",
                ),
                HubAddAccountParams(
                    "otpauth://totp/New:first?secret=GEZDGNBVGY3TQOJQ&issuer=New",
                ),
                HubAddAccountParams(
                    "otpauth://totp/New:second?secret=GEZDGNBVGY3TQOJQ&issuer=New",
                ),
            ),
        )

        assertTrue(result.isComplete)
        assertEquals(1, result.addedAccountCount)
        assertEquals(2, library.getAllAccounts().size)
        assertEquals(existingId, result.accountIds[0])
        assertEquals(result.accountIds[1], result.accountIds[2])
    }

    @Test
    fun `all duplicate batch is complete without reporting a mutation`() = runTest {
        val library = TwoFacLib.initialise(MemoryStorage(), passKey = "password")
        library.addAccount(URI_A)
        val accountId = library.getAllAccounts().single().accountID

        val result = addAccountsIdempotently(
            library,
            listOf(HubAddAccountParams(URI_A), HubAddAccountParams(URI_A)),
        )

        assertTrue(result.isComplete)
        assertEquals(0, result.addedAccountCount)
        assertEquals(listOf(accountId, accountId), result.accountIds)
        assertEquals(1, library.getAllAccounts().size)
    }

    @Test
    fun `seed is not enough when OTP generation parameters differ`() = runTest {
        val library = TwoFacLib.initialise(MemoryStorage())
        library.unlock("password")

        val result = addAccountsIdempotently(
            library,
            listOf(
                HubAddAccountParams(URI_A),
                HubAddAccountParams("$URI_A&period=60"),
                HubAddAccountParams("$URI_A&algorithm=SHA256"),
            ),
        )

        assertTrue(result.isComplete)
        assertEquals(3, result.addedAccountCount)
        assertEquals(3, result.accountIds.toSet().size)
    }

    @Test
    fun `partial persistence failure returns no account IDs`() = runTest {
        val storage = FailNthSaveStorage(failingWrite = 2)
        val library = TwoFacLib.initialise(storage)
        library.unlock("password")

        val result = addAccountsIdempotently(
            library,
            listOf(
                HubAddAccountParams(URI_A),
                HubAddAccountParams("otpauth://totp/Test:b?secret=GEZDGNBVGY3TQOJQ&issuer=Test"),
            ),
        )

        assertFalse(result.isComplete)
        assertTrue(result.accountIds.isEmpty())
        assertEquals(1, result.addedAccountCount)
        assertEquals(1, storage.getAccountList().size)
    }

    private class FailNthSaveStorage(
        private val failingWrite: Int,
        private val delegate: MemoryStorage = MemoryStorage(),
    ) : Storage by delegate {
        private var writes = 0

        override suspend fun saveAccount(account: StoredAccount): Boolean {
            writes++
            return if (writes == failingWrite) false else delegate.saveAccount(account)
        }
    }

    private companion object {
        const val URI_A = "otpauth://totp/Test:a?secret=JBSWY3DPEHPK3PXP&issuer=Test"
    }
}
