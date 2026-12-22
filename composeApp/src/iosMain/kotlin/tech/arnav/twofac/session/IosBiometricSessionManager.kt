package tech.arnav.twofac.session

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSUserDefaults
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthenticationWithBiometrics
import tech.arnav.twofac.lib.security.VaultUnlockSource
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

interface IosBiometricSessionOperations {
    fun isAvailable(): Boolean
    fun hasStoredPasskey(service: String, account: String): Boolean
    fun save(service: String, account: String, passkey: String): Boolean
    fun delete(service: String, account: String)
    suspend fun retrieve(service: String, account: String): String?
}

@OptIn(ExperimentalForeignApi::class)
class IosBiometricSessionManager(
    private val userDefaults: NSUserDefaults = NSUserDefaults.standardUserDefaults,
    private val vaultUnlockCoordinator: VaultUnlockCoordinator,
    private val sessionPasskeyCache: SessionPasskeyCache = InMemorySessionPasskeyCache(),
    private val operations: IosBiometricSessionOperations = DefaultIosBiometricSessionOperations(),
) : BiometricSessionManager, SessionRetentionCapableSecureSessionManager {

    companion object {
        private const val PREFS_BIOMETRIC_ENABLED = "twofac_biometric_enabled"
        private const val PREFS_RETENTION_POLICY = "twofac_secure_unlock_retention_policy"
        private const val KEYCHAIN_SERVICE = "tech.arnav.twofac"
        private const val KEYCHAIN_ACCOUNT = "vault_passkey"
    }

    override fun isAvailable(): Boolean = isBiometricAvailable()

    override fun isBiometricAvailable(): Boolean {
        return operations.isAvailable()
    }

    override fun isBiometricEnabled(): Boolean {
        return userDefaults.boolForKey(PREFS_BIOMETRIC_ENABLED) && isBiometricAvailable()
    }

    override fun isSecureUnlockReady(): Boolean {
        if (!secureUnlockPermitted()) return false
        return isBiometricEnabled() &&
            operations.hasStoredPasskey(KEYCHAIN_SERVICE, KEYCHAIN_ACCOUNT)
    }

    override fun setBiometricEnabled(enabled: Boolean) {
        userDefaults.setBool(enabled, forKey = PREFS_BIOMETRIC_ENABLED)
        if (!enabled) {
            clearPasskey()
        }
    }

    override fun isRememberPasskeyEnabled(): Boolean {
        // On iOS, "remember passkey" is synonymous with biometric unlock.
        return isBiometricEnabled()
    }

    override fun setRememberPasskey(enabled: Boolean) {
        // Delegate to biometric toggle — the two are synonymous on secure platforms.
        setBiometricEnabled(enabled)
    }

    override fun supportsSessionRetention(): Boolean = true

    override fun getSecureUnlockRetentionPolicy(): SecureUnlockRetentionPolicy {
        val storedValue = userDefaults.stringForKey(PREFS_RETENTION_POLICY)
        return storedValue
            ?.let { value -> SecureUnlockRetentionPolicy.entries.firstOrNull { it.name == value } }
            ?: SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME
    }

    override fun setSecureUnlockRetentionPolicy(policy: SecureUnlockRetentionPolicy) {
        userDefaults.setObject(policy.name, forKey = PREFS_RETENTION_POLICY)
        if (policy != SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION) {
            clearRetainedPasskey(sessionPasskeyCache)
        }
    }

    override suspend fun getSavedPasskey(): String? {
        return getSavedPasskeyForUnlock()?.passkey
    }

    override suspend fun getSavedPasskeyForUnlock(): SavedSessionPasskey? {
        if (!secureUnlockPermitted()) return null
        if (!isBiometricEnabled()) return null

        readRetainedPasskey(sessionPasskeyCache)?.let {
            if (!secureUnlockPermitted()) return null
            return SavedSessionPasskey(it, VaultUnlockSource.CACHED_SESSION)
        }

        val passkey = operations.retrieve(KEYCHAIN_SERVICE, KEYCHAIN_ACCOUNT) ?: return null
        if (!secureUnlockPermitted()) return null
        writeRetainedPasskey(sessionPasskeyCache, passkey)
        return SavedSessionPasskey(passkey, VaultUnlockSource.SECURE_DEVICE)
    }

    override fun savePasskey(passkey: String) {
        if (!isBiometricEnabled()) return
        writeRetainedPasskey(sessionPasskeyCache, passkey)
    }

    override fun clearPasskey() {
        clearRetainedPasskey(sessionPasskeyCache)
        operations.delete(KEYCHAIN_SERVICE, KEYCHAIN_ACCOUNT)
    }

    override suspend fun enrollPasskey(passkey: String): Boolean {
        if (!isBiometricAvailable()) {
            println("IosBiometricSessionManager: biometric not available, cannot enroll")
            return false
        }
        val saved = operations.save(KEYCHAIN_SERVICE, KEYCHAIN_ACCOUNT, passkey)
        if (saved) {
            writeRetainedPasskey(sessionPasskeyCache, passkey)
        }
        println("IosBiometricSessionManager: enrollPasskey save result=$saved")
        return saved
    }

    fun onLifecycleAccess(): VaultUnlockGateState {
        return clearCachedPasskeyIfBlocked(vaultUnlockCoordinator.onLifecycleAccess())
    }

    fun onForeground(): VaultUnlockGateState {
        return clearCachedPasskeyIfBlocked(vaultUnlockCoordinator.onForeground())
    }

    private fun clearCachedPasskeyIfBlocked(
        access: VaultUnlockGateState,
    ): VaultUnlockGateState {
        return access.also {
            if (!access.permitsNonManualUnlock) {
                clearRetainedPasskey(sessionPasskeyCache)
            }
        }
    }

    private fun secureUnlockPermitted(): Boolean =
        onLifecycleAccess().permitsNonManualUnlock
}

