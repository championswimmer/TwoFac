package tech.arnav.twofac.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tech.arnav.twofac.companion.CompanionSyncCoordinator
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.importer.BulkImportResult
import tech.arnav.twofac.lib.security.VaultUnlockSource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.add_account_migration_failed
import twofac.composeapp.generated.resources.add_account_migration_refresh_failed
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.qr.CameraQRCodeReader
import tech.arnav.twofac.qr.ClipboardQRCodeReader
import tech.arnav.twofac.session.SecureSessionManager
import tech.arnav.twofac.session.SessionManager
import tech.arnav.twofac.session.VaultEventBus
import tech.arnav.twofac.session.VaultOperationGate
import tech.arnav.twofac.session.VaultUnlockCoordinator
import tech.arnav.twofac.session.VaultUnlockGateState
import tech.arnav.twofac.session.VaultUnlockResult
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class AccountsViewModel(
    private val twoFacLib: TwoFacLib,
    private val vaultUnlockCoordinator: VaultUnlockCoordinator = VaultUnlockCoordinator(twoFacLib),
    private val companionSyncCoordinator: CompanionSyncCoordinator? = null,
    private val sessionManager: SessionManager? = null,
    val cameraQRCodeReader: CameraQRCodeReader? = null,
    val clipboardQRCodeReader: ClipboardQRCodeReader? = null,
    private val vaultOperationGate: VaultOperationGate = VaultOperationGate(),
    private val vaultEventBus: VaultEventBus = VaultEventBus(),
) : ViewModel() {


    private val _accounts = MutableStateFlow<List<StoredAccount.DisplayAccount>>(emptyList())
    val accounts: StateFlow<List<StoredAccount.DisplayAccount>> = _accounts.asStateFlow()

    private val _accountOtps = MutableStateFlow<List<Pair<StoredAccount.DisplayAccount, OtpCodes>>>(emptyList())
    val accountOtps: StateFlow<List<Pair<StoredAccount.DisplayAccount, OtpCodes>>> = _accountOtps.asStateFlow()
    val vaultState: StateFlow<VaultUnlockGateState> = vaultUnlockCoordinator.state

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val twoFacLibUnlocked: Boolean
        get() = vaultUnlockCoordinator.state.value.isAccessAllowed && twoFacLib.isUnlocked()

    /** Return a passkey previously persisted by the session manager, or null. */
    suspend fun getSavedPasskey(): String? {
        val access = vaultUnlockCoordinator.onLifecycleAccess()
        if (!access.permitsNonManualUnlock) return null
        val saved = sessionManager?.getSavedPasskeyForUnlock() ?: return null
        savedPasskeySource = saved.source
        return saved.passkey
    }

    fun loadAccountsWithSavedPasskey(passkey: String) {
        loadAccountsWithOtps(passkey, savedPasskeySource)
    }

    /** Clear any saved passkey from the session manager. */
    fun clearSavedPasskey() { sessionManager?.clearPasskey() }

    fun onVaultStorageReset() {
        vaultUnlockCoordinator.lock()
        clearSensitiveState()
        sessionManager?.clearPasskey()
    }

    /** Whether secure unlock can be attempted immediately without manual passkey entry. */
    fun isSecureUnlockReady(): Boolean =
        (sessionManager as? SecureSessionManager)?.isSecureUnlockReady() ?: false

    private var otpAutoRefreshJob: Job? = null
    private var savedPasskeySource = VaultUnlockSource.SECURE_DEVICE

    init {
        viewModelScope.launch {
            vaultUnlockCoordinator.state.collect {
                if (!it.isAccessAllowed) clearSensitiveState()
            }
        }
        viewModelScope.launch {
            vaultUnlockCoordinator.initialize()
            loadAccounts()
        }
        startOtpAutoRefreshLoop()
    }

    fun loadAccounts() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                if (!ensureVaultAccess()) return@launch
                val accountList = twoFacLib.getAllAccounts()
                _accounts.value = accountList
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to load accounts"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun loadAccountsWithOtps(
        passkey: String?,
        fromAutoUnlock: Boolean = false,
    ) = loadAccountsWithOtps(
        passkey = passkey,
        source = if (fromAutoUnlock) {
            VaultUnlockSource.SECURE_DEVICE
        } else {
            VaultUnlockSource.MANUAL_PASSWORD
        },
    )

    fun loadAccountsWithOtps(
        passkey: String?,
        source: VaultUnlockSource,
    ) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            val shouldVerifySuppliedPassword =
                source == VaultUnlockSource.MANUAL_PASSWORD && !passkey.isNullOrBlank()
            if (!twoFacLibUnlocked || shouldVerifySuppliedPassword) {
                if (passkey.isNullOrBlank()) {
                    _error.value = "Passkey is required to load accounts with OTPs"
                    _isLoading.value = false
                    return@launch
                } else {
                    if (!unlockVault(passkey, source)) {
                        _isLoading.value = false
                        return@launch
                    }
                }
            }

            try {
                if (!ensureVaultAccess()) return@launch
                val accountOtpList = twoFacLib.getAllAccountOTPs()
                _accountOtps.value = accountOtpList
                _accounts.value = accountOtpList.map { it.first }
                companionSyncCoordinator?.onAccountsUnlocked()

                // Persist the passkey for session auto-unlock (if the user opted in)
                if (passkey != null && source == VaultUnlockSource.MANUAL_PASSWORD) {
                    sessionManager?.savePasskey(passkey)
                    sessionManagerForPostUnlockEnrollment(
                        sessionManager,
                        fromAutoUnlock = false,
                    )
                        ?.enrollPasskey(passkey)
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to load accounts with OTPs"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun addAccount(uri: String, passkey: String?, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                val access = vaultUnlockCoordinator.onVaultAccess()
                if (!twoFacLibUnlocked) {
                    if (passkey.isNullOrBlank()) {
                        _error.value = "Passkey is required to add an account while vault is locked"
                        onComplete(false)
                        return@launch
                    }
                    if (!unlockVault(passkey, VaultUnlockSource.MANUAL_PASSWORD)) {
                        onComplete(false)
                        return@launch
                    }
                } else if (!access.isAccessAllowed) {
                    _error.value = vaultAccessError(access)
                    onComplete(false)
                    return@launch
                }
                val success = vaultOperationGate.transact { twoFacLib.addAccount(uri) }
                if (success) {
                    vaultEventBus.notifyAccountsChanged()
                    companionSyncCoordinator?.onAccountsChanged()
                    val accountOtpList = twoFacLib.getAllAccountOTPs()
                    _accountOtps.value = accountOtpList
                    _accounts.value = accountOtpList.map { it.first }
                    onComplete(true)
                } else {
                    _error.value = "Failed to add account"
                    onComplete(false)
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to add account"
                onComplete(false)
            } finally {
                _isLoading.value = false
            }
        }
    }

    private var bulkImportJob: Job? = null

    /** Error reporting must never depend on resource loading succeeding (onComplete must always fire). */
    private suspend fun messageOrFallback(resource: StringResource, fallback: String): String =
        try {
            getString(resource)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            fallback
        }

    fun importAccounts(
        uris: List<String>,
        passkey: String?,
        onComplete: (BulkImportResult?) -> Unit,
    ) {
        if (bulkImportJob?.isActive == true) return
        bulkImportJob = viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            try {
                val access = vaultUnlockCoordinator.onVaultAccess()
                if (!twoFacLibUnlocked) {
                    require(!passkey.isNullOrBlank())
                    if (!unlockVault(passkey, VaultUnlockSource.MANUAL_PASSWORD)) {
                        onComplete(null)
                        return@launch
                    }
                } else if (!access.isAccessAllowed) {
                    error(vaultAccessError(access))
                }
                val result = vaultOperationGate.transact { twoFacLib.addAccounts(uris) }
                if (result.importedIndices.isNotEmpty()) vaultEventBus.notifyAccountsChanged()
                // Refresh even after partial persistence. A sync/refresh failure must not
                // turn already-saved records into retry candidates.
                try {
                    val accountsWithOtps = twoFacLib.getAllAccountOTPs()
                    _accountOtps.value = accountsWithOtps
                    _accounts.value = accountsWithOtps.map { it.first }
                    if (result.importedIndices.isNotEmpty()) companionSyncCoordinator?.onAccountsChanged()
                } catch (e: CancellationException) {
                    throw e
                } catch (failure: Throwable) {
                    if (failure is Error) throw failure
                    _error.value = messageOrFallback(Res.string.add_account_migration_refresh_failed, "Imported, but the account list could not be refreshed")
                }
                onComplete(result)
            } catch (e: CancellationException) {
                throw e
            } catch (failure: Throwable) {
                if (failure is Error) throw failure
                _error.value = messageOrFallback(Res.string.add_account_migration_failed, "Unable to import accounts")
                onComplete(null)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun updateAccountColor(accountId: String, color: AccountColorTag?, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                if (!ensureVaultAccess()) {
                    onComplete(false)
                    return@launch
                }

                val success = vaultOperationGate.transact {
                    twoFacLib.updateAccountColor(accountId, color)
                }
                if (success) {
                    vaultEventBus.notifyAccountsChanged()
                    val accountOtpList = twoFacLib.getAllAccountOTPs()
                    _accountOtps.value = accountOtpList
                    _accounts.value = accountOtpList.map { it.first }
                    companionSyncCoordinator?.onAccountsChanged()
                    onComplete(true)
                } else {
                    _error.value = "Failed to update account color"
                    onComplete(false)
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to update account color"
                onComplete(false)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun deleteAccount(accountId: String, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                if (!ensureVaultAccess()) {
                    onComplete(false)
                    return@launch
                }

                val success = vaultOperationGate.transact { twoFacLib.deleteAccount(accountId) }
                if (success) {
                    vaultEventBus.notifyAccountsChanged()
                    val accountOtpList = twoFacLib.getAllAccountOTPs()
                    _accountOtps.value = accountOtpList
                    _accounts.value = accountOtpList.map { it.first }
                    companionSyncCoordinator?.onAccountsChanged()
                    onComplete(true)
                } else {
                    _error.value = "Failed to delete account"
                    onComplete(false)
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to delete account"
                onComplete(false)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun getOtpForAccount(accountId: String): OtpCodes? {
        if (!ensureVaultAccess()) return null
        return _accountOtps.value.find { it.first.accountID == accountId }?.second
    }

    suspend fun getFreshOtpForAccount(accountId: String): OtpCodes? {
        if (!ensureVaultAccess()) return null

        return try {
            val accountOtpList = twoFacLib.getAllAccountOTPs()
            _accountOtps.value = accountOtpList
            _accounts.value = accountOtpList.map { it.first }
            accountOtpList.find { it.first.accountID == accountId }?.second
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to generate OTP"
            null
        }
    }

    /**
     * Returns the decrypted `otpauth://` URI for a single account, or `null`
     * if the vault is locked or the account does not exist.
     *
     * This exposes the raw secret and should only be surfaced behind an
     * auth-gated UI (e.g. the Export-as-QR screen).
     */
    suspend fun getDecryptedUriForAccount(accountId: String): String? {
        if (!ensureVaultAccess()) return null
        return try {
            twoFacLib.getDecryptedUriForAccount(accountId)
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to read account URI"
            null
        }
    }

    /** Re-read accounts (and OTPs if unlocked) from TwoFacLib after external mutations. */
    fun reloadAccounts() {
        viewModelScope.launch {
            try {
                if (!ensureVaultAccess()) return@launch
                val accountList = twoFacLib.getAllAccounts()
                _accounts.value = accountList
                val accountOtpList = twoFacLib.getAllAccountOTPs()
                _accountOtps.value = accountOtpList
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to reload accounts"
            }
        }
    }

    fun refreshOtps() {
        viewModelScope.launch {
            refreshOtpsInternal()
        }
    }

    @OptIn(ExperimentalTime::class)
    private fun startOtpAutoRefreshLoop() {
        if (otpAutoRefreshJob?.isActive == true) return

        otpAutoRefreshJob = viewModelScope.launch {
            while (isActive) {
                if (!vaultUnlockCoordinator.onVaultAccess().isAccessAllowed ||
                    _accounts.value.isEmpty()
                ) {
                    delay(1000)
                    continue
                }

                if (_accountOtps.value.isEmpty()) {
                    refreshOtpsInternal()
                    delay(1000)
                    continue
                }

                val nowEpochSeconds = Clock.System.now().epochSeconds
                val nextTotpCodeAt = _accountOtps.value
                    .asSequence()
                    .map { it.first.nextCodeAt }
                    .filter { it > 0L }
                    .minOrNull()

                if (nextTotpCodeAt != null) {
                    val timeToNext = nextTotpCodeAt - nowEpochSeconds
                    if (timeToNext <= 0 || (timeToNext <= 10 && _accountOtps.value.any { it.second.nextOTP == null })) {
                        refreshOtpsInternal()
                    }
                }

                delay(1000)
            }
        }
    }

    private suspend fun refreshOtpsInternal() {
        try {
            if (!ensureVaultAccess()) return
            val accountOtpList = twoFacLib.getAllAccountOTPs()
            _accountOtps.value = accountOtpList
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to refresh OTPs"
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun evaluateOnApplicationStart() {
        viewModelScope.launch {
            clearIfLocked(vaultUnlockCoordinator.initialize())
        }
    }

    fun evaluateOnApplicationForeground() {
        viewModelScope.launch {
            clearIfLocked(vaultUnlockCoordinator.onApplicationForeground())
        }
    }

    fun evaluateOnVaultReEntry() {
        viewModelScope.launch {
            clearIfLocked(vaultUnlockCoordinator.onVaultReEntry())
        }
    }

    private fun ensureVaultAccess(): Boolean {
        val state = vaultUnlockCoordinator.onVaultAccess()
        if (state.isAccessAllowed) return true
        clearSensitiveState()
        _error.value = vaultAccessError(state)
        return false
    }

    private fun vaultAccessError(state: VaultUnlockGateState): String =
        if (state.requiresManualVerification) {
            "Manual password verification is required to unlock the vault"
        } else {
            "Accounts are not loaded. Please unlock accounts first"
        }

    private suspend fun unlockVault(
        passkey: String,
        source: VaultUnlockSource,
    ): Boolean {
        return when (val result = vaultUnlockCoordinator.unlock(passkey, source)) {
            is VaultUnlockResult.Succeeded -> true
            VaultUnlockResult.ManualVerificationRequired -> {
                clearSensitiveState()
                _error.value = "Manual password verification is required to unlock the vault"
                false
            }
            VaultUnlockResult.Cancelled -> {
                _error.value = "Unlock was cancelled"
                false
            }
            is VaultUnlockResult.Failed -> {
                clearSensitiveState()
                _error.value = result.message
                false
            }
        }
    }

    private fun clearSensitiveState() {
        _accounts.value = emptyList()
        _accountOtps.value = emptyList()
    }

    private fun clearIfLocked(state: VaultUnlockGateState) {
        if (!state.isAccessAllowed) clearSensitiveState()
    }
}

internal fun sessionManagerForPostUnlockEnrollment(
    sessionManager: SessionManager?,
    fromAutoUnlock: Boolean,
): SecureSessionManager? {
    if (fromAutoUnlock) return null
    val secureSessionManager = sessionManager as? SecureSessionManager ?: return null
    return secureSessionManager.takeIf {
        it.isSecureUnlockEnabled() && it.isSecureUnlockAvailable() && !it.isSecureUnlockReady()
    }
}
