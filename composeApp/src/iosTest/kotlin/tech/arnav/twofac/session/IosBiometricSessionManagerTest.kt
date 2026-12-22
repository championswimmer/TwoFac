package tech.arnav.twofac.session

import kotlinx.coroutines.test.runTest
import platform.Foundation.NSUserDefaults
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

class IosBiometricSessionManagerTest {

    private fun createManager(
        policy: PasswordReauthenticationPolicy = PasswordReauthenticationPolicy(),
        now: Long = 100L,
        cache: SessionPasskeyCache = InMemorySessionPasskeyCache(),
        operations: IosBiometricSessionOperations = FakeIosOperations(),
        policyProvider: PasswordReauthenticationPolicyProvider =
            InMemoryPasswordReauthenticationPolicyProvider(policy),
    ): IosBiometricSessionManager {
        val defaults = NSUserDefaults(suiteName = "IosBiometricSessionManagerTest")
        defaults.removePersistentDomainForName("IosBiometricSessionManagerTest")
        return IosBiometricSessionManager(
            userDefaults = defaults,
            vaultUnlockCoordinator = coordinator(policyProvider, now),
            sessionPasskeyCache = cache,
            operations = operations,
        )
    }

    @Test
    fun isAvailableMatchesBiometricAvailability() {
        val manager = createManager()
        assertEquals(manager.isBiometricAvailable(), manager.isAvailable())
    }

    @Test
    fun rememberPasskeyDelegatesToBiometric() {
        val manager = createManager()
        // isRememberPasskeyEnabled is synonymous with isBiometricEnabled
        assertFalse(manager.isRememberPasskeyEnabled())
        assertEquals(manager.isBiometricEnabled(), manager.isRememberPasskeyEnabled())
    }

    @Test
    fun getSavedPasskeyReturnsNullWhenBiometricDisabled() {
        runTest {
            val manager = createManager()
            manager.setBiometricEnabled(false)
            assertNull(manager.getSavedPasskey())
        }
    }

    @Test
    fun savePasskeyIsNoOp() {
        runTest {
            val manager = createManager()
            // savePasskey is a no-op on secure platforms — passkeys only stored via enrollPasskey
            manager.savePasskey("test-passkey")
            assertNull(manager.getSavedPasskey())
        }
    }

    @Test
    fun setBiometricEnabledWithFalseKeepsBiometricDisabled() {
        val manager = createManager()
        manager.setBiometricEnabled(false)
        assertFalse(manager.isBiometricEnabled())
    }

    @Test
    fun biometricEnablementRespectsAvailability() {
        val manager = createManager()
        val availability = manager.isBiometricAvailable()
        manager.setBiometricEnabled(true)
        assertEquals(availability, manager.isBiometricEnabled())
    }

    @Test
    fun secureUnlockReadinessRequiresBiometric() {
        runTest {
            val manager = createManager()
            // Without biometric, secure unlock is never ready
            manager.setBiometricEnabled(false)
            assertFalse(manager.isSecureUnlockReady())
        }
    }

    @Test
    fun sessionRetentionDefaultsToPromptEveryTime() {
        val manager = createManager()

        assertTrue(manager.supportsSessionRetention())
        assertEquals(
            SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME,
            manager.getSecureUnlockRetentionPolicy(),
        )
    }

