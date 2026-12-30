package tech.arnav.twofac.cli.hub

import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import tech.arnav.twofac.host.HubCliConnection
import tech.arnav.twofac.lib.hub.DesktopHubDescriptor
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.HubAccountsListResult
import tech.arnav.twofac.lib.hub.HubDisplayAccount
import tech.arnav.twofac.lib.hub.HubEvent
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubFrameDecoder
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.hub.HubOtpCodes
import tech.arnav.twofac.lib.hub.HubOtpResult
import tech.arnav.twofac.lib.hub.HubPairingStatus
import tech.arnav.twofac.lib.hub.HubPingResult
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubStatusResult
import tech.arnav.twofac.lib.hub.HubVaultState
import tech.arnav.twofac.lib.hub.HubSubscribeParams
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.lib.TwoFacLib
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalAtomicApi::class)
class DesktopHubCliClientTest {
    @Test
    fun automaticSubscriptionUsesStableCliAuthorizationAndUnlockReusesSession() = runBlocking {
        val connection = FakeHubConnection(vaultState = HubVaultState.UNLOCKED)
        val client = DesktopHubCliClient(connection, rpcTimeoutMillis = 1_000)
        client.start()
        var prompted = false

        client.unlock(null) {
            prompted = true
            "not-used"
        }

        assertFalse(prompted)
        assertEquals(listOf(HubMethod.PING, HubMethod.SUBSCRIBE, HubMethod.GET_STATUS), connection.methods())
        assertTrue(connection.requests.all { it.clientId == DesktopHubCliClient.STABLE_CLI_ID })
        assertTrue(connection.requests.all { it.sessionToken == null })
        val subscribe = connection.requests[1]
        assertEquals(
            listOf(HubMethod.VAULT_LOCKED, HubMethod.VAULT_UNLOCKED, HubMethod.ACCOUNTS_CHANGED, HubMethod.HUB_SHUTTING_DOWN),
            HubProtocolCodec.decodePayload(subscribe.params!!, HubSubscribeParams.serializer()).events,
        )
        client.close()
    }

    @Test
    fun manualUnlockOnlyPromptsWhenNeededAndMutationsMapResults() = runBlocking {
        val connection = FakeHubConnection(
            vaultState = HubVaultState.MANUAL_REAUTH_REQUIRED,
            secureUnlockAvailable = true,
        )
        val client = DesktopHubCliClient(connection, rpcTimeoutMillis = 1_000)
        client.start()
        var promptCalls = 0

        client.unlock(null) {
            promptCalls++
            "correct horse"
        }

        assertEquals(1, promptCalls)
        assertFalse(connection.methods().contains(HubMethod.UNLOCK_BIOMETRIC))
        assertTrue(connection.unlockPasswords.last() == "correct horse")
        assertTrue(client.addAccount("otpauth://totp/example"))
        assertTrue(client.deleteAccount("account-1"))
        assertTrue(client.updateAccountColor("account-1", AccountColorTag.RED))
        client.close()
    }

    @Test
    fun mapsHubAccountAndOtpDataWithoutExposingHubModels() = runBlocking {
        val connection = FakeHubConnection()
        val client = DesktopHubCliClient(connection, rpcTimeoutMillis = 1_000)
        client.start()

        val result = client.getAllAccountOTPs().single()

        assertEquals("account-1", result.first.accountID)
        assertEquals("Example", result.first.accountLabel)
        assertEquals(1234L, result.first.nextCodeAt)
        assertEquals("Issuer", result.first.issuer)
        assertEquals("123456", result.second.currentOTP)
        assertEquals("654321", result.second.nextOTP)
        client.close()
    }

    @Test
    fun disconnectEmitsLockAndShutdownAndClosesEvents() = runBlocking {
        val connection = FakeHubConnection()
        val client = DesktopHubCliClient(connection, rpcTimeoutMillis = 1_000)
        client.start()
        connection.inject(
            HubEvent(id = "event-1", method = HubMethod.VAULT_UNLOCKED, clientId = DesktopHubCliClient.STABLE_CLI_ID),
        )
        assertEquals(HubMethod.VAULT_UNLOCKED, withTimeout(1_000) { client.events.receive() })

        connection.disconnect()

        assertEquals(HubMethod.VAULT_LOCKED, withTimeout(1_000) { client.events.receive() })
        assertEquals(HubMethod.HUB_SHUTTING_DOWN, withTimeout(1_000) { client.events.receive() })
        assertFailsWith<IllegalStateException> { client.rpcForTest() }
        Unit
    }

