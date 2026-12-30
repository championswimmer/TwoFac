package tech.arnav.twofac.hub

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.crypto.Encoding
import tech.arnav.twofac.lib.hub.HubAccountsListResult
import tech.arnav.twofac.lib.hub.HubAddAccountParams
import tech.arnav.twofac.lib.hub.HubAddAccountsBatchParams
import tech.arnav.twofac.lib.hub.HubDeleteAccountParams
import tech.arnav.twofac.lib.hub.HubDisplayAccount
import tech.arnav.twofac.lib.hub.HubError
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubGetOtpsParams
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.hub.HubOtpCodes
import tech.arnav.twofac.lib.hub.HubOtpResult
import tech.arnav.twofac.lib.hub.HubPairClientParams
import tech.arnav.twofac.lib.hub.HubPairClientResult
import tech.arnav.twofac.lib.hub.HubPairingStatus
import tech.arnav.twofac.lib.hub.HubPingResult
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubStatusResult
import tech.arnav.twofac.lib.hub.HubUnlockManualParams
import tech.arnav.twofac.lib.hub.HubUpdateAccountColorParams
import tech.arnav.twofac.lib.hub.HubVaultState
import tech.arnav.twofac.lib.otp.HOTP
import tech.arnav.twofac.lib.otp.OTP
import tech.arnav.twofac.lib.otp.TOTP
import tech.arnav.twofac.lib.security.VaultUnlockSource
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.uri.OtpAuthURI
import tech.arnav.twofac.session.DesktopBiometricSessionManager
import tech.arnav.twofac.session.VaultEventBus
import tech.arnav.twofac.session.VaultOperationGate
import tech.arnav.twofac.session.VaultUnlockCoordinator
import tech.arnav.twofac.session.VaultUnlockResult
import tech.arnav.twofac.viewmodels.AccountsViewModel

