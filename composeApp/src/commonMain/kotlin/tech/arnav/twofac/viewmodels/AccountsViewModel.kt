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
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class AccountsViewModel(
    private val twoFacLib: TwoFacLib,
    private val companionSyncCoordinator: CompanionSyncCoordinator? = null,
    private val sessionManager: SessionManager? = null,
    val cameraQRCodeReader: CameraQRCodeReader? = null,
    val clipboardQRCodeReader: ClipboardQRCodeReader? = null,
) : ViewModel() {


    private val _accounts = MutableStateFlow<List<StoredAccount.DisplayAccount>>(emptyList())
    val accounts: StateFlow<List<StoredAccount.DisplayAccount>> = _accounts.asStateFlow()

    private val _accountOtps = MutableStateFlow<List<Pair<StoredAccount.DisplayAccount, OtpCodes>>>(emptyList())
    val accountOtps: StateFlow<List<Pair<StoredAccount.DisplayAccount, OtpCodes>>> = _accountOtps.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val twoFacLibUnlocked: Boolean get() = twoFacLib.isUnlocked()

    /** Return a passkey previously persisted by the session manager, or null. */
    suspend fun getSavedPasskey(): String? = sessionManager?.getSavedPasskey()

    /** Clear any saved passkey from the session manager. */
    fun clearSavedPasskey() { sessionManager?.clearPasskey() }

    /** Whether secure unlock can be attempted immediately without manual passkey entry. */
    fun isSecureUnlockReady(): Boolean =
        (sessionManager as? SecureSessionManager)?.isSecureUnlockReady() ?: false

    private var otpAutoRefreshJob: Job? = null

    init {
        loadAccounts()
        startOtpAutoRefreshLoop()
    }

    fun loadAccounts() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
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
    ) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            if (!twoFacLibUnlocked) {
                if (passkey.isNullOrBlank()) {
                    _error.value = "Passkey is required to load accounts with OTPs"
                    _isLoading.value = false
                    return@launch
                } else {
                    try {
                        twoFacLib.unlock(passkey)
                    } catch (e: Exception) {
                        _error.value = e.message ?: "Failed to unlock with passkey"
                        _isLoading.value = false
                        return@launch
                    }
                }
            }

            try {
                val accountOtpList = twoFacLib.getAllAccountOTPs()
                _accountOtps.value = accountOtpList
                _accounts.value = accountOtpList.map { it.first }
                companionSyncCoordinator?.onAccountsUnlocked()

                // Persist the passkey for session auto-unlock (if the user opted in)
                if (passkey != null) {
                    sessionManager?.savePasskey(passkey)
                    sessionManagerForPostUnlockEnrollment(sessionManager, fromAutoUnlock)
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
                if (!twoFacLibUnlocked) {
                    if (passkey.isNullOrBlank()) {
                        _error.value = "Passkey is required to add an account while vault is locked"
                        onComplete(false)
                        return@launch
                    }
                    twoFacLib.unlock(passkey)
                }
                val success = twoFacLib.addAccount(uri)
                if (success) {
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
                if (!twoFacLibUnlocked) {
                    require(!passkey.isNullOrBlank())
                    twoFacLib.unlock(passkey)
                }
                val result = twoFacLib.addAccounts(uris)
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
                if (!twoFacLibUnlocked) {
                    _error.value = "Passkey is required to update an account color while vault is locked"
                    onComplete(false)
                    return@launch
                }

                val success = twoFacLib.updateAccountColor(accountId, color)
                if (success) {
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
                if (!twoFacLibUnlocked) {
                    _error.value = "Passkey is required to delete an account while vault is locked"
                    onComplete(false)
                    return@launch
                }

                val success = twoFacLib.deleteAccount(accountId)
                if (success) {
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
        if (!twoFacLibUnlocked) {
            _error.value = "Accounts are not loaded. Please unlock accounts first"
            return null
        }
        return _accountOtps.value.find { it.first.accountID == accountId }?.second
    }

    suspend fun getFreshOtpForAccount(accountId: String): OtpCodes? {
        if (!twoFacLibUnlocked) {
            _error.value = "Accounts are not loaded. Please unlock accounts first"
            return null
        }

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
        if (!twoFacLibUnlocked) {
            _error.value = "Accounts are not loaded. Please unlock accounts first"
            return null
        }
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
                val accountList = twoFacLib.getAllAccounts()
                _accounts.value = accountList
                if (twoFacLibUnlocked) {
                    val accountOtpList = twoFacLib.getAllAccountOTPs()
                    _accountOtps.value = accountOtpList
                }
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
                if (!twoFacLibUnlocked || _accounts.value.isEmpty()) {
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
            val accountOtpList = twoFacLib.getAllAccountOTPs()
            _accountOtps.value = accountOtpList
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to refresh OTPs"
        }
    }

    fun clearError() {
        _error.value = null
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
