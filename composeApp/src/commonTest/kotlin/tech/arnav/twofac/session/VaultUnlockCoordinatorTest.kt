package tech.arnav.twofac.session

import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.security.PasswordReauthenticationReason
import tech.arnav.twofac.lib.security.VaultUnlockSource
import tech.arnav.twofac.lib.storage.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VaultUnlockCoordinatorTest {
    @Test
    fun `off preserves unlocked access`() = runTest {
        val lib = unlockedLibrary()
        val coordinator = coordinator(
            lib = lib,
            policy = PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.OFF,
            ),
        )

        val state = coordinator.onApplicationForeground()

        assertTrue(state.isAccessAllowed)
        assertTrue(lib.isUnlocked())
    }

    @Test
    fun `access is allowed before expiry and locked at inclusive boundary`() = runTest {
        val lastVerified = 100L
        val intervalSeconds = 2L * 24L * 60L * 60L
        val clock = FakeClock(lastVerified + intervalSeconds - 1)
        val lib = unlockedLibrary()
        val policy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.TWO_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = lastVerified,
        )
        val coordinator = coordinator(lib, policy, clock)

        assertTrue(coordinator.onVaultAccess().isAccessAllowed)

        clock.now = lastVerified + intervalSeconds
        val state = coordinator.onApplicationForeground()

        assertTrue(state.requiresManualVerification)
        assertFalse(lib.isUnlocked())
    }

    @Test
    fun `manual success resets policy while secure and cached cannot`() = runTest {
        val clock = FakeClock(200_000L)
        val provider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            )
        )
        val lib = unlockedLibrary()
        val coordinator = VaultUnlockCoordinator(
            lib,
            provider,
            PasswordReauthenticationEvaluator(clock),
        )

        assertEquals(
            VaultUnlockResult.ManualVerificationRequired,
            coordinator.unlock("password", VaultUnlockSource.SECURE_DEVICE),
        )
        assertEquals(1L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)
        assertFalse(lib.isUnlocked())

        assertEquals(
            VaultUnlockResult.ManualVerificationRequired,
            coordinator.unlock("password", VaultUnlockSource.CACHED_SESSION),
        )
        assertEquals(1L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)

        assertIs<VaultUnlockResult.Succeeded>(
            coordinator.unlock("password", VaultUnlockSource.MANUAL_PASSWORD)
        )
        assertEquals(200_000L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)
        assertTrue(lib.isUnlocked())
    }

    @Test
    fun `secure cancellation and failure do not grant due vault`() = runTest {
        val clock = FakeClock(200_000L)
        val provider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            )
        )
        val lib = unlockedLibrary()
        val coordinator = VaultUnlockCoordinator(
            lib,
            provider,
            PasswordReauthenticationEvaluator(clock),
        )
        var promptInvoked = false

        val cancelled = coordinator.attemptUnlock(VaultUnlockSource.SECURE_DEVICE) {
            promptInvoked = true
            null
        }
        val failed = coordinator.unlock("wrong-password", VaultUnlockSource.CACHED_SESSION)

        assertEquals(VaultUnlockResult.ManualVerificationRequired, cancelled)
        assertFalse(promptInvoked)
        assertEquals(VaultUnlockResult.ManualVerificationRequired, failed)
        assertFalse(lib.isUnlocked())
    }

    @Test
    fun `successful secure unlock before expiry observes time without resetting manual timestamp`() =
        runTest {
            val provider = InMemoryPasswordReauthenticationPolicyProvider(
                PasswordReauthenticationPolicy(
                    interval = PasswordReauthenticationInterval.TWO_DAYS,
                    lastSuccessfulManualVerificationAtEpochSeconds = 1L,
                )
            )
            val lib = unlockedLibrary()
            lib.lock()
            val coordinator = VaultUnlockCoordinator(
                lib,
                provider,
                PasswordReauthenticationEvaluator(FakeClock(100L)),
            )

            assertIs<VaultUnlockResult.Succeeded>(
                coordinator.unlock("password", VaultUnlockSource.SECURE_DEVICE)
            )

            assertEquals(1L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)
            assertEquals(100L, provider.load().maxObservedAtEpochSeconds)
            assertTrue(lib.isUnlocked())
        }

    @Test
    fun `secure cancellation and failed verification leave a locked vault locked`() = runTest {
        val lib = unlockedLibrary()
        lib.lock()
        val coordinator = coordinator(
            lib,
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            ),
            FakeClock(100L),
        )

        assertEquals(
            VaultUnlockResult.Cancelled,
            coordinator.attemptUnlock(VaultUnlockSource.SECURE_DEVICE) { null },
        )
        assertFalse(lib.isUnlocked())

        assertIs<VaultUnlockResult.Failed>(
            coordinator.unlock("wrong-password", VaultUnlockSource.CACHED_SESSION)
        )
        assertFalse(lib.isUnlocked())
    }

    @Test
    fun `manual cancellation still locks an expired open vault`() = runTest {
        val lib = unlockedLibrary()
        val coordinator = coordinator(
            lib,
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            ),
            FakeClock(200_000L),
        )

        val result = coordinator.attemptUnlock(VaultUnlockSource.MANUAL_PASSWORD) { null }

        assertEquals(VaultUnlockResult.Cancelled, result)
        assertFalse(lib.isUnlocked())
        assertTrue(coordinator.state.value.requiresManualVerification)
    }

    @Test
    fun `repeat checks keep locking expired vault`() = runTest {
        val policy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.TWO_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1L,
        )
        val lib = unlockedLibrary()
        val coordinator = coordinator(lib, policy, FakeClock(200_000L))

        repeat(2) {
            assertTrue(coordinator.onVaultReEntry().requiresManualVerification)
            assertFalse(lib.isUnlocked())
        }
    }

    @Test
    fun `policy update immediately enforces shortened interval`() = runTest {
        val lib = unlockedLibrary()
        val provider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.THIRTY_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            ),
        )
        val coordinator = VaultUnlockCoordinator(
            lib,
            provider,
            PasswordReauthenticationEvaluator(FakeClock(10L * 24L * 60L * 60L)),
        )

        val state = coordinator.updatePolicy(
            provider.load().copy(interval = PasswordReauthenticationInterval.SEVEN_DAYS),
        )

        assertTrue(state.requiresManualVerification)
        assertFalse(lib.isUnlocked())
    }

    @Test
    fun `storage reset disables policy and locks without deleting storage`() = runTest {
        val lib = unlockedLibrary()
        val provider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
                maxObservedAtEpochSeconds = 2L,
                rollbackRecoveryAtEpochSeconds = 2L,
            ),
        )
        val coordinator = VaultUnlockCoordinator(
            lib,
            provider,
            PasswordReauthenticationEvaluator(FakeClock(200_000L)),
        )

        coordinator.resetPolicyAfterStorageReset()

        assertEquals(PasswordReauthenticationPolicy(), provider.load())
        assertFalse(lib.isUnlocked())
        assertEquals(PasswordReauthenticationReason.DISABLED, coordinator.state.value.reason)
        assertNull(coordinator.state.value.deadlineAtEpochSeconds)
    }

    private fun coordinator(
        lib: TwoFacLib,
        policy: PasswordReauthenticationPolicy,
        clock: FakeClock = FakeClock(200_000L),
    ) = VaultUnlockCoordinator(
        twoFacLib = lib,
        policyProvider = InMemoryPasswordReauthenticationPolicyProvider(policy),
        evaluator = PasswordReauthenticationEvaluator(clock),
    )

    private suspend fun unlockedLibrary(): TwoFacLib {
        val storage = MemoryStorage()
        val lib = TwoFacLib.initialise(storage)
        lib.unlock("password")
        lib.addAccount(
            "otpauth://totp/Test:alice?secret=JBSWY3DPEHPK3PXP&issuer=Test"
        )
        return lib
    }

    private class FakeClock(
        var now: Long,
    ) : PasswordReauthenticationClock {
        override fun nowEpochSeconds(): Long = now
    }
}