    @Test
    fun sessionRetentionPolicyRoundTripsThroughUserDefaults() {
        val manager = createManager()

        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)
        assertEquals(
            SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION,
            manager.getSecureUnlockRetentionPolicy(),
        )

        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME)
        assertEquals(
            SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME,
            manager.getSecureUnlockRetentionPolicy(),
        )
    }

    @Test
    fun duePolicyBlocksLocalAuthenticationAndKeychainAccess() = runTest {
        val operations = FakeIosOperations(retrievedPasskey = "secret")
        val cache = InMemorySessionPasskeyCache("cached-secret")
        val manager = createManager(
            policy = expiredPolicy(),
            now = 200_000L,
            cache = cache,
            operations = operations,
        )
        manager.setBiometricEnabled(true)

        assertNull(manager.getSavedPasskey())
        assertEquals(0, operations.availabilityChecks)
        assertEquals(0, operations.retrieveCalls)
        assertEquals(0, operations.existsCalls)
        assertNull(cache.read())
    }

    @Test
    fun validPolicyUsesCachedSourceBeforeKeychain() = runTest {
        val operations = FakeIosOperations(retrievedPasskey = "keychain-secret")
        val manager = createManager(
            cache = InMemorySessionPasskeyCache("cached-secret"),
            operations = operations,
        )
        manager.setBiometricEnabled(true)
        manager.setSecureUnlockRetentionPolicy(
            SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION,
        )

        val saved = manager.getSavedPasskeyForUnlock()

        assertEquals("cached-secret", saved?.passkey)
        assertEquals(VaultUnlockSource.CACHED_SESSION, saved?.source)
        assertEquals(0, operations.retrieveCalls)
    }

    @Test
    fun secureCancellationAndEnrollmentDoNotResetPolicy() = runTest {
        val policy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.TWO_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1L,
        )
        val operations = FakeIosOperations(retrievedPasskey = null)
        val provider = InMemoryPasswordReauthenticationPolicyProvider(policy)
        val manager = createManager(
            policy = policy,
            operations = operations,
            policyProvider = provider,
        )
        manager.setBiometricEnabled(true)

        assertNull(manager.getSavedPasskey())
        assertTrue(manager.enrollPasskey("new-secret"))
        assertEquals(
            1L,
            provider.load().lastSuccessfulManualVerificationAtEpochSeconds,
        )
        assertEquals(1, operations.saveCalls)
        assertTrue(operations.savedPasskey == "new-secret")
    }

    @Test
    fun secureKeychainSourceIsReportedBeforeExpiry() = runTest {
        val manager = createManager(
            policy = PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 1L,
            ),
            operations = FakeIosOperations(retrievedPasskey = "keychain-secret"),
        )
        manager.setBiometricEnabled(true)

        val saved = manager.getSavedPasskeyForUnlock()

        assertEquals(VaultUnlockSource.SECURE_DEVICE, saved?.source)
        assertEquals("keychain-secret", saved?.passkey)
    }

    @Test
    fun foregroundClearsCachedPlaintextWhenPolicyBecomesDue() = runTest {
        val cache = InMemorySessionPasskeyCache("cached-secret")
        val manager = createManager(
            policy = expiredPolicy(),
            now = 200_000L,
            cache = cache,
        )

        assertTrue(manager.onForeground().requiresManualVerification)
        assertNull(cache.read())
    }

    private fun coordinator(
        provider: PasswordReauthenticationPolicyProvider,
        now: Long,
    ): VaultUnlockCoordinator = VaultUnlockCoordinator(
        twoFacLib = TwoFacLib.initialise(MemoryStorage()),
        policyProvider = provider,
        evaluator = PasswordReauthenticationEvaluator(
            PasswordReauthenticationClock { now },
        ),
    )

    private fun expiredPolicy() = PasswordReauthenticationPolicy(
        interval = PasswordReauthenticationInterval.TWO_DAYS,
        lastSuccessfulManualVerificationAtEpochSeconds = 1L,
    )

    private class FakeIosOperations(
        private val available: Boolean = true,
        private val hasStored: Boolean = true,
        private val retrievedPasskey: String? = null,
        private val saveResult: Boolean = true,
    ) : IosBiometricSessionOperations {
        var availabilityChecks = 0
        var existsCalls = 0
        var retrieveCalls = 0
        var saveCalls = 0
        var savedPasskey: String? = null

        override fun isAvailable(): Boolean {
            availabilityChecks += 1
            return available
        }

        override fun hasStoredPasskey(service: String, account: String): Boolean {
            existsCalls += 1
            return hasStored
        }

        override fun save(service: String, account: String, passkey: String): Boolean {
            saveCalls += 1
            savedPasskey = passkey
            return saveResult
        }

        override fun delete(service: String, account: String) = Unit

        override suspend fun retrieve(service: String, account: String): String? {
            retrieveCalls += 1
            return retrievedPasskey
        }
    }
}