    @Test
    fun resolverLaunchesOnlyTrustedDesktopAndReturnsRunningEndpoint() = runBlocking {
        val descriptor = testDescriptor()
        val connection = FakeHubConnection()
        val platform = FakePlatform(descriptor = descriptor, connection = connection, availableAfterLaunch = true)

        val result = HubVaultResolver.resolve(
            backend = tech.arnav.twofac.cli.storage.CliStorageBackend.DESKTOP,
            launchDesktop = true,
            standalone = { error("must not use standalone") },
            platform = platform,
            retryCount = 2,
            retryDelayMillis = 0,
        )

        assertTrue(result.client.desktop)
        assertTrue(platform.launched)
        assertEquals(descriptor.endpoint, result.endpoint)
        result.client.close()
    }

    @Test
    fun forcedStandaloneProbesReachabilityWithoutRpcOrSubscription() = runBlocking {
        val descriptor = testDescriptor()
        val connection = FakeHubConnection()
        val platform = FakePlatform(descriptor, connection)

        val result = HubVaultResolver.resolve(
            tech.arnav.twofac.cli.storage.CliStorageBackend.STANDALONE,
            true,
            { TwoFacLib.initialise(MemoryStorage()) },
            platform,
            0,
            0,
        )

        assertEquals(tech.arnav.twofac.lib.hub.DesktopHubDetectionState.DESKTOP_RUNNING, result.state)
        assertEquals(descriptor.endpoint, result.endpoint)
        assertTrue(connection.requests.isEmpty())
        assertFalse(platform.launched)
        result.client.close()
    }

    @Test
    fun connectedButInvalidDesktopNeverFallsBackToStandalone() = runBlocking {
        val platform = FakePlatform(
            descriptor = testDescriptor(),
            connection = FakeHubConnection(invalidPingResponse = true),
        )
        var standaloneCreated = false

        assertFailsWith<CliVaultException> {
            HubVaultResolver.resolve(
                tech.arnav.twofac.cli.storage.CliStorageBackend.AUTO,
                false,
                {
                    standaloneCreated = true
                    TwoFacLib.initialise(MemoryStorage())
                },
                platform,
                0,
                0,
            )
        }

        assertFalse(standaloneCreated)
    }

    @Test
    fun presentUnsupportedDescriptorBlocksAutoAndForcedStandalone() = runBlocking {
        for (backend in listOf(
            tech.arnav.twofac.cli.storage.CliStorageBackend.AUTO,
            tech.arnav.twofac.cli.storage.CliStorageBackend.STANDALONE,
        )) {
            var standaloneCreated = false
            val failure = assertFailsWith<CliVaultException> {
                HubVaultResolver.resolve(
                    backend,
                    false,
                    {
                        standaloneCreated = true
                        TwoFacLib.initialise(MemoryStorage())
                    },
                    FakePlatform(rawDescriptor = unsupportedProtocolDescriptor()),
                    0,
                    0,
                )
            }

            assertTrue(failure.message.orEmpty().contains("unsupported protocol"))
            assertFalse(standaloneCreated)
        }
    }

    @Test
    fun successfulLaunchThatDoesNotBecomeReadyFailsWithoutFallback() = runBlocking {
        val descriptor = testDescriptor()
        var standaloneCreated = false
        val platform = FakePlatform(
            descriptor = descriptor,
            connection = FakeHubConnection(),
            availableAfterLaunch = true,
            descriptorDelayReads = 3,
        )

        val failure = assertFailsWith<CliVaultException> {
            HubVaultResolver.resolve(
                tech.arnav.twofac.cli.storage.CliStorageBackend.AUTO,
                true,
                {
                    standaloneCreated = true
                    TwoFacLib.initialise(MemoryStorage())
                },
                platform,
                retryCount = 2,
                retryDelayMillis = 1_000,
            )
        }

        assertTrue(platform.launched)
        assertTrue(failure.message.orEmpty().contains("did not become ready within 2000 ms"))
        assertFalse(standaloneCreated)
    }

    @Test
    fun resolverFailsClosedInDesktopModeAndFallsBackInAutoMode() = runBlocking {
        val platform = FakePlatform()
        var standaloneCreated = false

        assertFailsWith<CliVaultException> {
            HubVaultResolver.resolve(
                tech.arnav.twofac.cli.storage.CliStorageBackend.DESKTOP,
                false,
                { error("must not create") },
                platform,
                0,
                0,
            )
        }
        val result = HubVaultResolver.resolve(
            tech.arnav.twofac.cli.storage.CliStorageBackend.AUTO,
            false,
            {
                standaloneCreated = true
                TwoFacLib.initialise(MemoryStorage())
            },
            platform,
            0,
            0,
        )

        assertTrue(standaloneCreated)
        assertFalse(result.client.desktop)
        result.client.close()
    }
}

private suspend fun CliVaultClient.rpcForTest() = lock()

