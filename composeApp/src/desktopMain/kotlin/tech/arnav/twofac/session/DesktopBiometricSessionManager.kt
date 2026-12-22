package tech.arnav.twofac.session

import ca.gosyer.appdirs.AppDirs
import io.github.xxfast.kstore.KStore
import io.github.xxfast.kstore.file.storeOf
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.Serializable
import tech.arnav.twofac.lib.security.VaultUnlockSource

@Serializable
data class BiometricPreferences(
    val biometricEnabled: Boolean = false,
    val rememberPasskeyEnabled: Boolean = false,
    val secureUnlockRetentionPolicy: SecureUnlockRetentionPolicy = SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME,
)

interface DesktopBiometricPreferencesRepository {
    fun load(): BiometricPreferences
    fun save(preferences: BiometricPreferences)
}

class DesktopBiometricSessionManager(
    private val backend: DesktopSecureUnlockBackend,
    private val sessionPasskeyCache: SessionPasskeyCache = InMemorySessionPasskeyCache(),
    private val vaultUnlockCoordinator: VaultUnlockCoordinator? = null,
    preferencesRepository: DesktopBiometricPreferencesRepository? = null,
) : BiometricSessionManager, SessionRetentionCapableSecureSessionManager {
    var lastUnlockOutcome: SecureUnlockOutcome = SecureUnlockOutcome.UNAVAILABLE
        private set

    private val appDirs = AppDirs {
        appName = "TwoFac"
        appAuthor = "tech.arnav"
        macOS.useSpaceBetweenAuthorAndApp = false
    }

    private val store: KStore<BiometricPreferences>? by lazy {
        try {
            val dir = appDirs.getUserDataDir()
            SystemFileSystem.createDirectories(Path(dir))
            storeOf(
                file = Path(dir, "biometric_preferences.json"),
                default = BiometricPreferences(),
            )
        } catch (e: Exception) {
            null
        }
    }

    private val preferencesRepository =
        preferencesRepository ?: object : DesktopBiometricPreferencesRepository {
            override fun load(): BiometricPreferences {
                return try {
                    runBlocking { store?.get() } ?: BiometricPreferences()
                } catch (_: Exception) {
                    BiometricPreferences()
                }
            }

            override fun save(preferences: BiometricPreferences) {
                try {
                    runBlocking { store?.set(preferences) }
                } catch (_: Exception) {
                    // Device-local secure-unlock preferences are best effort.
                }
            }
        }

    private fun getPreferences(): BiometricPreferences {
        return preferencesRepository.load()
    }

    private fun updatePreferences(update: (BiometricPreferences) -> BiometricPreferences) {
        preferencesRepository.save(update(getPreferences()))
    }

    override fun isAvailable(): Boolean = isBiometricAvailable()

    override fun isBiometricAvailable(): Boolean {
        return backend.isAvailable() && backend.supportsStrongUserPresence()
    }

    override fun isBiometricEnabled(): Boolean {
        val prefs = getPreferences()
        return prefs.biometricEnabled && isBiometricAvailable()
    }

    override fun isSecureUnlockReady(): Boolean {
        val gateState = vaultUnlockCoordinator?.state?.value
        if (
            gateState?.requiresManualVerification == true ||
            (gateState != null && gateState.reason == null)
        ) {
            return false
        }
        return isBiometricEnabled() && backend.hasStoredPasskey()
    }

    override fun setBiometricEnabled(enabled: Boolean) {
        updatePreferences {
            it.copy(
                biometricEnabled = enabled,
                rememberPasskeyEnabled = enabled,
            )
        }
        if (!enabled) {
            clearPasskey()
        }
    }

    override fun isRememberPasskeyEnabled(): Boolean = isBiometricEnabled()

    override fun setRememberPasskey(enabled: Boolean) {
        setBiometricEnabled(enabled)
    }

    override fun supportsSessionRetention(): Boolean = true

    override fun getSecureUnlockRetentionPolicy(): SecureUnlockRetentionPolicy {
        return getPreferences().secureUnlockRetentionPolicy
    }

    override fun setSecureUnlockRetentionPolicy(policy: SecureUnlockRetentionPolicy) {
        updatePreferences { it.copy(secureUnlockRetentionPolicy = policy) }
        if (policy != SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION) {
            clearRetainedPasskey(sessionPasskeyCache)
        }
    }

    override suspend fun getSavedPasskey(): String? {
        return unlockWithOutcome().passkey
    }

    suspend fun unlockWithOutcome(): SecureUnlockAttempt {
        if (!isRememberPasskeyEnabled()) {
            return coordinatorAttempt(
                outcome = SecureUnlockOutcome.UNAVAILABLE,
                detail = "Secure unlock disabled",
            )
        }

        vaultUnlockCoordinator?.initialize()

        var retrievalOutcome = SecureUnlockOutcome.UNAVAILABLE
        var retrievedPasskey: String? = null
        var retrievalDetail: String? = null
        val retrieve: suspend () -> String? = retrieve@{
            val retained = readRetainedPasskey(sessionPasskeyCache)
            if (retained != null) {
                retrievalOutcome = SecureUnlockOutcome.SUCCESS
                retrievalDetail = "Retained passkey cache hit"
                retrievedPasskey = retained
                return@retrieve retained
            }

            if (!isSecureUnlockReady()) {
                return@retrieve null
            }
            try {
                backend.getSavedPasskey()?.also {
                    retrievalOutcome = SecureUnlockOutcome.SUCCESS
                    retrievedPasskey = it
                    writeRetainedPasskey(sessionPasskeyCache, it)
                }
            } catch (failure: Exception) {
                retrievalOutcome = SecureUnlockOutcome.FAILED
                retrievalDetail = failure.message ?: "Secure backend retrieval failed"
                null
            }
        }

        val result = vaultUnlockCoordinator?.attemptUnlock(
            source = VaultUnlockSource.SECURE_DEVICE,
            passkeyProvider = retrieve,
        ) ?: run {
            retrieve()
            return coordinatorlessAttempt(
                retrievalOutcome = retrievalOutcome,
                retrievedPasskey = retrievedPasskey,
                retrievalDetail = retrievalDetail,
            )
        }

        return when (result) {
            is VaultUnlockResult.Succeeded -> coordinatorAttempt(
                outcome = SecureUnlockOutcome.SUCCESS,
                passkey = retrievedPasskey,
                detail = retrievalDetail,
            )
            VaultUnlockResult.ManualVerificationRequired -> coordinatorAttempt(
                outcome = SecureUnlockOutcome.MANUAL_VERIFICATION_REQUIRED,
                detail = "Manual password verification is required",
            )
            VaultUnlockResult.Cancelled -> coordinatorAttempt(
                outcome = retrievalOutcome.takeUnless { it == SecureUnlockOutcome.UNAVAILABLE }
                    ?: SecureUnlockOutcome.CANCELLED,
                detail = retrievalDetail,
            )
            is VaultUnlockResult.Failed -> coordinatorAttempt(
                outcome = SecureUnlockOutcome.FAILED,
                detail = result.message,
            ).also { clearRetainedPasskey(sessionPasskeyCache) }
        }
    }
    private fun coordinatorlessAttempt(
        retrievalOutcome: SecureUnlockOutcome,
        retrievedPasskey: String?,
        retrievalDetail: String?,
    ): SecureUnlockAttempt = coordinatorAttempt(
        outcome = if (retrievedPasskey != null) {
            SecureUnlockOutcome.SUCCESS
        } else if (retrievalOutcome == SecureUnlockOutcome.UNAVAILABLE) {
            SecureUnlockOutcome.CANCELLED
        } else {
            retrievalOutcome
        },
        passkey = retrievedPasskey,
        detail = retrievalDetail,
    )

    private fun coordinatorAttempt(
        outcome: SecureUnlockOutcome,
        passkey: String? = null,
        detail: String? = null,
    ): SecureUnlockAttempt {
        lastUnlockOutcome = outcome
        return SecureUnlockAttempt(outcome, passkey, detail)
    }

    override fun savePasskey(passkey: String) {
        if (!isRememberPasskeyEnabled()) return
        writeRetainedPasskey(sessionPasskeyCache, passkey)
    }

    override fun clearPasskey() {
        clearRetainedPasskey(sessionPasskeyCache)
        try {
            backend.clearPasskey()
        } catch (e: Exception) {
            // ignore
        }
    }

    override suspend fun enrollPasskey(passkey: String): Boolean {
        if (!isBiometricAvailable()) return false
        return try {
            backend.enrollPasskey(passkey).also { enrolled ->
                if (enrolled) {
                    writeRetainedPasskey(sessionPasskeyCache, passkey)
                }
            }
        } catch (e: Exception) {
            false
        }
    }
}