class DesktopHubVaultService(
    private val twoFacLib: TwoFacLib,
    private val vaultUnlockCoordinator: VaultUnlockCoordinator,
    private val biometricSessionManager: DesktopBiometricSessionManager,
    private val accountsViewModel: AccountsViewModel,
    private val operationGate: VaultOperationGate,
    private val eventBus: VaultEventBus,
    private val clientAuthorizer: DesktopHubClientAuthorizer,
    private val desktopVersion: String,
) : DesktopHubRequestHandler {
    override suspend fun handle(request: HubRequest): HubResponse = try {
        val pairingStatus = when (val authorization = clientAuthorizer.authorize(request)) {
            is DesktopHubAuthorizationDecision.Authorized -> authorization.pairingStatus
            is DesktopHubAuthorizationDecision.Denied -> throw HubRequestFailure(
                authorization.code,
                authorization.message,
                authorization.retryable,
            )
        }
        HubResponse(
            id = request.id,
            method = request.method,
            result = dispatch(request, pairingStatus),
            clientId = request.clientId,
        )
    } catch (failure: HubRequestFailure) {
        if (request.method == HubMethod.UNLOCK_MANUAL && failure.code == HubErrorCode.HUB_LOCKED) {
            clientAuthorizer.recordManualUnlockFailure(request)
        }
        error(request, failure.code, failure.message ?: "Hub request failed", failure.retryable)
    } catch (failure: DesktopHubClientAuthorizationException) {
        error(request, failure.code, failure.message ?: "Client authorization failed", failure.retryable)
    } catch (failure: Throwable) {
        if (failure is Error) throw failure
        error(request, HubErrorCode.INTERNAL_ERROR, "Hub operation failed")
    }

    private suspend fun dispatch(
        request: HubRequest,
        pairingStatus: HubPairingStatus,
    ): JsonElement = when (request.method) {
        HubMethod.PING -> encoded(
            HubPingResult(desktopVersion = desktopVersion),
            HubPingResult.serializer(),
        )
        HubMethod.GET_STATUS -> encoded(status(pairingStatus), HubStatusResult.serializer())
        HubMethod.PAIR_CLIENT -> {
            val params = decode(request, HubPairClientParams.serializer())
            val result = clientAuthorizer.pair(request, params)
            encoded(result, HubPairClientResult.serializer())
        }
        HubMethod.UNLOCK_MANUAL -> {
            clientAuthorizer.enforceManualUnlockRateLimit(request)
            val params = decode(request, HubUnlockManualParams.serializer())
            unlockResult(
                vaultUnlockCoordinator.unlock(params.password, VaultUnlockSource.MANUAL_PASSWORD),
                pairingStatus,
            )
        }
        HubMethod.UNLOCK_BIOMETRIC -> {
            val result = biometricSessionManager.unlockWithOutcome()
            if (result.passkey != null && twoFacLib.isUnlocked()) {
                accountsViewModel.reloadAccounts()
                encoded(status(pairingStatus), HubStatusResult.serializer())
            } else {
                throw HubRequestFailure(HubErrorCode.HUB_LOCKED, result.detail ?: "Biometric unlock failed", true)
            }
        }
        HubMethod.LOCK -> {
            vaultUnlockCoordinator.lock()
            accountsViewModel.evaluateOnVaultReEntry()
            encoded(status(pairingStatus), HubStatusResult.serializer())
        }
        HubMethod.LIST_ACCOUNTS -> {
            ensureVaultAccess()
            encoded(HubAccountsListResult(listAccounts()), HubAccountsListResult.serializer())
        }
        HubMethod.GET_OTPS -> {
            val params = decode(request, HubGetOtpsParams.serializer())
            ensureVaultAccess()
            val account = twoFacLib.getAllAccountOTPs().firstOrNull {
                it.first.accountID == params.accountId
            } ?: throw HubRequestFailure(HubErrorCode.NOT_FOUND, "Account not found")
            encoded(account.toHubOtpResult(), HubOtpResult.serializer())
        }
        HubMethod.ADD_ACCOUNT -> {
            val params = decode(request, HubAddAccountParams.serializer())
            ensureVaultAccess()
            val changed = operationGate.transact {
                twoFacLib.addAccount(params.otpAuthUri, params.color)
            }
            mutationCompleted(changed, accountId = null)
        }
        HubMethod.ADD_ACCOUNTS_BATCH -> {
            val params = decode(request, HubAddAccountsBatchParams.serializer())
            if (params.accounts.isEmpty()) {
                throw HubRequestFailure(HubErrorCode.INVALID_PARAMS, "Account batch is empty")
            }
            ensureVaultAccess()
            val result = operationGate.transact {
                addAccountsIdempotently(twoFacLib, params.accounts)
            }
            if (result.addedAccountCount > 0) {
                accountsViewModel.reloadAccounts()
                eventBus.notifyAccountsChanged()
            }
            if (!result.isComplete) {
                throw HubRequestFailure(
                    HubErrorCode.STORAGE_ERROR,
                    "Account batch was not fully persisted",
                )
            }
            encoded(
                HubMutationResult(
                    changed = result.addedAccountCount > 0,
                    accountIds = result.accountIds,
                ),
                HubMutationResult.serializer(),
            )
        }
        HubMethod.UPDATE_ACCOUNT_COLOR -> {
            val params = decode(request, HubUpdateAccountColorParams.serializer())
            ensureVaultAccess()
            val changed = operationGate.transact {
                twoFacLib.updateAccountColor(params.accountId, params.color)
            }
            mutationCompleted(changed, params.accountId)
        }
        HubMethod.DELETE_ACCOUNT -> {
            val params = decode(request, HubDeleteAccountParams.serializer())
            ensureVaultAccess()
            val changed = operationGate.transact { twoFacLib.deleteAccount(params.accountId) }
            mutationCompleted(changed, params.accountId)
        }
        HubMethod.SUBSCRIBE -> JsonObject(emptyMap())
        HubMethod.VAULT_LOCKED,
        HubMethod.VAULT_UNLOCKED,
        HubMethod.ACCOUNTS_CHANGED,
        HubMethod.HUB_SHUTTING_DOWN -> throw HubRequestFailure(
            HubErrorCode.INVALID_PARAMS,
            "Event methods cannot be used as requests",
        )
    }

    private suspend fun unlockResult(
        result: VaultUnlockResult,
        pairingStatus: HubPairingStatus,
    ): JsonElement = when (result) {
        is VaultUnlockResult.Succeeded -> {
            accountsViewModel.reloadAccounts()
            encoded(status(pairingStatus), HubStatusResult.serializer())
        }
        VaultUnlockResult.ManualVerificationRequired -> throw HubRequestFailure(
            HubErrorCode.MANUAL_REAUTH_REQUIRED,
            "Manual password verification is required",
            retryable = true,
        )
        VaultUnlockResult.Cancelled -> throw HubRequestFailure(
            HubErrorCode.HUB_LOCKED,
            "Unlock was cancelled",
            retryable = true,
        )
        is VaultUnlockResult.Failed -> throw HubRequestFailure(
            HubErrorCode.HUB_LOCKED,
            result.message,
            retryable = true,
        )
    }

    private suspend fun mutationCompleted(
        changed: Boolean,
        accountId: String?,
        accountIds: List<String> = emptyList(),
    ): JsonElement {
        if (changed) {
            accountsViewModel.reloadAccounts()
            eventBus.notifyAccountsChanged()
        } else {
            throw HubRequestFailure(HubErrorCode.STORAGE_ERROR, "Vault mutation was not persisted")
        }
        return encoded(
            HubMutationResult(changed, accountId, accountIds),
            HubMutationResult.serializer(),
        )
    }

    private suspend fun listAccounts(): List<HubDisplayAccount> =
        twoFacLib.getAllAccounts().map(StoredAccount.DisplayAccount::toHub)

    internal suspend fun status(
        pairingStatus: HubPairingStatus = HubPairingStatus.NOT_APPLICABLE,
    ): HubStatusResult {
        val access = vaultUnlockCoordinator.onVaultAccess()
        val persistedAccounts = runCatching { twoFacLib.storage.getAccountList().size }.getOrDefault(0)
        val state = when {
            access.requiresManualVerification -> HubVaultState.MANUAL_REAUTH_REQUIRED
            access.isAccessAllowed && twoFacLib.isUnlocked() -> HubVaultState.UNLOCKED
            persistedAccounts == 0 -> HubVaultState.EMPTY
            else -> HubVaultState.LOCKED
        }
        return HubStatusResult(
            desktopVersion = desktopVersion,
            vaultState = state,
            secureUnlockAvailable = biometricSessionManager.isSecureUnlockReady(),
            pairingStatus = pairingStatus,
        )
    }

    private fun ensureVaultAccess() {
        val access = vaultUnlockCoordinator.onVaultAccess()
        if (!access.isAccessAllowed || !twoFacLib.isUnlocked()) {
            throw HubRequestFailure(
                if (access.requiresManualVerification) {
                    HubErrorCode.MANUAL_REAUTH_REQUIRED
                } else {
                    HubErrorCode.HUB_LOCKED
                },
                if (access.requiresManualVerification) {
                    "Manual password verification is required"
                } else {
                    "Vault is locked"
                },
                retryable = true,
            )
        }
    }

    private fun error(
        request: HubRequest,
        code: HubErrorCode,
        message: String,
        retryable: Boolean = false,
    ): HubResponse = HubResponse(
        id = request.id,
        method = request.method,
        error = HubError(code = code, message = message, retryable = retryable),
        clientId = request.clientId,
    )

    private fun <T> encoded(value: T, serializer: KSerializer<T>): JsonElement =
        HubProtocolCodec.encodePayload(value, serializer)

    private fun <T> decode(request: HubRequest, serializer: KSerializer<T>): T = try {
        HubProtocolCodec.decodePayload(
            requireNotNull(request.params) { "Missing request parameters" },
            serializer,
        )
    } catch (failure: Throwable) {
        if (failure is Error) throw failure
        throw HubRequestFailure(HubErrorCode.INVALID_PARAMS, "Invalid request parameters")
    }
}

