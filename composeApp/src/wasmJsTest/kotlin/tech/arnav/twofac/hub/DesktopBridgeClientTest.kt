package tech.arnav.twofac.hub

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.arnav.twofac.lib.hub.HubAccountsListResult
import tech.arnav.twofac.lib.hub.HubAddAccountParams
import tech.arnav.twofac.lib.hub.HubDisplayAccount
import tech.arnav.twofac.lib.hub.HubError
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubEvent
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.hub.HubOtpCodes
import tech.arnav.twofac.lib.hub.HubOtpResult
import tech.arnav.twofac.lib.hub.HubPairingStatus
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubStatusResult
import tech.arnav.twofac.lib.hub.HubVaultState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopBridgeClientTest {
    @Test
    fun unsupportedBridgeStaysExplicitlyUnsupported() = runTest {
        val bridge = FakeDesktopBridge(supported = false)
        val client = client(bridge)

        client.start()
        runCurrent()

        assertEquals(DesktopPhase.UNSUPPORTED, client.state.value.phase)
        assertFalse(bridge.started)
        assertTrue(client.state.value.accounts.isEmpty())
    }

    @Test
    fun standalonePreferenceDoesNotOpenNativeBridge() = runTest {
        val bridge = FakeDesktopBridge().apply { preferences["mode"] = "standalone" }
        val client = client(bridge)

        client.start()
        runCurrent()

        assertEquals(DesktopPhase.STANDALONE, client.state.value.phase)
        assertFalse(bridge.started)
    }

    @Test
    fun launchDesktopUsesRunningResultThenRetriesStatus() = runTest {
        val bridge = FakeDesktopBridge().apply { offlineState = "DESKTOP_INSTALLED_NOT_RUNNING" }
        val client = client(bridge)
        client.start()
        runCurrent()
        assertEquals(DesktopPhase.STOPPED, client.state.value.phase)

        bridge.offlineState = null
        client.launchDesktop()
        runCurrent()

        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
        assertTrue(bridge.launchRequests == 1)
        assertTrue(client.state.value.accounts.isNotEmpty())
    }

    @Test
    fun connectedStatusLoadsRemoteOtpsAndResubscribes() = runTest {
        val bridge = FakeDesktopBridge()
        val client = client(bridge)

        client.start()
        runCurrent()

        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
        assertEquals(listOf("account-1"), client.state.value.accounts.map { it.account.accountId })
        assertEquals(1, bridge.requests.count { it == HubMethod.SUBSCRIBE })
        assertEquals(1, bridge.requests.count { it == HubMethod.GET_OTPS })
    }

    @Test
    fun pollingReconnectsFromStoppedAndObservesLostAuthorization() = runTest {
        val bridge = FakeDesktopBridge().apply { offlineState = "DESKTOP_INSTALLED_NOT_RUNNING" }
        val client = client(bridge, pollIntervalMillis = 100L)
        client.start()
        runCurrent()
        assertEquals(DesktopPhase.STOPPED, client.state.value.phase)

        bridge.offlineState = null
        advanceTimeBy(100)
        runCurrent()
        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
        assertEquals(1, bridge.requests.count { it == HubMethod.SUBSCRIBE })

        bridge.statusError = HubError(HubErrorCode.PAIRING_REQUIRED, "pair again", retryable = true)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(DesktopPhase.PAIRING, client.state.value.phase)
        assertTrue(client.state.value.accounts.isEmpty())

        advanceTimeBy(100)
        runCurrent()
        assertEquals(DesktopPhase.PAIRING, client.state.value.phase)
        assertTrue(client.state.value.accounts.isEmpty())
    }

    @Test
    fun missingHostStaysMissingAcrossBackgroundPolls() = runTest {
        val bridge = FakeDesktopBridge().apply { statusLiteral = "HOST_NOT_FOUND" }
        val client = client(bridge, pollIntervalMillis = 100L)

        client.start()
        runCurrent()
        assertEquals(DesktopPhase.MISSING, client.state.value.phase)

        advanceTimeBy(200)
        runCurrent()
        assertEquals(DesktopPhase.MISSING, client.state.value.phase)
        assertFalse(client.state.value.busy)
        assertTrue(client.state.value.accounts.isEmpty())
    }

    @Test
    fun backgroundStatusPollDoesNotToggleBusy() = runTest {
        val bridge = FakeDesktopBridge()
        val client = client(bridge, pollIntervalMillis = 100L)
        client.start()
        runCurrent()
        val statusGate = CompletableDeferred<Unit>()
        bridge.statusGate = statusGate

        advanceTimeBy(100)
        runCurrent()
        assertFalse(client.state.value.busy)

        statusGate.complete(Unit)
        runCurrent()
        assertFalse(client.state.value.busy)
        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
    }

    @Test
    fun vaultLockEventRejectsOlderInFlightOtpResponse() = runTest {
        val otp = CompletableDeferred<String>()
        val bridge = FakeDesktopBridge().apply { otpResponse = { otp.await() } }
        val client = client(bridge)
        client.start()
        runCurrent()

        bridge.emitEvent(HubMethod.VAULT_LOCKED)
        runCurrent()
        assertEquals(DesktopPhase.LOCKED, client.state.value.phase)
        assertTrue(client.state.value.accounts.isEmpty())

        otp.complete(bridge.responseForOtp("123456"))
        runCurrent()
        assertEquals(DesktopPhase.LOCKED, client.state.value.phase)
        assertTrue(client.state.value.accounts.isEmpty())
    }

    @Test
    fun disconnectClearsRemoteOtpsAndNextPollCanRecover() = runTest {
        val bridge = FakeDesktopBridge()
        val client = client(bridge, pollIntervalMillis = 100L)
        client.start()
        runCurrent()
        assertTrue(client.state.value.accounts.isNotEmpty())

        bridge.emit("DISCONNECTED")
        runCurrent()
        assertEquals(DesktopPhase.STOPPED, client.state.value.phase)
        assertTrue(client.state.value.accounts.isEmpty())

        advanceTimeBy(100)
        runCurrent()
        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
        assertTrue(client.state.value.accounts.isNotEmpty())
        assertEquals(2, bridge.requests.count { it == HubMethod.SUBSCRIBE })
    }

    @Test
    fun migrationOfferVerificationAndWipeStaySeparateFromRemoteVault() = runTest {
        val bridge = FakeDesktopBridge()
        val migration = FakeMigration(hasAccounts = true)
        val client = client(bridge, migration)
        client.start()
        runCurrent()

        assertEquals(MigrationPhase.OFFER, client.state.value.migration)
        assertEquals("pending", bridge.preferences["migration"])

        bridge.emitAccountChangeBeforeBatchReply = true
        client.importAccounts("local-password")
        runCurrent()
        assertEquals(MigrationPhase.VERIFIED, client.state.value.migration)
        assertEquals("imported", bridge.preferences["migration"])
        assertTrue(migration.sendWasUsed)
        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)

        client.wipe()
        runCurrent()
        assertEquals(MigrationPhase.NONE, client.state.value.migration)
        assertEquals(1, migration.wipeCount)
        assertEquals("archived", bridge.preferences["migration"])
    }

    @Test
    fun reopenedImportedPreferenceRequiresExplicitReverification() = runTest {
        val bridge = FakeDesktopBridge().apply { preferences["migration"] = "imported" }
        val client = client(bridge, FakeMigration(hasAccounts = true, verifiedImport = false))

        client.start()
        runCurrent()

        assertEquals(MigrationPhase.OFFER, client.state.value.migration)
        assertEquals("imported", bridge.preferences["migration"])
        assertFalse(client.state.value.failed)

        client.importAccounts("local-password")
        runCurrent()
        assertEquals(MigrationPhase.VERIFIED, client.state.value.migration)
        assertEquals("imported", bridge.preferences["migration"])
        assertTrue(client.state.value.accounts.isNotEmpty())

        client.wipe()
        runCurrent()
        assertEquals(MigrationPhase.NONE, client.state.value.migration)
        assertEquals("archived", bridge.preferences["migration"])
    }

    @Test
    fun existingVerifiedSnapshotDoesNotRepeatMigrationOffer() = runTest {
        val bridge = FakeDesktopBridge().apply { preferences["migration"] = "imported" }
        val client = client(bridge, FakeMigration(hasAccounts = true, verifiedImport = true))

        client.start()
        runCurrent()

        assertEquals(MigrationPhase.VERIFIED, client.state.value.migration)
    }

    @Test
    fun standalonePreferenceFailureLeavesConnectedStateAndPreferenceUntouched() = runTest {
        val bridge = FakeDesktopBridge().apply {
            preferences["mode"] = "auto"
            failPreferenceWritesFor = setOf("mode")
        }
        val client = client(bridge)
        client.start()
        runCurrent()

        client.standalone()
        runCurrent()

        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
        assertEquals("auto", bridge.preferences["mode"])
        assertTrue(client.state.value.failed)
        assertTrue(bridge.started)
    }

    @Test
    fun autoPreferenceFailureLeavesStandaloneStateAndPreferenceUntouched() = runTest {
        val bridge = FakeDesktopBridge().apply {
            preferences["mode"] = "standalone"
            failPreferenceWritesFor = setOf("mode")
        }
        val client = client(bridge)
        client.start()
        runCurrent()
        assertEquals(DesktopPhase.STANDALONE, client.state.value.phase)

        client.auto()
        runCurrent()

        assertEquals(DesktopPhase.STANDALONE, client.state.value.phase)
        assertEquals("standalone", bridge.preferences["mode"])
        assertTrue(client.state.value.failed)
        assertFalse(bridge.started)
    }

    @Test
    fun archivePreferenceFailureLeavesMigrationOfferAndPreferenceUntouched() = runTest {
        val bridge = FakeDesktopBridge()
        val client = client(bridge, FakeMigration(hasAccounts = true))
        client.start()
        runCurrent()
        assertEquals("pending", bridge.preferences["migration"])
        assertEquals(MigrationPhase.OFFER, client.state.value.migration)
        bridge.failPreferenceWritesFor = setOf("migration")

        client.archive()
        runCurrent()

        assertEquals(MigrationPhase.OFFER, client.state.value.migration)
        assertEquals("pending", bridge.preferences["migration"])
        assertTrue(client.state.value.failed)
    }

    @Test
    fun migrationPreferenceChangeClearsOfferInAnotherView() = runTest {
        val bridge = FakeDesktopBridge()
        val client = client(bridge, FakeMigration(hasAccounts = true))
        client.start()
        runCurrent()
        assertEquals(MigrationPhase.OFFER, client.state.value.migration)

        bridge.preferences["migration"] = "archived"
        bridge.emit("PREFERENCES_CHANGED")
        runCurrent()

        assertEquals(MigrationPhase.NONE, client.state.value.migration)
        assertEquals(DesktopPhase.CONNECTED, client.state.value.phase)
    }

    private fun kotlinx.coroutines.test.TestScope.client(
        bridge: FakeDesktopBridge,
        migration: FakeMigration = FakeMigration(),
        pollIntervalMillis: Long = 10_000L,
    ) = DesktopBridgeClient(bridge, migration, backgroundScope, pollIntervalMillis)

    private class FakeMigration(
        private val hasAccounts: Boolean = false,
        private var verifiedImport: Boolean = false,
    ) : DesktopMigration {
        var sendWasUsed = false
        var wipeCount = 0

        override suspend fun hasAccounts(): Boolean = hasAccounts
        override fun hasVerifiedImport(): Boolean = verifiedImport

        override suspend fun importAccounts(
            password: String,
            send: suspend (List<HubAddAccountParams>) -> HubMutationResult,
            listIds: suspend () -> Set<String>,
        ): Boolean {
            val remoteIds = listIds()
            val account = HubAddAccountParams("otpauth://totp/TwoFac:test?secret=ABC")
            sendWasUsed = send(listOf(account)).changed && remoteIds.contains("account-1")
            if (sendWasUsed) verifiedImport = true
            return sendWasUsed
        }

        override suspend fun wipe(): Boolean {
            wipeCount++
            return true
        }
    }

    private class FakeDesktopBridge(
        override val supported: Boolean = true,
    ) : DesktopBridgeTransport {
        val preferences = mutableMapOf<String, String>()
        val requests = mutableListOf<HubMethod>()
        var status = HubStatusResult(
            desktopVersion = "test",
            vaultState = HubVaultState.UNLOCKED,
            secureUnlockAvailable = true,
            pairingStatus = HubPairingStatus.PAIRED,
        )
        var statusError: HubError? = null
        var offlineState: String? = null
        var statusLiteral: String? = null
        var statusGate: CompletableDeferred<Unit>? = null
        var otpResponse: (suspend () -> String)? = null
        var emitAccountChangeBeforeBatchReply = false
        var failPreferenceWritesFor = emptySet<String>()
        var started = false
        var launchRequests = 0
        private var eventHandler: ((String) -> Unit)? = null
        private var currentOtpRequest: HubRequest? = null

        override fun start(onEvent: (String) -> Unit) {
            started = true
            eventHandler = onEvent
        }

        override suspend fun request(json: String): String {
            if (json.contains("hub.launchDesktop")) {
                launchRequests++
                val id = HubLaunchId.find(json)
                return "{\"protocolVersion\":\"1.0\",\"id\":\"$id\",\"type\":\"response\"," +
                    "\"method\":\"hub.launchDesktop\",\"result\":{\"state\":\"DESKTOP_RUNNING\"}}"
            }
            val request = HubProtocolCodec.decodeRequest(json.encodeToByteArray())
            requests += request.method
            return when (request.method) {
                HubMethod.GET_STATUS -> {
                    statusGate?.await()
                    statusLiteral
                        ?: statusError?.let { errorResponse(request, it) }
                        ?: offlineState?.let { offlineStatusResponse(request, it) }
                        ?: success(request, HubStatusResult.serializer(), status)
                }
                HubMethod.SUBSCRIBE,
                HubMethod.PAIR_CLIENT,
                HubMethod.UNLOCK_BIOMETRIC,
                HubMethod.UNLOCK_MANUAL,
                HubMethod.LOCK -> success(request)
                HubMethod.LIST_ACCOUNTS -> success(
                    request,
                    HubAccountsListResult.serializer(),
                    HubAccountsListResult(listOf(displayAccount())),
                )
                HubMethod.GET_OTPS -> {
                    currentOtpRequest = request
                    otpResponse?.invoke() ?: responseForOtp("123456")
                }
                HubMethod.ADD_ACCOUNT,
                HubMethod.ADD_ACCOUNTS_BATCH,
                HubMethod.UPDATE_ACCOUNT_COLOR,
                HubMethod.DELETE_ACCOUNT -> {
                    if (request.method == HubMethod.ADD_ACCOUNTS_BATCH &&
                        emitAccountChangeBeforeBatchReply
                    ) {
                        emitEvent(HubMethod.ACCOUNTS_CHANGED)
                        yield()
                    }
                    success(
                        request,
                        HubMutationResult.serializer(),
                        HubMutationResult(changed = true, accountId = "account-1"),
                    )
                }
                else -> success(request)
            }
        }

        override suspend fun preference(key: String): String? = preferences[key]

        override suspend fun setPreference(key: String, value: String) {
            if (key in failPreferenceWritesFor) error("preference write failed")
            preferences[key] = value
        }

        override fun disconnect() {
            started = false
        }

        fun emit(value: String) = eventHandler?.invoke(value)

        fun emitEvent(method: HubMethod) {
            eventHandler?.invoke(
                HubProtocolCodec.encodeEvent(
                    HubEvent(id = "event-${requests.size}", method = method),
                ).decodeToString(),
            )
        }

        fun responseForOtp(code: String): String {
            val request = currentOtpRequest ?: error("OTP request has not started")
            return success(
                request,
                HubOtpResult.serializer(),
                HubOtpResult(displayAccount(), HubOtpCodes(code), 1_800_000_030_000),
            )
        }

        private fun displayAccount() = HubDisplayAccount(
            accountId = "account-1",
            accountLabel = "test@example.com",
            nextCodeAt = 1_800_000_030_000,
            issuer = "TwoFac",
        )

        private fun offlineStatusResponse(request: HubRequest, state: String): String =
            success(
                request,
                result = buildJsonObject {
                    put("state", state)
                    put("canLaunchDesktop", true)
                },
            )

        private fun errorResponse(request: HubRequest, error: HubError): String =
            HubProtocolCodec.encodeResponse(
                HubResponse(id = request.id, method = request.method, error = error),
            ).decodeToString()

        private fun success(request: HubRequest): String = success(
            request,
            result = buildJsonObject { },
        )

        private fun <T> success(
            request: HubRequest,
            serializer: kotlinx.serialization.KSerializer<T>,
            value: T,
        ): String = success(request, HubProtocolCodec.encodePayload(value, serializer))

        private fun success(request: HubRequest, result: kotlinx.serialization.json.JsonElement): String =
            HubProtocolCodec.encodeResponse(
                HubResponse(id = request.id, method = request.method, result = result),
            ).decodeToString()
    }

    private object HubLaunchId {
        fun find(json: String): String = Regex("\\\"id\\\":\\\"([^\\\"]+)\\\"").find(json)?.groupValues?.get(1)
            ?: error("launch request id missing")
    }
}
