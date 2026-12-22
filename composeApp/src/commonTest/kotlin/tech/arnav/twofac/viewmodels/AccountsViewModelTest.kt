package tech.arnav.twofac.viewmodels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import androidx.lifecycle.ViewModelStore
import tech.arnav.twofac.companion.CompanionSyncCoordinator
import tech.arnav.twofac.lib.importer.BulkImportResult
import kotlinx.coroutines.yield
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.security.VaultUnlockSource
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.lib.storage.Storage
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.session.InMemoryPasswordReauthenticationPolicyProvider
import tech.arnav.twofac.session.VaultUnlockCoordinator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class AccountsViewModelTest {
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `reauthentication lock clears decrypted state and blocks export and otp refresh`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val passkey = "test-passkey"
        val lib = TwoFacLib.initialise(MemoryStorage())
        lib.unlock(passkey)
        lib.addAccount(
            "otpauth://totp/Test:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Test"
        )
        val clock = MutablePasswordClock(100L)
        val coordinator = VaultUnlockCoordinator(
            twoFacLib = lib,
            policyProvider = InMemoryPasswordReauthenticationPolicyProvider(
                PasswordReauthenticationPolicy(
                    interval = PasswordReauthenticationInterval.TWO_DAYS,
                    lastSuccessfulManualVerificationAtEpochSeconds = 100L,
                )
            ),
            evaluator = PasswordReauthenticationEvaluator(clock),
        )
        val viewModel = AccountsViewModel(lib, coordinator)
        val store = ViewModelStore().apply { put("test", viewModel) }
        try {
            val accountId = lib.getAllAccounts().single().accountID
            assertNotNull(viewModel.getFreshOtpForAccount(accountId))
            assertTrue(viewModel.accountOtps.value.isNotEmpty())

            clock.now = 100L + 2L * 24L * 60L * 60L
            viewModel.evaluateOnApplicationForeground()
            yield()

            assertTrue(viewModel.accounts.value.isEmpty())
            assertTrue(viewModel.accountOtps.value.isEmpty())
            assertNull(viewModel.getOtpForAccount(accountId))
            assertNull(viewModel.getDecryptedUriForAccount(accountId))
            assertEquals(false, viewModel.twoFacLibUnlocked)
            assertEquals(false, lib.isUnlocked())
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `load accounts represents secure source and only manual resets due policy`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val provider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            )
        )
        val lib = TwoFacLib.initialise(MemoryStorage())
        lib.unlock("test-passkey")
        lib.addAccount(
            "otpauth://totp/Test:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Test"
        )
        lib.lock()
        val coordinator = VaultUnlockCoordinator(
            lib,
            provider,
            PasswordReauthenticationEvaluator(MutablePasswordClock(200_000L)),
        )
        val viewModel = AccountsViewModel(lib, coordinator)
        val store = ViewModelStore().apply { put("test", viewModel) }
        try {
            viewModel.loadAccountsWithOtps(
                "test-passkey",
                VaultUnlockSource.SECURE_DEVICE,
            )
            yield()
            while (viewModel.isLoading.value) yield()

            assertEquals(false, lib.isUnlocked())
            assertEquals(1L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)
            assertTrue(viewModel.accountOtps.value.isEmpty())

            viewModel.loadAccountsWithOtps(
                "test-passkey",
                VaultUnlockSource.MANUAL_PASSWORD,
            )
            repeat(100) {
                if (viewModel.isLoading.value || !viewModel.vaultState.value.isAccessAllowed) {
                    yield()
                }
            }

            assertTrue(
                lib.isUnlocked(),
                "error=${viewModel.error.value}, gate=${viewModel.vaultState.value}, " +
                    "policy=${provider.load()}",
            )
            assertEquals(200_000L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)
            assertTrue(viewModel.accountOtps.value.isNotEmpty())
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `expired add and import routes cannot reach vault writes without manual unlock`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val storage = MemoryStorage()
        val lib = TwoFacLib.initialise(storage)
        lib.unlock("test-passkey")
        val coordinator = VaultUnlockCoordinator(
            lib,
            InMemoryPasswordReauthenticationPolicyProvider(
                PasswordReauthenticationPolicy(
                    interval = PasswordReauthenticationInterval.TWO_DAYS,
                    lastSuccessfulManualVerificationAtEpochSeconds = 1L,
                ),
            ),
            PasswordReauthenticationEvaluator(MutablePasswordClock(200_000L)),
        )
        val viewModel = AccountsViewModel(lib, coordinator)
        val store = ViewModelStore().apply { put("test", viewModel) }
        try {
            var addCompleted = false
            viewModel.addAccount(
                "otpauth://totp/Test:alice?secret=JBSWY3DPEHPK3PXP&issuer=Test",
                passkey = null,
            ) {
                assertTrue(!it)
                addCompleted = true
            }
            while (!addCompleted) yield()

            val importCompletion = CompletableDeferred<BulkImportResult?>()
            viewModel.importAccounts(
                listOf(
                    "otpauth://totp/Test:bob?secret=JBSWY3DPEHPK3PXP&issuer=Test",
                ),
                passkey = null,
                importCompletion::complete,
            )

            assertNull(importCompletion.await())
            assertTrue(storage.getAccountList().isEmpty())
            assertTrue(viewModel.accounts.value.isEmpty())
            assertTrue(viewModel.accountOtps.value.isEmpty())
            assertTrue(!lib.isUnlocked())
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `bulk import unlocks refreshes state and syncs once`() = runTest {
        val lib = TwoFacLib.initialise(MemoryStorage())
        var syncs = 0
        val coordinator = object : CompanionSyncCoordinator {
            override suspend fun isCompanionActive() = true
            override suspend fun syncNow(manual: Boolean) = true
            override suspend fun onAccountsUnlocked() = Unit
            override suspend fun onAccountsChanged() { syncs++ }
        }
        val viewModel = AccountsViewModel(lib, companionSyncCoordinator = coordinator)
        val store = ViewModelStore().apply { put("test", viewModel) }
        try {
            val completion = CompletableDeferred<BulkImportResult?>()
            val uris = listOf("alice", "bob").map {
                "otpauth://totp/Example:$it?secret=JBSWY3DPEHPK3PXP&issuer=Example"
            }
            viewModel.importAccounts(uris, "123456", completion::complete)
            assertEquals(listOf(0, 1), completion.await()?.importedIndices)
            assertEquals(2, viewModel.accounts.value.size)
            assertEquals(2, viewModel.accountOtps.value.size)
            assertEquals(1, syncs)
        } finally { store.clear() }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `bulk import without passkey rejects locked vault`() = runTest {
        // On Kotlin/Native runTest blocks the main thread, so a real Dispatchers.Main
        // (used by viewModelScope) cannot resume after a thread hop such as resource loading.
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val lib = TwoFacLib.initialise(MemoryStorage())
        val viewModel = AccountsViewModel(lib)
        val store = ViewModelStore().apply { put("test", viewModel) }
        try {
            val completion = CompletableDeferred<BulkImportResult?>()
            viewModel.importAccounts(listOf("secret payload"), null, completion::complete)
            assertEquals(null, completion.await())
            assertTrue(viewModel.accounts.value.isEmpty())
            val error = assertNotNull(viewModel.error.value)
            assertTrue(error.isNotBlank())
            assertTrue(!error.contains("secret payload"))
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `partial bulk import refreshes persisted accounts and reports retry indices`() = runTest {
        val memory = MemoryStorage()
        var writes = 0
        val storage = object : Storage by memory {
            override suspend fun saveAccount(account: StoredAccount): Boolean {
                if (++writes == 2) return false
                return memory.saveAccount(account)
            }
        }
        val lib = TwoFacLib.initialise(storage, "123456")
        lib.unlock("123456")
        val viewModel = AccountsViewModel(lib)
        val store = ViewModelStore().apply { put("test", viewModel) }
        try {
            val completion = CompletableDeferred<BulkImportResult?>()
            val uris = listOf("alice", "bob").map {
                "otpauth://totp/Example:$it?secret=JBSWY3DPEHPK3PXP&issuer=Example"
            }
            viewModel.importAccounts(uris, null, completion::complete)
            val result = completion.await()
            assertEquals(listOf(0), result?.importedIndices)
            assertEquals(listOf(1), result?.failedIndices)
            assertEquals(1, viewModel.accounts.value.size)
            assertEquals(1, viewModel.accountOtps.value.size)
        } finally { store.clear() }
    }

    @Test
    fun `updateAccountColor refreshes accounts and otp state`() = runTest {
        val passkey = "test-passkey"
        val lib = TwoFacLib.initialise(storage = MemoryStorage(), passKey = passkey)
        lib.unlock(passkey)
        lib.addAccount(
            "otpauth://totp/Test:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Test"
        )
        val accountId = lib.getAllAccounts().single().accountID
        val viewModel = AccountsViewModel(twoFacLib = lib)

        var completed = false
        viewModel.updateAccountColor(accountId, AccountColorTag.TEAL) { success ->
            assertTrue(success)
            completed = true
        }
        while (!completed) yield()

        assertEquals(AccountColorTag.TEAL, viewModel.accounts.value.single().color)
        assertEquals(AccountColorTag.TEAL, viewModel.accountOtps.value.single().first.color)
    }

    @OptIn(ExperimentalTime::class)
    @Test
    fun `getFreshOtpForAccount refreshes stale cached otp`() = runTest {
        val passkey = "test-passkey"
        val lib = TwoFacLib.initialise(storage = MemoryStorage(), passKey = passkey)
        lib.unlock(passkey)
        lib.addAccount(
            "otpauth://totp/Test:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Test&period=1"
        )
        val accountId = lib.getAllAccounts().single().accountID

        val viewModel = AccountsViewModel(twoFacLib = lib)

        val firstOtp = viewModel.getFreshOtpForAccount(accountId)
        assertNotNull(firstOtp)
        assertEquals(firstOtp, viewModel.getOtpForAccount(accountId))

        waitForNextEpochSecond()

        // Cached accessor still returns the previous value until explicit refresh.
        val staleOtp = viewModel.getOtpForAccount(accountId)
        assertEquals(firstOtp, staleOtp)

        val refreshedOtp = viewModel.getFreshOtpForAccount(accountId)
        assertNotNull(refreshedOtp)
        assertNotEquals(firstOtp, refreshedOtp)
        assertEquals(refreshedOtp, viewModel.getOtpForAccount(accountId))
    }

    @OptIn(ExperimentalTime::class)
    private suspend fun waitForNextEpochSecond(timeoutSeconds: Long = 3L) {
        val startedAt = Clock.System.now().epochSeconds
        while (Clock.System.now().epochSeconds == startedAt) {
            if (Clock.System.now().epochSeconds - startedAt > timeoutSeconds) {
                error("Timed out waiting for the next epoch second")
            }
            yield()
        }
    }

    private class MutablePasswordClock(
        var now: Long,
    ) : PasswordReauthenticationClock {
        override fun nowEpochSeconds(): Long = now
    }
}