@OptIn(ExperimentalForeignApi::class)
private class DefaultIosBiometricSessionOperations : IosBiometricSessionOperations {
    override fun isAvailable(): Boolean {
        val context = LAContext()
        return context.canEvaluatePolicy(
            LAPolicyDeviceOwnerAuthenticationWithBiometrics,
            error = null,
        )
    }

    override fun hasStoredPasskey(service: String, account: String): Boolean =
        KeychainHelper.exists(service, account)

    override fun save(service: String, account: String, passkey: String): Boolean =
        KeychainHelper.save(
            service = service,
            account = account,
            value = passkey,
            requireBiometric = true,
        )

    override fun delete(service: String, account: String) {
        KeychainHelper.delete(service, account)
    }

    /**
     * Authenticate with Face ID / Touch ID, then read the passkey from Keychain.
     *
     * We explicitly evaluate LAContext before reading from the Keychain because
     * the iOS Simulator does not enforce biometric access control on Keychain
     * items (known Apple bug r. 82890873). On a real device the Keychain would
     * prompt Face ID automatically, but the explicit LAContext gate ensures
     * consistent behavior on both simulator and device.
     *
     * The authenticated LAContext is passed to KeychainHelper.read() via
     * kSecUseAuthenticationContext so that real devices do not double-prompt.
     */
    override suspend fun retrieve(service: String, account: String): String? =
        suspendCoroutine { continuation ->
            val context = LAContext()
            context.localizedFallbackTitle = "Use passkey instead"

            if (!context.canEvaluatePolicy(
                    LAPolicyDeviceOwnerAuthenticationWithBiometrics,
                    error = null,
                )
            ) {
                continuation.resume(null)
                return@suspendCoroutine
            }

            context.evaluatePolicy(
                policy = LAPolicyDeviceOwnerAuthenticationWithBiometrics,
                localizedReason = "Unlock TwoFac to access your 2FA codes",
            ) { success, _ ->
                if (success) {
                    // Pass the pre-authenticated LAContext to avoid double Face ID prompt on real devices.
                    continuation.resume(KeychainHelper.read(service, account, context))
                } else {
                    continuation.resume(null)
                }
            }
        }
}
