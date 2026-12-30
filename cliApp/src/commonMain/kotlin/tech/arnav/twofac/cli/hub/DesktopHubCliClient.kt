package tech.arnav.twofac.cli.hub

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.AtomicInt
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import tech.arnav.twofac.host.HubCliConnection
import tech.arnav.twofac.lib.hub.HubAccountsListResult
import tech.arnav.twofac.lib.hub.HubAddAccountParams
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubDeleteAccountParams
import tech.arnav.twofac.lib.hub.HubError
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubFrameDecoder
import tech.arnav.twofac.lib.hub.HubMessageType
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.hub.HubOtpCodes
import tech.arnav.twofac.lib.hub.HubOtpResult
import tech.arnav.twofac.lib.hub.HubPingResult
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubStatusResult
import tech.arnav.twofac.lib.hub.HubSubscribeParams
import tech.arnav.twofac.lib.hub.HubUnlockManualParams
import tech.arnav.twofac.lib.hub.HubUpdateAccountColorParams
import tech.arnav.twofac.lib.hub.HubVaultState
import tech.arnav.twofac.lib.hub.HubGetOtpsParams
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag

/** Thin client over the already trust-checked native Hub connection. */
@OptIn(ExperimentalAtomicApi::class)
class DesktopHubCliClient internal constructor(
    private val connection: HubCliConnection,
    private val rpcTimeoutMillis: Long = DEFAULT_RPC_TIMEOUT_MILLIS,
) : CliVaultClient {
    override val desktop: Boolean = true
    private val eventChannel = Channel<HubMethod>(EVENT_BUFFER_CAPACITY)
    override val events: ReceiveChannel<HubMethod> = eventChannel

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requestId = AtomicInt(0)
    private val pending = mutableMapOf<String, CompletableDeferred<HubResponse>>()
    private val pendingMutex = Mutex()
    private val writeMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private var reader: Job? = null

    /** Starts the live reader before registering bounded event subscriptions. */
    internal suspend fun start() {
        check(!closed.load()) { "Desktop Hub client is closed" }
        reader = scope.launch(Dispatchers.IO) { readLoop() }
        decodeResult(rpc(HubMethod.PING), HubPingResult.serializer())
        rpc(
            method = HubMethod.SUBSCRIBE,
            params = encodePayload(
                HubSubscribeParams(
                    listOf(
                        HubMethod.VAULT_LOCKED,
                        HubMethod.VAULT_UNLOCKED,
                        HubMethod.ACCOUNTS_CHANGED,
                        HubMethod.HUB_SHUTTING_DOWN,
                    ),
                ),
                HubSubscribeParams.serializer(),
            ),
        )
    }

    override suspend fun unlock(passkey: String?, prompt: () -> String?) {
        val status = status()
        if (status.vaultState == HubVaultState.UNLOCKED) return

        if (passkey != null) {
            manualUnlock(passkey)
            return
        }
        if (status.vaultState != HubVaultState.MANUAL_REAUTH_REQUIRED && status.secureUnlockAvailable) {
            try {
                val unlocked = rpc(HubMethod.UNLOCK_BIOMETRIC).let {
                    decodeResult(it, HubStatusResult.serializer()).vaultState == HubVaultState.UNLOCKED
                }
                if (unlocked) return
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: CliVaultException) {
                if (failure.hubCode != HubErrorCode.HUB_LOCKED &&
                    failure.hubCode != HubErrorCode.MANUAL_REAUTH_REQUIRED
                ) {
                    throw failure
                }
                // Only a biometric cancellation/policy rejection can fall back to manual input.
            }
        }

        val supplied = prompt()
        if (supplied.isNullOrBlank()) throw CliVaultException("Vault password is required")
        manualUnlock(supplied)
    }

    override suspend fun lock() {
        rpc(HubMethod.LOCK)
    }

    override suspend fun getAllAccountOTPs(): List<Pair<StoredAccount.DisplayAccount, OtpCodes>> {
        val accounts = decodeResult(
            rpc(HubMethod.LIST_ACCOUNTS),
            HubAccountsListResult.serializer(),
        ).accounts
        return accounts.map { account ->
            val result = decodeResult(
                rpc(
                    HubMethod.GET_OTPS,
                    encodePayload(HubGetOtpsParams(account.accountId), HubGetOtpsParams.serializer()),
                ),
                HubOtpResult.serializer(),
            )
            StoredAccount.DisplayAccount(
                accountID = result.account.accountId,
                accountLabel = result.account.accountLabel,
                nextCodeAt = result.nextCodeAt,
                issuer = result.account.issuer,
                color = result.account.color,
            ) to OtpCodes(result.codes.currentOTP, result.codes.nextOTP)
        }
    }

    override suspend fun addAccount(uri: String): Boolean = mutation(
        HubMethod.ADD_ACCOUNT,
        encodePayload(HubAddAccountParams(uri), HubAddAccountParams.serializer()),
    )

    override suspend fun deleteAccount(accountId: String): Boolean = mutation(
        HubMethod.DELETE_ACCOUNT,
        encodePayload(HubDeleteAccountParams(accountId), HubDeleteAccountParams.serializer()),
    )

    override suspend fun updateAccountColor(accountId: String, color: AccountColorTag?): Boolean = mutation(
        HubMethod.UPDATE_ACCOUNT_COLOR,
        encodePayload(HubUpdateAccountColorParams(accountId, color), HubUpdateAccountColorParams.serializer()),
    )

    private suspend fun status(): HubStatusResult = decodeResult(
        rpc(HubMethod.GET_STATUS),
        HubStatusResult.serializer(),
    )

    private suspend fun manualUnlock(passkey: String) {
        if (passkey.isBlank()) throw CliVaultException("Vault password is required")
        val result = decodeResult(
            rpc(
                HubMethod.UNLOCK_MANUAL,
                encodePayload(HubUnlockManualParams(passkey), HubUnlockManualParams.serializer()),
            ),
            HubStatusResult.serializer(),
        )
        if (result.vaultState != HubVaultState.UNLOCKED) {
            throw CliVaultException("Unable to unlock the Desktop vault")
        }
    }

    private suspend fun mutation(method: HubMethod, params: JsonElement): Boolean =
        decodeResult(rpc(method, params), HubMutationResult.serializer()).changed

    private suspend fun rpc(method: HubMethod, params: JsonElement? = null): HubResponse {
        if (closed.load()) throw CliVaultException("Desktop Hub disconnected")
        val id = "cli-${requestId.addAndFetch(1)}"
        val response = CompletableDeferred<HubResponse>()
        pendingMutex.withLock {
            if (pending.size >= MAX_PENDING_RPCS) {
                throw CliVaultException("Desktop Hub request limit reached")
            }
            pending[id] = response
        }
        val request = HubRequest(
            id = id,
            method = method,
            params = params,
            clientId = STABLE_CLI_ID,
            clientType = HubClientType.CLI,
        )
        try {
            val payload = HubProtocolCodec.encodeRequest(request)
            val sent = writeMutex.withLock {
                withContext(Dispatchers.IO) { connection.write(HubFrameCodec.encode(payload)) }
            }
            if (!sent) throw CliVaultException("Desktop Hub disconnected")
            val result = withTimeout(rpcTimeoutMillis) { response.await() }
            if (result.id != id || result.method != method) {
                throw CliVaultException("Desktop Hub returned an invalid response")
            }
            result.error?.let { throw sanitized(it) }
            return result
        } catch (failure: TimeoutCancellationException) {
            throw CliVaultException("Desktop Hub request timed out")
        } finally {
            pendingMutex.withLock { pending.remove(id) }
        }
    }

    private suspend fun readLoop() {
        val decoder = HubFrameDecoder()
        try {
            while (!closed.load()) {
                val bytes = withContext(Dispatchers.IO) { connection.read() } ?: break
                for (payload in decoder.append(bytes)) dispatch(payload)
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Throwable) {
            // Treat malformed or failed IPC as a disconnect; never relay peer details.
        } finally {
            disconnect()
        }
    }

    private suspend fun dispatch(payload: ByteArray) {
        when (HubProtocolCodec.decodeType(payload)) {
            HubMessageType.RESPONSE -> {
                val response = HubProtocolCodec.decodeResponse(payload)
                pendingMutex.withLock { pending[response.id] }?.complete(response)
            }
            HubMessageType.EVENT -> {
                val event = HubProtocolCodec.decodeEvent(payload)
                if (event.clientId == null || event.clientId == STABLE_CLI_ID) {
                    eventChannel.trySend(event.method)
                }
            }
            HubMessageType.REQUEST -> throw CliVaultException("Desktop Hub sent an invalid request")
        }
    }

    private suspend fun <T> decodeResult(response: HubResponse, serializer: KSerializer<T>): T {
        val result = response.result ?: throw CliVaultException("Desktop Hub response is empty")
        return try {
            HubProtocolCodec.decodePayload(result, serializer)
        } catch (_: Throwable) {
            throw CliVaultException("Desktop Hub response is invalid")
        }
    }

    private fun <T> encodePayload(value: T, serializer: KSerializer<T>): JsonElement =
        HubProtocolCodec.encodePayload(value, serializer)

    private fun sanitized(error: HubError): CliVaultException = when (error.code) {
        HubErrorCode.HUB_LOCKED -> CliVaultException("Desktop vault is locked", error.code)
        HubErrorCode.MANUAL_REAUTH_REQUIRED ->
            CliVaultException("Manual password verification is required", error.code)
        HubErrorCode.UNAUTHORIZED_CLIENT,
        HubErrorCode.PAIRING_REQUIRED -> CliVaultException("Desktop Hub authorization failed", error.code)
        HubErrorCode.PROTOCOL_MISMATCH ->
            CliVaultException("Desktop Hub protocol is incompatible", error.code)
        HubErrorCode.INVALID_PARAMS -> CliVaultException("Desktop Hub rejected the request", error.code)
        HubErrorCode.NOT_FOUND -> CliVaultException("Desktop Hub item was not found", error.code)
        HubErrorCode.STORAGE_ERROR ->
            CliVaultException("Desktop vault storage operation failed", error.code)
        HubErrorCode.INTERNAL_ERROR -> CliVaultException("Desktop Hub operation failed", error.code)
    }

    private suspend fun disconnect() {
        if (closed.compareAndSet(expectedValue = false, newValue = true)) {
            val waiters = pendingMutex.withLock { pending.values.toList().also { pending.clear() } }
            waiters.forEach { it.completeExceptionally(CliVaultException("Desktop Hub disconnected")) }
            eventChannel.trySend(HubMethod.VAULT_LOCKED)
            eventChannel.trySend(HubMethod.HUB_SHUTTING_DOWN)
            connection.close()
            eventChannel.close()
            scope.cancel()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(expectedValue = false, newValue = true)) return
        val waiters = pending.values.toList()
        pending.clear()
        waiters.forEach { it.completeExceptionally(CliVaultException("Desktop Hub disconnected")) }
        eventChannel.trySend(HubMethod.VAULT_LOCKED)
        eventChannel.trySend(HubMethod.HUB_SHUTTING_DOWN)
        connection.close()
        eventChannel.close()
        reader?.cancel()
        scope.cancel()
    }

    companion object {
        const val STABLE_CLI_ID = "twofac-cli"
        private const val MAX_PENDING_RPCS = 8
        private const val EVENT_BUFFER_CAPACITY = 32
        private const val DEFAULT_RPC_TIMEOUT_MILLIS = 10_000L
    }
}
