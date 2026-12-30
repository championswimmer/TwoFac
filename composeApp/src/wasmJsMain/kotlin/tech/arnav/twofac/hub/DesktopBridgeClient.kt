package tech.arnav.twofac.hub

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.arnav.twofac.lib.hub.HubAccountsListResult
import tech.arnav.twofac.lib.hub.HubAddAccountParams
import tech.arnav.twofac.lib.hub.HubAddAccountsBatchParams
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubDeleteAccountParams
import tech.arnav.twofac.lib.hub.HubError
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubEvent
import tech.arnav.twofac.lib.hub.HubGetOtpsParams
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.hub.HubOtpResult
import tech.arnav.twofac.lib.hub.HubPairClientParams
import tech.arnav.twofac.lib.hub.HubPairingStatus
import tech.arnav.twofac.lib.hub.HubProtocol
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubStatusResult
import tech.arnav.twofac.lib.hub.HubSubscribeParams
import tech.arnav.twofac.lib.hub.HubUnlockManualParams
import tech.arnav.twofac.lib.hub.HubUpdateAccountColorParams
import tech.arnav.twofac.lib.hub.HubVaultState
import tech.arnav.twofac.lib.theme.AccountColorTag

internal enum class DesktopPhase {
    UNSUPPORTED,
    CONNECTING,
    STANDALONE,
    MISSING,
    STOPPED,
    PAIRING,
    LOCKED,
    MANUAL,
    CONNECTED,
    ERROR,
}

internal enum class MigrationPhase {
    NONE,
    OFFER,
    VERIFIED,
}

internal data class DesktopState(
    val phase: DesktopPhase = DesktopPhase.CONNECTING,
    val accounts: List<HubOtpResult> = emptyList(),
    val busy: Boolean = false,
    val failed: Boolean = false,
    val biometric: Boolean = false,
    val migration: MigrationPhase = MigrationPhase.NONE,
)

/**
 * Presentation-independent controller for the extension's Desktop connection.
 *
 * This class intentionally does not depend on the local vault. Only metadata and short-lived OTP
 * responses cross this boundary; browser-local accounts and passwords remain owned by
 * [BrowserMigration].
 */
