package tech.arnav.twofac.session

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tech.arnav.twofac.app.MainActivity
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.security.VaultUnlockSource
import tech.arnav.twofac.lib.storage.MemoryStorage

@RunWith(AndroidJUnit4::class)
class AndroidBiometricSessionManagerInstrumentedTest {

    @Test
    fun basicSessionMethodsAreCallable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var manager: AndroidBiometricSessionManager
            scenario.onActivity { activity ->
                manager = AndroidBiometricSessionManager(
                    context = ApplicationProvider.getApplicationContext(),
                    activityProvider = { activity },
                    vaultUnlockCoordinator = coordinator(),
                )
            }

            assertTrue(manager.isAvailable())
            val biometricAvailable = manager.isBiometricAvailable()
            manager.setBiometricEnabled(true)
            if (biometricAvailable) {
                assertTrue(manager.isBiometricEnabled())
            } else {
                assertFalse(manager.isBiometricEnabled())
            }
            manager.setBiometricEnabled(false)
            assertFalse(manager.isBiometricEnabled())
            manager.setRememberPasskey(false)
            assertFalse(manager.isRememberPasskeyEnabled())

            assertTrue(manager.supportsSessionRetention())
            assertEquals(
                SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME,
                manager.getSecureUnlockRetentionPolicy(),
            )
            manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)
            assertEquals(
                SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION,
                manager.getSecureUnlockRetentionPolicy(),
            )

            manager.setRememberPasskey(true)
            manager.savePasskey("test-passkey")
            manager.clearPasskey()

            manager.setRememberPasskey(false)
            val savedPasskey = runBlocking { manager.getSavedPasskey() }
            assertNull(savedPasskey)
        }
    }

    @Test
    fun duePolicyBlocksCachedAndNativePasskeyWithoutDeletingEncryptedItem() = runBlocking {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var manager: AndroidBiometricSessionManager
            val cache = InMemorySessionPasskeyCache("cached-passkey")
            var nativeCalls = 0
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val prefs = context.getSharedPreferences("twofac_session_prefs", android.content.Context.MODE_PRIVATE)
            prefs.edit()
                .putString("encrypted_passkey", "persisted-ciphertext")
                .putString("passkey_iv", "persisted-iv")
                .apply()

            scenario.onActivity { activity ->
                manager = AndroidBiometricSessionManager(
                    context = context,
                    activityProvider = { activity },
                    vaultUnlockCoordinator = coordinator(
                        policy = expiredPolicy(),
                        now = 200_000L,
                    ),
                    sessionPasskeyCache = cache,
                    biometricAvailableOverride = { true },
                    passkeyRetrieverOverride = { _, _ ->
                        nativeCalls += 1
                        "native-passkey"
                    },
                )
            }

            manager.setBiometricEnabled(true)
            assertTrue(manager.onForeground().requiresManualVerification)
            assertNull(manager.getSavedPasskey())
            assertEquals(0, nativeCalls)
            assertNull(cache.read())
            assertEquals("persisted-ciphertext", prefs.getString("encrypted_passkey", null))
            assertEquals("persisted-iv", prefs.getString("passkey_iv", null))
            manager.setBiometricEnabled(false)
        }
    }

    @Test
    fun offPolicyUsesCachedSourceAndPreservesNativeCancellation() = runBlocking {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var manager: AndroidBiometricSessionManager
            val cache = InMemorySessionPasskeyCache("cached-passkey")
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val prefs = context.getSharedPreferences("twofac_session_prefs", android.content.Context.MODE_PRIVATE)
            prefs.edit()
                .putString("encrypted_passkey", "persisted-ciphertext")
                .putString("passkey_iv", "persisted-iv")
                .apply()

            scenario.onActivity { activity ->
                manager = AndroidBiometricSessionManager(
                    context = context,
                    activityProvider = { activity },
                    vaultUnlockCoordinator = coordinator(),
                    sessionPasskeyCache = cache,
                    biometricAvailableOverride = { true },
                    passkeyRetrieverOverride = { _, _ -> null },
                )
            }
            manager.setBiometricEnabled(true)
            manager.setSecureUnlockRetentionPolicy(
                SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION,
            )

            val cached = manager.getSavedPasskeyForUnlock()
            assertEquals(VaultUnlockSource.CACHED_SESSION, cached?.source)
            manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME)
            assertNull(manager.getSavedPasskeyForUnlock())
            assertEquals("persisted-ciphertext", prefs.getString("encrypted_passkey", null))
            manager.setBiometricEnabled(false)
        }
    }

    private fun coordinator(
        policy: PasswordReauthenticationPolicy = PasswordReauthenticationPolicy(),
        now: Long = 100L,
    ): VaultUnlockCoordinator {
        val lib = TwoFacLib.initialise(MemoryStorage())
        return VaultUnlockCoordinator(
            twoFacLib = lib,
            policyProvider = InMemoryPasswordReauthenticationPolicyProvider(policy),
            evaluator = PasswordReauthenticationEvaluator(
                PasswordReauthenticationClock { now },
            ),
        )
    }

    private fun expiredPolicy() = PasswordReauthenticationPolicy(
        interval = PasswordReauthenticationInterval.TWO_DAYS,
        lastSuccessfulManualVerificationAtEpochSeconds = 1L,
    )
}