internal data class DesktopHubBatchResult(
    val isComplete: Boolean,
    val addedAccountCount: Int,
    val accountIds: List<String>,
)

internal suspend fun addAccountsIdempotently(
    twoFacLib: TwoFacLib,
    accounts: List<HubAddAccountParams>,
): DesktopHubBatchResult {
    val parsedAccounts = try {
        accounts.map { it to OtpAuthURI.parse(it.otpAuthUri).desktopHubIdentity() }
    } catch (_: IllegalArgumentException) {
        return DesktopHubBatchResult(false, 0, emptyList())
    }

    val existingIdsByIdentity = mutableMapOf<DesktopHubOtpIdentity, String>()
    try {
        twoFacLib.getAllAccounts().forEach { account ->
            val uri = twoFacLib.getDecryptedUriForAccount(account.accountID)
                ?: return DesktopHubBatchResult(false, 0, emptyList())
            existingIdsByIdentity.putIfAbsent(
                OtpAuthURI.parse(uri).desktopHubIdentity(),
                account.accountID,
            )
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Throwable) {
        if (failure is Error) throw failure
        return DesktopHubBatchResult(false, 0, emptyList())
    }

    val accountIds = mutableListOf<String>()
    var addedAccountCount = 0
    parsedAccounts.forEach { (params, identity) ->
        existingIdsByIdentity[identity]?.let {
            accountIds += it
            return@forEach
        }

        val persisted = try {
            twoFacLib.addAccount(params.otpAuthUri, params.color)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            return DesktopHubBatchResult(false, addedAccountCount, emptyList())
        }
        if (!persisted) {
            return DesktopHubBatchResult(false, addedAccountCount, emptyList())
        }
        addedAccountCount++

        val addedAccount = try {
            twoFacLib.getAllAccounts().firstOrNull { account ->
                twoFacLib.getDecryptedUriForAccount(account.accountID)
                    ?.let { OtpAuthURI.parse(it).desktopHubIdentity() == identity } == true
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            return DesktopHubBatchResult(false, addedAccountCount, emptyList())
        } ?: return DesktopHubBatchResult(false, addedAccountCount, emptyList())

        existingIdsByIdentity[identity] = addedAccount.accountID
        accountIds += addedAccount.accountID
    }
    return DesktopHubBatchResult(true, addedAccountCount, accountIds)
}

private enum class DesktopHubOtpKind { TOTP, HOTP }

private data class DesktopHubOtpIdentity(
    val kind: DesktopHubOtpKind,
    val algorithm: String,
    val digits: Int,
    val seedBytes: List<Byte>,
    val period: Long?,
    val counter: Long?,
)

private fun OTP.desktopHubIdentity(): DesktopHubOtpIdentity = when (this) {
    is TOTP -> DesktopHubOtpIdentity(
        kind = DesktopHubOtpKind.TOTP,
        algorithm = algorithm.name,
        digits = digits,
        seedBytes = Encoding.decodeBase32(secret).toList(),
        period = timeInterval,
        counter = null,
    )
    is HOTP -> DesktopHubOtpIdentity(
        kind = DesktopHubOtpKind.HOTP,
        algorithm = algorithm.name,
        digits = digits,
        seedBytes = Encoding.decodeBase32(secret).toList(),
        period = null,
        counter = initialCounter,
    )
    else -> error("Unsupported OTP type: ${this::class.simpleName}")
}

private class HubRequestFailure(
    val code: HubErrorCode,
    message: String,
    val retryable: Boolean = false,
) : IllegalStateException(message)

private fun StoredAccount.DisplayAccount.toHub() = HubDisplayAccount(
    accountId = accountID,
    accountLabel = accountLabel,
    nextCodeAt = nextCodeAt,
    issuer = issuer,
    color = color,
)

private fun Pair<StoredAccount.DisplayAccount, tech.arnav.twofac.lib.otp.OtpCodes>.toHubOtpResult() =
    HubOtpResult(
        account = first.toHub(),
        codes = HubOtpCodes(currentOTP = second.currentOTP, nextOTP = second.nextOTP),
        nextCodeAt = first.nextCodeAt,
    )