internal class DesktopBridgeClient internal constructor(
    private val bridge: DesktopBridgeTransport,
    private val migration: DesktopMigration,
    private val scope: CoroutineScope,
    private val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MILLIS,
) {
    internal constructor(nativeBridge: NativeBridge, migration: BrowserMigration) : this(
        bridge = NativeBridgeTransport(nativeBridge),
        migration = BrowserMigrationAdapter(migration),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        pollIntervalMillis = DEFAULT_POLL_INTERVAL_MILLIS,
    )

    private val _state = MutableStateFlow(DesktopState())
    val state: StateFlow<DesktopState> = _state.asStateFlow()

    private var started = false
    private var bridgeStarted = false
    private var pollJob: Job? = null
    private var requestSequence = 0
    private var generation = 0
    private var accountGeneration = 0
    private var bridgeGeneration = 0
    private var activeOperations = 0
    private var mode = MODE_AUTO
    private var migrationPreference: String? = null
    private var suppressImportedOffer = false
    private var recoveryPhase = DesktopPhase.CONNECTING

    fun start() {
        if (started) return
        started = true
        runAction { startInternal() }
    }

    fun retry() = runAction {
        if (mode == MODE_STANDALONE) return@runAction
        reconnectAndStatus()
    }

    fun pair() = runAction {
        if (!requireAutomaticMode()) return@runAction
        val epoch = generation
        updateState(phase = DesktopPhase.PAIRING, accounts = emptyList(), failed = false)
        requestChecked(
            method = HubMethod.PAIR_CLIENT,
            params = encodePayload(
                HubPairClientParams(HubClientType.CHROME_EXTENSION, PAIRING_DISPLAY_NAME),
                HubPairClientParams.serializer(),
            ),
        )
        if (epoch == generation) {
            // Pairing credentials are injected and persisted by the background bridge. The
            // immediate status request verifies the resulting authorization without exposing them.
            refreshStatus(epoch)
        }
    }

    fun launchDesktop() = runAction {
        if (!requireAutomaticMode()) return@runAction
        val epoch = generation
        updateState(phase = DesktopPhase.CONNECTING, failed = false)
        val result = requestLaunchDesktop()
        if (epoch == generation) applyLaunchResult(result, epoch)
    }

    fun standalone() = runAction {
        persistPreference(MODE_KEY, MODE_STANDALONE)
        enterStandalone()
    }

    fun auto() = runAction {
        persistPreference(MODE_KEY, MODE_AUTO)
        mode = MODE_AUTO
        reconnectAndStatus()
    }

    fun unlock(password: String? = null) = runAction {
        if (!requireAutomaticMode()) return@runAction
        val epoch = generation
        val method = if (password == null) HubMethod.UNLOCK_BIOMETRIC else HubMethod.UNLOCK_MANUAL
        val params = if (password == null) {
            null
        } else {
            if (password.isBlank()) return@runAction
            encodePayload(HubUnlockManualParams(password), HubUnlockManualParams.serializer())
        }
        requestChecked(method, params)
        if (epoch == generation) refreshStatus(epoch)
    }

    fun lock() {
        if (!requireAutomaticModeSynchronously()) return
        generation++
        val epoch = generation
        updateState(phase = DesktopPhase.LOCKED, accounts = emptyList(), failed = false)
        runAction {
            requestChecked(HubMethod.LOCK)
            if (epoch == generation) refreshStatus(epoch)
        }
    }

    fun add(uri: String, color: AccountColorTag? = null) = mutate {
        requestChecked(
            HubMethod.ADD_ACCOUNT,
            encodePayload(HubAddAccountParams(uri, color = color), HubAddAccountParams.serializer()),
        )
    }

    fun delete(id: String) = mutate {
        requestChecked(
            HubMethod.DELETE_ACCOUNT,
            encodePayload(HubDeleteAccountParams(id), HubDeleteAccountParams.serializer()),
        )
    }

    fun recolor(id: String, color: AccountColorTag? = null) = mutate {
        requestChecked(
            HubMethod.UPDATE_ACCOUNT_COLOR,
            encodePayload(
                HubUpdateAccountColorParams(id, color),
                HubUpdateAccountColorParams.serializer(),
            ),
        )
    }

    fun importAccounts(password: String) = runAction {
        if (!requireAutomaticMode()) return@runAction
        val epoch = generation
        val imported = migration.importAccounts(
            password = password,
            send = { accounts ->
                if (epoch != generation) {
                    throw DesktopBridgeFailure("Connection changed", failureGeneration = epoch)
                }
                decodeResult(
                    requestChecked(
                        HubMethod.ADD_ACCOUNTS_BATCH,
                        encodePayload(HubAddAccountsBatchParams(accounts), HubAddAccountsBatchParams.serializer()),
                    ),
                    HubMutationResult.serializer(),
                )
            },
            listIds = {
                if (epoch != generation) {
                    throw DesktopBridgeFailure("Connection changed", failureGeneration = epoch)
                }
                decodeResult(requestChecked(HubMethod.LIST_ACCOUNTS), HubAccountsListResult.serializer())
                    .accounts
                    .mapTo(linkedSetOf()) { it.accountId }
            },
        )
        if (epoch != generation) return@runAction
        if (!imported) throw DesktopBridgeFailure("Browser account import could not be verified")
        persistPreference(MIGRATION_KEY, MIGRATION_IMPORTED)
        migrationPreference = MIGRATION_IMPORTED
        suppressImportedOffer = false
        updateState(migration = MigrationPhase.VERIFIED)
        refreshStatus(epoch)
    }

    fun archive() = runAction {
        persistPreference(MIGRATION_KEY, MIGRATION_ARCHIVED)
        migrationPreference = MIGRATION_ARCHIVED
        updateState(migration = MigrationPhase.NONE)
    }

    fun wipe() = runAction {
        if (!migration.wipe()) throw DesktopBridgeFailure("Unable to wipe archived browser accounts")
        persistPreference(MIGRATION_KEY, MIGRATION_ARCHIVED)
        migrationPreference = MIGRATION_ARCHIVED
        updateState(migration = MigrationPhase.NONE)
    }

    fun dismissError() {
        val phase = if (_state.value.phase == DesktopPhase.ERROR) recoveryPhase else _state.value.phase
        updateState(phase = phase, failed = false)
    }

    fun requestImport() = runAction {
        if (!migration.hasAccounts()) return@runAction
        persistPreference(MIGRATION_KEY, MIGRATION_PENDING)
        migrationPreference = MIGRATION_PENDING
        suppressImportedOffer = false
        updateState(migration = MigrationPhase.OFFER)
    }

    private suspend fun startInternal() {
        if (!bridge.supported) {
            enterUnsupported()
            return
        }
        mode = bridge.preference(MODE_KEY)?.lowercase() ?: MODE_AUTO
        migrationPreference = bridge.preference(MIGRATION_KEY)?.lowercase()
        if (mode == MODE_STANDALONE) {
            enterStandalone()
            return
        }
        connectBridge()
        val epoch = generation
        refreshStatus(epoch)
        startPolling()
    }

    private suspend fun reconnectAndStatus() {
        if (!bridge.supported) {
            enterUnsupported()
            return
        }
        mode = MODE_AUTO
        connectBridge(restart = true)
        refreshStatus(generation)
        startPolling()
    }

    private fun connectBridge(restart: Boolean = false) {
        if (restart && bridgeStarted) {
            bridgeGeneration++
            bridge.disconnect()
            bridgeStarted = false
            generation++
        }
        if (!bridgeStarted) {
            updateState(phase = DesktopPhase.CONNECTING, accounts = emptyList(), failed = false)
            val callbackGeneration = ++bridgeGeneration
            bridge.start { event ->
                if (callbackGeneration == bridgeGeneration) handleEvent(event)
            }
            bridgeStarted = true
        }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (true) {
                delay(pollIntervalMillis)
                if (mode != MODE_AUTO || !bridgeStarted || !bridge.supported) continue
                pollOnce()
            }
        }
    }

    private suspend fun pollOnce() {
        try {
            val epoch = generation
            refreshStatus(epoch)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: DesktopBridgeFailure) {
            applyFailure(failure)
        } catch (_: Throwable) {
            failGenerically()
        }
    }

    private suspend fun refreshStatus(epoch: Int) {
        if (epoch != generation || mode != MODE_AUTO) return
        val response = requestChecked(HubMethod.GET_STATUS)
        if (epoch != generation) return
        if (applyOfflineResult(response, epoch)) return

        val status = decodeResult(response, HubStatusResult.serializer())
        val phase = when {
            status.pairingStatus == HubPairingStatus.PAIRING_REQUIRED -> DesktopPhase.PAIRING
            status.vaultState == HubVaultState.LOCKED -> DesktopPhase.LOCKED
            status.vaultState == HubVaultState.MANUAL_REAUTH_REQUIRED -> DesktopPhase.MANUAL
            else -> DesktopPhase.CONNECTED
        }
        updateState(
            phase = phase,
            accounts = if (phase == DesktopPhase.CONNECTED) _state.value.accounts else emptyList(),
            failed = false,
            biometric = status.secureUnlockAvailable,
        )
        recoveryPhase = phase

        // The native host intentionally survives Desktop relay termination. Re-subscribe on every
        // bounded status poll so a silently reconnected relay receives the new subscription too.
        requestChecked(
            HubMethod.SUBSCRIBE,
            encodePayload(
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
        if (epoch != generation || mode != MODE_AUTO) return
        if (phase == DesktopPhase.CONNECTED) {
            refreshAccounts(epoch)
            offerMigrationIfNeeded(epoch)
        }
    }

    private suspend fun refreshAccounts(epoch: Int) {
        val accountsEpoch = accountGeneration
        val result = decodeResult(requestChecked(HubMethod.LIST_ACCOUNTS), HubAccountsListResult.serializer())
        val accounts = result.accounts.map { account ->
            decodeResult(
                requestChecked(
                    HubMethod.GET_OTPS,
                    encodePayload(HubGetOtpsParams(account.accountId), HubGetOtpsParams.serializer()),
                ),
                HubOtpResult.serializer(),
            )
        }
        if (epoch == generation &&
            accountsEpoch == accountGeneration &&
            _state.value.phase == DesktopPhase.CONNECTED
        ) {
            updateState(accounts = accounts, failed = false)
        }
    }

    private suspend fun offerMigrationIfNeeded(epoch: Int) {
        if (migrationPreference == MIGRATION_ARCHIVED) return
        if (!migration.hasAccounts()) return
        when {
            migrationPreference == MIGRATION_IMPORTED && migration.hasVerifiedImport() -> {
                if (epoch == generation) updateState(migration = MigrationPhase.VERIFIED)
                return
            }
            migrationPreference == MIGRATION_IMPORTED && suppressImportedOffer -> return
            migrationPreference == null -> {
                persistPreference(MIGRATION_KEY, MIGRATION_PENDING)
                if (epoch != generation) return
                migrationPreference = MIGRATION_PENDING
            }
            migrationPreference != MIGRATION_PENDING &&
                migrationPreference != MIGRATION_IMPORTED -> return
        }
        if (epoch == generation && _state.value.migration != MigrationPhase.VERIFIED) {
            updateState(migration = MigrationPhase.OFFER)
        }
    }

    private fun mutate(request: suspend () -> HubResponse) = runAction {
        if (!requireAutomaticMode()) return@runAction
        val epoch = generation
        request().let { decodeResult(it, HubMutationResult.serializer()) }
        if (epoch == generation) refreshAccounts(epoch)
    }

    private fun handleEvent(raw: String) {
        scope.launch {
            when (raw) {
                DISCONNECTED -> transitionDisconnected(DesktopPhase.STOPPED)
                HOST_NOT_FOUND -> transitionDisconnected(DesktopPhase.MISSING)
                UNSUPPORTED -> enterUnsupported()
                PREFERENCES_CHANGED -> syncPreferences()
                else -> dispatchHubEvent(raw)
            }
        }
    }

    private suspend fun syncPreferences() {
        val nextMode = bridge.preference(MODE_KEY)?.lowercase() ?: MODE_AUTO
        migrationPreference = bridge.preference(MIGRATION_KEY)?.lowercase()
        if ((migrationPreference == MIGRATION_ARCHIVED || migrationPreference == MIGRATION_IMPORTED) &&
            _state.value.migration == MigrationPhase.OFFER
        ) {
            suppressImportedOffer = migrationPreference == MIGRATION_IMPORTED
            updateState(migration = MigrationPhase.NONE)
        }
        if (nextMode == MODE_STANDALONE) {
            enterStandalone()
        } else if (mode == MODE_STANDALONE || !_state.value.phase.isDesktopPhase) {
            mode = MODE_AUTO
            reconnectAndStatus()
        } else {
            val epoch = generation
            refreshStatus(epoch)
            if (_state.value.phase == DesktopPhase.CONNECTED) offerMigrationIfNeeded(epoch)
        }
    }

    private suspend fun dispatchHubEvent(raw: String) {
        val event = try {
            HubProtocolCodec.decodeEvent(raw.encodeToByteArray())
        } catch (_: Throwable) {
            return
        }
        when (event.method) {
            HubMethod.VAULT_LOCKED -> {
                generation++
                updateState(phase = DesktopPhase.LOCKED, accounts = emptyList(), failed = false)
            }
            HubMethod.VAULT_UNLOCKED -> {
                generation++
                updateState(phase = DesktopPhase.CONNECTING, accounts = emptyList(), failed = false)
                refreshStatus(generation)
            }
            HubMethod.ACCOUNTS_CHANGED -> {
                accountGeneration++
                updateState(accounts = emptyList(), failed = false)
                if (_state.value.phase == DesktopPhase.CONNECTED) refreshAccounts(generation)
            }
            HubMethod.HUB_SHUTTING_DOWN -> transitionDisconnected(DesktopPhase.STOPPED)
            else -> Unit
        }
    }

    private fun transitionDisconnected(phase: DesktopPhase) {
        generation++
        accountGeneration++
        updateState(
            phase = phase,
            accounts = emptyList(),
            busy = activeOperations > 0,
            failed = false,
            biometric = false,
        )
        recoveryPhase = phase
    }

    private suspend fun applyLaunchResult(response: JsonObject, epoch: Int) {
        response["error"]?.let { error ->
            throw responseFailure(Json.decodeFromJsonElement(HubError.serializer(), error))
        }
        val desktopState = response["result"]
            ?.jsonObject
            ?.get("state")
            ?.jsonPrimitive
            ?.contentOrNull
        if (desktopState != DESKTOP_RUNNING) {
            when (desktopState) {
                DESKTOP_NOT_INSTALLED -> transitionDisconnected(DesktopPhase.MISSING)
                DESKTOP_INSTALLED_NOT_RUNNING -> transitionDisconnected(DesktopPhase.STOPPED)
                else -> failGenerically()
            }
            return
        }
        refreshStatus(epoch)
    }

    private fun applyOfflineResult(response: HubResponse, epoch: Int): Boolean {
        val state = response.result
            ?.jsonObject
            ?.get("state")
            ?.jsonPrimitive
            ?.contentOrNull
            ?: return false
        val phase = when (state) {
            DESKTOP_NOT_INSTALLED -> DesktopPhase.MISSING
            DESKTOP_INSTALLED_NOT_RUNNING -> DesktopPhase.STOPPED
            DESKTOP_RUNNING -> null
            else -> return false
        }
        if (epoch == generation) {
            updateState(
                phase = phase ?: DesktopPhase.CONNECTING,
                accounts = emptyList(),
                failed = false,
                biometric = false,
            )
            recoveryPhase = phase ?: recoveryPhase
        }
        return phase != null
    }

    private suspend fun requestChecked(method: HubMethod, params: JsonElement? = null): HubResponse {
        val id = nextRequestId()
        val request = HubRequest(id = id, method = method, params = params)
        return requestRaw(
            payload = HubProtocolCodec.encodeRequest(request).decodeToString(),
            expectedId = id,
            expectedMethod = method,
        )
    }

    private suspend fun requestLaunchDesktop(): JsonObject {
        val requestGeneration = generation
        val id = nextRequestId()
        val payload = "{\"protocolVersion\":\"${HubProtocol.CURRENT_VERSION}\",\"id\":\"$id\"," +
            "\"type\":\"request\",\"method\":\"$LAUNCH_DESKTOP_METHOD\"}"
        val raw = requestBridge(payload)
        val response = try {
            Json.parseToJsonElement(raw).jsonObject
        } catch (_: Throwable) {
            throw DesktopBridgeFailure(
                "Desktop Hub returned an invalid response",
                failureGeneration = requestGeneration,
            )
        }
        if (response["id"]?.jsonPrimitive?.contentOrNull != id ||
            response["method"]?.jsonPrimitive?.contentOrNull != LAUNCH_DESKTOP_METHOD
        ) {
            throw DesktopBridgeFailure(
                "Desktop Hub returned an invalid response",
                failureGeneration = requestGeneration,
            )
        }
        return response
    }

    private suspend fun requestRaw(
        payload: String,
        expectedId: String,
        expectedMethod: HubMethod,
    ): HubResponse {
        val requestGeneration = generation
        val raw = requestBridge(payload)
        val response = try {
            HubProtocolCodec.decodeResponse(raw.encodeToByteArray()).also { response ->
                if (response.id != expectedId || response.method != expectedMethod) {
                    throw DesktopBridgeFailure(
                        "Desktop Hub returned an invalid response",
                        failureGeneration = requestGeneration,
                    )
                }
                response.error?.let { throw responseFailure(it, requestGeneration) }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: DesktopBridgeFailure) {
            throw failure
        } catch (_: Throwable) {
            throw DesktopBridgeFailure(
                "Desktop Hub returned an invalid response",
                failureGeneration = requestGeneration,
            )
        }
        return response
    }

    private suspend fun requestBridge(payload: String): String {
        val requestGeneration = generation
        val raw = bridge.request(payload)
        return when (raw) {
            UNSUPPORTED -> throw DesktopBridgeFailure(
                "Native messaging is unsupported",
                unsupported = true,
                failureGeneration = requestGeneration,
            )
            HOST_NOT_FOUND -> throw DesktopBridgeFailure(
                "Desktop companion is missing",
                missing = true,
                failureGeneration = requestGeneration,
            )
            DISCONNECTED -> throw DesktopBridgeFailure(
                "Desktop companion disconnected",
                disconnected = true,
                failureGeneration = requestGeneration,
            )
            else -> raw
        }
    }

    private fun nextRequestId(): String = "wasm-${++requestSequence}"

    private fun <T> encodePayload(value: T, serializer: KSerializer<T>): JsonElement =
        HubProtocolCodec.encodePayload(value, serializer)

    private fun <T> decodeResult(response: HubResponse, serializer: KSerializer<T>): T {
        val result = response.result ?: throw DesktopBridgeFailure("Desktop Hub response is empty")
        return try {
            HubProtocolCodec.decodePayload(result, serializer)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Throwable) {
            throw DesktopBridgeFailure("Desktop Hub response is invalid")
        }
    }

    private fun responseFailure(
        error: HubError,
        failureGeneration: Int = generation,
    ): DesktopBridgeFailure = when (error.code) {
        HubErrorCode.HUB_LOCKED -> DesktopBridgeFailure(
            "Desktop vault is locked",
            locked = true,
            failureGeneration = failureGeneration,
        )
        HubErrorCode.MANUAL_REAUTH_REQUIRED -> DesktopBridgeFailure(
            "Manual Desktop verification is required",
            manual = true,
            failureGeneration = failureGeneration,
        )
        HubErrorCode.UNAUTHORIZED_CLIENT,
        HubErrorCode.PAIRING_REQUIRED -> DesktopBridgeFailure(
            "Desktop pairing is required",
            pairing = true,
            failureGeneration = failureGeneration,
        )
        else -> DesktopBridgeFailure(
            "Desktop Hub operation failed",
            failureGeneration = failureGeneration,
        )
    }

    private fun requireAutomaticMode(): Boolean {
        if (mode == MODE_AUTO) return true
        updateState(phase = DesktopPhase.STANDALONE, accounts = emptyList(), failed = false)
        return false
    }

    private fun requireAutomaticModeSynchronously(): Boolean = mode == MODE_AUTO

    private fun enterStandalone() {
        mode = MODE_STANDALONE
        generation++
        accountGeneration++
        bridgeGeneration++
        if (bridgeStarted) bridge.disconnect()
        bridgeStarted = false
        updateState(
            phase = DesktopPhase.STANDALONE,
            accounts = emptyList(),
            failed = false,
            biometric = false,
            migration = MigrationPhase.NONE,
        )
        recoveryPhase = DesktopPhase.STANDALONE
    }

    private fun enterUnsupported() {
        mode = MODE_AUTO
        generation++
        accountGeneration++
        bridgeGeneration++
        if (bridgeStarted) bridge.disconnect()
        bridgeStarted = false
        updateState(
            phase = DesktopPhase.UNSUPPORTED,
            accounts = emptyList(),
            failed = false,
            biometric = false,
            migration = MigrationPhase.NONE,
        )
        recoveryPhase = DesktopPhase.UNSUPPORTED
    }

    private suspend fun persistPreference(key: String, value: String) {
        try {
            bridge.setPreference(key, value)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Throwable) {
            throw DesktopBridgeFailure("Unable to save extension preference", preference = true)
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        scope.launch {
            activeOperations++
            updateBusy()
            try {
                block()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: DesktopBridgeFailure) {
                applyFailure(failure)
            } catch (_: Throwable) {
                failGenerically()
            } finally {
                activeOperations--
                updateBusy()
            }
        }
    }

    private fun applyFailure(failure: DesktopBridgeFailure) {
        if (failure.failureGeneration?.let { it != generation } == true) return
        if (failure.preference) {
            updateState(failed = true)
            return
        }
        when {
            failure.unsupported -> enterUnsupported()
            failure.missing -> transitionDisconnected(DesktopPhase.MISSING)
            failure.disconnected -> transitionDisconnected(DesktopPhase.STOPPED)
            failure.pairing -> {
                generation++
                updateState(phase = DesktopPhase.PAIRING, accounts = emptyList(), failed = false)
                recoveryPhase = DesktopPhase.PAIRING
            }
            failure.locked -> {
                generation++
                updateState(phase = DesktopPhase.LOCKED, accounts = emptyList(), failed = false)
                recoveryPhase = DesktopPhase.LOCKED
            }
            failure.manual -> {
                generation++
                updateState(phase = DesktopPhase.MANUAL, accounts = emptyList(), failed = false)
                recoveryPhase = DesktopPhase.MANUAL
            }
            else -> failGenerically()
        }
    }

    private fun failGenerically() {
        generation++
        accountGeneration++
        updateState(phase = DesktopPhase.ERROR, failed = true, accounts = emptyList())
    }

    private fun updateBusy() {
        updateState(busy = activeOperations > 0)
    }

    private fun updateState(
        phase: DesktopPhase = _state.value.phase,
        accounts: List<HubOtpResult> = _state.value.accounts,
        busy: Boolean = _state.value.busy,
        failed: Boolean = _state.value.failed,
        biometric: Boolean = _state.value.biometric,
        migration: MigrationPhase = _state.value.migration,
    ) {
        _state.value = DesktopState(phase, accounts, busy, failed, biometric, migration)
    }

    private val DesktopPhase.isDesktopPhase: Boolean
        get() = this != DesktopPhase.STANDALONE && this != DesktopPhase.UNSUPPORTED

    private class DesktopBridgeFailure(
        message: String,
        val unsupported: Boolean = false,
        val missing: Boolean = false,
        val disconnected: Boolean = false,
        val pairing: Boolean = false,
        val locked: Boolean = false,
        val manual: Boolean = false,
        val failureGeneration: Int? = null,
        val preference: Boolean = false,
    ) : IllegalStateException(message)

    companion object {
        internal const val DEFAULT_POLL_INTERVAL_MILLIS = 3_000L
        private const val MODE_KEY = "mode"
        private const val MODE_AUTO = "auto"
        private const val MODE_STANDALONE = "standalone"
        private const val MIGRATION_KEY = "migration"
        private const val MIGRATION_ARCHIVED = "archived"
        private const val MIGRATION_IMPORTED = "imported"
        private const val MIGRATION_PENDING = "pending"
        private const val DISCONNECTED = "DISCONNECTED"
        private const val HOST_NOT_FOUND = "HOST_NOT_FOUND"
        private const val UNSUPPORTED = "UNSUPPORTED"
        private const val PREFERENCES_CHANGED = "PREFERENCES_CHANGED"
        private const val LAUNCH_DESKTOP_METHOD = "hub.launchDesktop"
        private const val DESKTOP_NOT_INSTALLED = "DESKTOP_NOT_INSTALLED"
        private const val DESKTOP_INSTALLED_NOT_RUNNING = "DESKTOP_INSTALLED_NOT_RUNNING"
        private const val DESKTOP_RUNNING = "DESKTOP_RUNNING"
        private const val PAIRING_DISPLAY_NAME = "TwoFac Browser Extension"
    }
}

internal interface DesktopBridgeTransport {
    val supported: Boolean
    fun start(onEvent: (String) -> Unit)
    suspend fun request(json: String): String
    suspend fun preference(key: String): String?
    suspend fun setPreference(key: String, value: String)
    fun disconnect()
}

internal interface DesktopMigration {
    suspend fun hasAccounts(): Boolean
    fun hasVerifiedImport(): Boolean
    suspend fun importAccounts(
        password: String,
        send: suspend (List<HubAddAccountParams>) -> HubMutationResult,
        listIds: suspend () -> Set<String>,
    ): Boolean
    suspend fun wipe(): Boolean
}

private class NativeBridgeTransport(private val bridge: NativeBridge) : DesktopBridgeTransport {
    override val supported: Boolean get() = bridge.supported
    override fun start(onEvent: (String) -> Unit) = bridge.start(onEvent)
    override suspend fun request(json: String): String = bridge.request(json)
    override suspend fun preference(key: String): String? = bridge.preference(key)
    override suspend fun setPreference(key: String, value: String) = bridge.setPreference(key, value)
    override fun disconnect() = bridge.disconnect()
}

private class BrowserMigrationAdapter(private val migration: BrowserMigration) : DesktopMigration {
    override suspend fun hasAccounts(): Boolean = migration.hasAccounts()
    override fun hasVerifiedImport(): Boolean = migration.hasVerifiedImport()

    override suspend fun importAccounts(
        password: String,
        send: suspend (List<HubAddAccountParams>) -> HubMutationResult,
        listIds: suspend () -> Set<String>,
    ): Boolean = migration.importAccounts(password, send, listIds)

    override suspend fun wipe(): Boolean = migration.wipe()
}