@OptIn(ExperimentalAtomicApi::class)
private class FakeHubConnection(
    private val vaultState: HubVaultState = HubVaultState.LOCKED,
    private val secureUnlockAvailable: Boolean = false,
    private val invalidPingResponse: Boolean = false,
) : HubCliConnection {
    @Volatile private var queued: ByteArray? = null
    private val closed = AtomicBoolean(false)
    private val decoder = HubFrameDecoder()
    val requests = mutableListOf<HubRequest>()
    val unlockPasswords = mutableListOf<String>()

    fun methods(): List<HubMethod> = requests.map(HubRequest::method)

    override fun read(): ByteArray? {
        while (!closed.load()) {
            val next = queued
            if (next != null) {
                queued = null
                return next
            }
        }
        return null
    }

    override fun write(bytes: ByteArray): Boolean {
        val payload = decoder.append(bytes).single()
        val request = HubProtocolCodec.decodeRequest(payload)
        requests += request
        if (request.method == HubMethod.UNLOCK_MANUAL) {
            unlockPasswords += HubProtocolCodec.decodePayload(
                request.params!!,
                tech.arnav.twofac.lib.hub.HubUnlockManualParams.serializer(),
            ).password
        }
        queued = HubFrameCodec.encode(HubProtocolCodec.encodeResponse(response(request)))
        return true
    }

    fun inject(event: HubEvent) {
        queued = HubFrameCodec.encode(HubProtocolCodec.encodeEvent(event))
    }

    fun disconnect() {
        close()
    }

    override fun close() {
        closed.store(true)
    }

    private fun response(request: HubRequest): HubResponse = HubResponse(
        id = request.id,
        method = request.method,
        result = result(request.method),
        clientId = request.clientId,
    )

    private fun result(method: HubMethod): JsonElement = when (method) {
        HubMethod.PING -> if (invalidPingResponse) {
            payload(HubMutationResult(changed = false), HubMutationResult.serializer())
        } else {
            payload(HubPingResult(desktopVersion = "test"), HubPingResult.serializer())
        }
        HubMethod.GET_STATUS,
        HubMethod.UNLOCK_BIOMETRIC,
        HubMethod.UNLOCK_MANUAL,
        HubMethod.LOCK,
        -> payload(
            HubStatusResult(
                desktopVersion = "test",
                vaultState = if (method == HubMethod.UNLOCK_MANUAL) HubVaultState.UNLOCKED else vaultState,
                secureUnlockAvailable = secureUnlockAvailable,
                pairingStatus = HubPairingStatus.NOT_APPLICABLE,
            ),
            HubStatusResult.serializer(),
        )
        HubMethod.LIST_ACCOUNTS -> payload(
            HubAccountsListResult(
                listOf(HubDisplayAccount("account-1", "Example", 1234L, "Issuer", AccountColorTag.BLUE)),
            ),
            HubAccountsListResult.serializer(),
        )
        HubMethod.GET_OTPS -> payload(
            HubOtpResult(
                account = HubDisplayAccount("account-1", "Example", 1234L, "Issuer"),
                codes = HubOtpCodes("123456", "654321"),
                nextCodeAt = 1234L,
            ),
            HubOtpResult.serializer(),
        )
        else -> payload(HubMutationResult(changed = true), HubMutationResult.serializer())
    }

    private fun <T> payload(value: T, serializer: kotlinx.serialization.KSerializer<T>): JsonElement =
        HubProtocolCodec.encodePayload(value, serializer)
}

private class FakePlatform(
    private val descriptor: DesktopHubDescriptor? = null,
    private val connection: HubCliConnection? = null,
    private val availableAfterLaunch: Boolean = false,
    private val rawDescriptor: ByteArray? = null,
    private val descriptorDelayReads: Int = 0,
) : HubPlatformAccess {
    var launched: Boolean = false
        private set
    private var readyReads = 0

    override fun descriptorPath(): String = "/app/desktop-hub.json"
    override fun readDescriptor(path: String): ByteArray? {
        rawDescriptor?.let { return it }
        if (descriptor == null || (availableAfterLaunch && !launched)) return null
        if (launched && readyReads++ < descriptorDelayReads) return null
        return DesktopHubDescriptorCodec.encode(descriptor)
    }
    override fun connect(descriptor: DesktopHubDescriptor): HubCliConnection? =
        if (!availableAfterLaunch || launched) connection else null
    override fun desktopPath(): String? = if (descriptor != null) descriptor.executablePath else null
    override fun launchDesktop(path: String): Boolean {
        if (descriptor == null || path != descriptor.executablePath) return false
        launched = true
        return true
    }
}

private fun unsupportedProtocolDescriptor(): ByteArray = DesktopHubDescriptorCodec.encode(testDescriptor())
    .decodeToString()
    .replace("\"protocolVersion\":\"1.0\"", "\"protocolVersion\":\"99.0\"")
    .encodeToByteArray()

private fun testDescriptor() = DesktopHubDescriptor(
    desktopVersion = "test",
    executablePath = "/app/TwoFac",
    endpoint = "/app/hub.sock",
    pid = 1,
    updatedAtEpochMillis = 1,
)
