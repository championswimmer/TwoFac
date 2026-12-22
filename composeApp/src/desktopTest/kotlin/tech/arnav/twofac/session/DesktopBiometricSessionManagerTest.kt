package tech.arnav.twofac.session

import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.security.VaultUnlockSource
import tech.arnav.twofac.lib.storage.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopBiometricSessionManagerTest {
    @Test
    fun duePolicyBlocksBeforeCacheAndKeychain() = runTest {
        val backend = FakeDesktopBackend(passkey = "password")
        val cache = CountingSessionCache("password")
        val library = lockedLibrary()
        val coordinator = coordinator(
            library = library,
            policy = expiredPolicy(),
            now = 200_000L,
        )
        val manager = DesktopBiometricSessionManager(
            backend,
            cache,
            coordinator,
            InMemoryDesktopBiometricPreferencesRepository(),
        )
        manager.setRememberPasskey(true)

        val attempt = manager.unlockWithOutcome()

        assertEquals(SecureUnlockOutcome.MANUAL_VERIFICATION_REQUIRED, attempt.outcome)
        assertNull(attempt.passkey)
        assertEquals(0, cache.readCount)
        assertEquals(0, backend.retrieveCount)
        assertFalse(library.isUnlocked())
    }

    @Test
    fun beforeExpiryUsesSecureSourceAndCachedSessionWithoutKeychain() = runTest {
        val backend = FakeDesktopBackend(passkey = "password")
        val cache = CountingSessionCache("password")
        val library = lockedLibrary()
        val policyProvider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 100L,
            )
        )
        val coordinator = VaultUnlockCoordinator(
            library,
            policyProvider,
            PasswordReauthenticationEvaluator(FixedClock(101L)),
        )
        val manager = DesktopBiometricSessionManager(
            backend,
            cache,
            coordinator,
            InMemoryDesktopBiometricPreferencesRepository(),
        )
        manager.setRememberPasskey(true)
        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)

        val saved = manager.getSavedPasskeyForUnlock()

        assertEquals(SecureUnlockOutcome.SUCCESS, manager.lastUnlockOutcome)
        assertEquals("password", saved?.passkey)
        assertEquals(VaultUnlockSource.CACHED_SESSION, saved?.source)
        assertEquals(1, cache.readCount)
        assertEquals(0, backend.retrieveCount)
        assertEquals(100L, policyProvider.load().lastSuccessfulManualVerificationAtEpochSeconds)
        assertTrue(library.isUnlocked())
    }

    @Test
    fun offAndUnsupportedBackendBehaviorRemainUnchanged() = runTest {
        val unsupportedManager = DesktopBiometricSessionManager(
            UnsupportedDesktopSecureUnlockBackend(),
            preferencesRepository = InMemoryDesktopBiometricPreferencesRepository(),
        )
        assertFalse(unsupportedManager.isAvailable())
        assertFalse(unsupportedManager.isSecureUnlockReady())
        assertNull(unsupportedManager.getSavedPasskey())

        val backend = FakeDesktopBackend(passkey = "password")
        val manager = DesktopBiometricSessionManager(
            backend = backend,
            sessionPasskeyCache = CountingSessionCache(),
            vaultUnlockCoordinator = coordinator(
                library = lockedLibrary(),
                policy = PasswordReauthenticationPolicy(),
                now = 10L,
            ),
            preferencesRepository = InMemoryDesktopBiometricPreferencesRepository(),
        )
        manager.setRememberPasskey(true)

        assertEquals("password", manager.getSavedPasskey())
        assertEquals(1, backend.retrieveCount)
    }

    @Test
    fun cancellationLeavesVaultLockedAndIsExplicit() = runTest {
        val backend = FakeDesktopBackend(passkey = null)
        val library = lockedLibrary()
        val manager = DesktopBiometricSessionManager(
            backend = backend,
            vaultUnlockCoordinator = coordinator(
                library = library,
                policy = PasswordReauthenticationPolicy(),
                now = 10L,
            ),
            preferencesRepository = InMemoryDesktopBiometricPreferencesRepository(),
        )
        manager.setRememberPasskey(true)

        val attempt = manager.unlockWithOutcome()

        assertEquals(SecureUnlockOutcome.CANCELLED, attempt.outcome)
        assertFalse(library.isUnlocked())
    }

    @Test
    fun focusAndTrayReopenReevaluateExpiry() = runTest {
        val clock = FixedClock(1_000L)
        val library = lockedLibrary()
        val policy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.TWO_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1L,
        )
        val coordinator = VaultUnlockCoordinator(
            library,
            InMemoryPasswordReauthenticationPolicyProvider(policy),
            PasswordReauthenticationEvaluator(clock),
        )
        val lifecycle = VaultLifecycleController(coordinator)
        assertFalse(lifecycle.onApplicationStart().requiresManualVerification)

        clock.now = 200_000L
        library.unlock("password")
        lifecycle.onApplicationForeground()
        assertFalse(library.isUnlocked())

        library.unlock("password")
        lifecycle.onVaultReopened()
        assertFalse(library.isUnlocked())
    }

    private suspend fun lockedLibrary(): TwoFacLib =
        TwoFacLib.initialise(MemoryStorage()).also {
            it.unlock("password")
            it.lock()
        }

    private fun expiredPolicy() = PasswordReauthenticationPolicy(
        interval = PasswordReauthenticationInterval.TWO_DAYS,
        lastSuccessfulManualVerificationAtEpochSeconds = 1L,
    )

    private fun coordinator(
        library: TwoFacLib,
        policy: PasswordReauthenticationPolicy,
        now: Long,
    ) = VaultUnlockCoordinator(
        library,
        InMemoryPasswordReauthenticationPolicyProvider(policy),
        PasswordReauthenticationEvaluator(FixedClock(now)),
    )
}

private class FixedClock(
    var now: Long,
) : PasswordReauthenticationClock {
    override fun nowEpochSeconds(): Long = now
}

private class FakeDesktopBackend(
    private val passkey: String?,
) : DesktopSecureUnlockBackend {
    var retrieveCount = 0
        private set

    override fun isAvailable(): Boolean = true
    override fun supportsStrongUserPresence(): Boolean = true
    override fun currentMode(): DesktopSecureUnlockMode =
        DesktopSecureUnlockMode.MACOS_KEYCHAIN_BIOMETRIC

    override suspend fun getSavedPasskey(): String? {
        retrieveCount++
        return passkey
    }

    override fun savePasskey(passkey: String) = Unit
    override fun clearPasskey() = Unit
    override fun hasStoredPasskey(): Boolean = true
    override suspend fun enrollPasskey(passkey: String): Boolean = true
}

private class CountingSessionCache(
    initial: String? = null,
) : SessionPasskeyCache {
    private var value = initial
    var readCount = 0
        private set

    override suspend fun read(): String? {
        readCount++
        return value
    }

    override fun write(passkey: String) {
        value = passkey
    }

    override fun clear() {
        value = null
    }
}

private class InMemoryDesktopBiometricPreferencesRepository(
    private var preferences: BiometricPreferences = BiometricPreferences(),
) : DesktopBiometricPreferencesRepository {
    override fun load(): BiometricPreferences = preferences
    override fun save(preferences: BiometricPreferences) {
        this.preferences = preferences
    }
}
