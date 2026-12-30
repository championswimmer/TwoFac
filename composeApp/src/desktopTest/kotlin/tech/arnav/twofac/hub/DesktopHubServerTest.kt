package tech.arnav.twofac.hub

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubPingResult
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubSubscribeParams
import tech.arnav.twofac.settings.DesktopClientAccessInvalidation
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopHubServerTest {
    @Test
    fun `unix server replies writes private discovery and hands focus to existing instance`() = runBlocking {
        if (System.getProperty("os.name").lowercase().contains("windows")) return@runBlocking

        val directory = Files.createTempDirectory("twofac-hub-test")
        val socket = directory.resolve("runtime").resolve("hub.sock")
        Files.createDirectories(socket.parent)
        val endpoint = DesktopHubEndpoint(
            endpoint = socket.toString(),
            runtimeDirectory = socket.parent,
            socketPath = socket,
            discoveryDirectory = directory,
        )
        val discovery = DesktopHubDiscoveryWriter(directory, endpoint.endpoint, "test-version")
        val uiEvents = DesktopHubUiEvents()
        val handled = CompletableDeferred<HubMethod>()
        val handler = DesktopHubRequestHandler { request ->
            handled.complete(request.method)
            HubResponse(
                id = request.id,
                method = request.method,
                clientId = request.clientId,
                result = HubProtocolCodec.encodePayload(
                    HubPingResult(desktopVersion = "test-version"),
                    HubPingResult.serializer(),
                ),
            )
        }
        val server = DesktopHubServer(
            transport = createHubTransport(endpoint),
            discoveryWriter = discovery,
            requestHandler = handler,
            eventAuthorizer = { true },
            uiEvents = uiEvents,
        )

        try {
            server.start()
            assertTrue(socket.exists(), "hub socket should be bound before discovery is published")
            val descriptor = DesktopHubDescriptorCodec.decode(
                Files.readAllBytes(directory.resolve("desktop-hub.json")),
            )
            assertEquals(endpoint.endpoint, descriptor.endpoint)
            assertEquals("test-version", descriptor.desktopVersion)
            assertEquals(ProcessHandle.current().pid(), descriptor.pid)
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(socket)))

            val focus = async { withTimeout(5_000) { uiEvents.focus.first() } }
            assertTrue(DesktopHubSingleInstance.requestFocus(endpoint))
            focus.await()
            assertEquals(HubMethod.PING, handled.await())
        } finally {
            server.close()
            directory.deleteRecursively()
        }

        assertTrue(!socket.exists())
        assertTrue(!directory.resolve("desktop-hub.json").exists())
    }

    @Test
    fun `access invalidation closes an active client session`() = runBlocking {
        val directory = Files.createTempDirectory("twofac-hub-invalidation-test")
        val transport = TestHubTransport()
        val connection = TestHubConnection()
        val invalidations = MutableSharedFlow<DesktopClientAccessInvalidation>(extraBufferCapacity = 1)
        val handler = DesktopHubRequestHandler { request ->
            HubResponse(
                id = request.id,
                method = request.method,
                result = JsonPrimitive(true),
                clientId = request.clientId,
            )
        }
        val server = DesktopHubServer(
            transport = transport,
            discoveryWriter = DesktopHubDiscoveryWriter(directory, transport.endpoint, "test-version"),
            requestHandler = handler,
            clientAccessInvalidations = invalidations,
            eventAuthorizer = { true },
        )

        try {
            server.start()
            transport.connections.send(connection)
            connection.reads.send(
                HubFrameCodec.encode(
                    HubProtocolCodec.encodeRequest(
                        HubRequest(
                            id = "request-1",
                            method = HubMethod.LIST_ACCOUNTS,
                            clientId = "cli-1",
                            clientType = HubClientType.CLI,
                        ),
                    ),
                ),
            )
            withTimeout(5_000) { connection.writes.receive() }
            connection.reads.send(
                HubFrameCodec.encode(
                    HubProtocolCodec.encodeRequest(
                        HubRequest(
                            id = "request-2",
                            method = HubMethod.PING,
                            clientId = "untrusted-overwrite",
                            clientType = HubClientType.OTHER,
                        ),
                    ),
                ),
            )
            withTimeout(5_000) { connection.writes.receive() }

            invalidations.emit(DesktopClientAccessInvalidation(clientType = HubClientType.CLI))
            withTimeout(5_000) { connection.closed.await() }
        } finally {
            server.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun `events reauthorize subscriptions before delivery`() = runBlocking {
        val directory = Files.createTempDirectory("twofac-hub-event-auth-test")
        val transport = TestHubTransport()
        val connection = TestHubConnection()
        val accountEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        var authorized = true
        val handler = DesktopHubRequestHandler { request ->
            HubResponse(
                id = request.id,
                method = request.method,
                result = JsonPrimitive(true),
                clientId = request.clientId,
            )
        }
        val server = DesktopHubServer(
            transport = transport,
            discoveryWriter = DesktopHubDiscoveryWriter(directory, transport.endpoint, "test-version"),
            requestHandler = handler,
            accountEvents = accountEvents,
            eventAuthorizer = { authorized },
        )

        try {
            server.start()
            transport.connections.send(connection)
            connection.reads.send(
                HubFrameCodec.encode(
                    HubProtocolCodec.encodeRequest(
                        HubRequest(
                            id = "subscribe-1",
                            method = HubMethod.SUBSCRIBE,
                            params = HubProtocolCodec.encodePayload(
                                HubSubscribeParams(events = listOf(HubMethod.ACCOUNTS_CHANGED)),
                                HubSubscribeParams.serializer(),
                            ),
                            clientId = "browser-1",
                            clientType = HubClientType.CHROME_EXTENSION,
                            sessionToken = "token",
                        ),
                    ),
                ),
            )
            withTimeout(5_000) { connection.writes.receive() }

            authorized = false
            accountEvents.emit(Unit)
            withTimeout(5_000) { connection.closed.await() }
        } finally {
            server.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun `unix transport rejects a second active bind without deleting it`() = runBlocking {
        if (System.getProperty("os.name").lowercase().contains("windows")) return@runBlocking
        val directory = Files.createTempDirectory("twofac-hub-bind-test")
        val socket = directory.resolve("hub.sock")
        val endpoint = DesktopHubEndpoint(socket.toString(), directory, socket, directory)
        val first = UnixDomainHubTransport(endpoint)
        val second = UnixDomainHubTransport(endpoint)
        first.prepare()
        try {
            val failure = runCatching {
                second.prepare()
                Unit
            }.exceptionOrNull()
            assertNotNull(failure)
            assertTrue(failure is HubAlreadyRunningException)
            assertTrue(socket.exists(), "the active instance's socket must not be removed")
        } finally {
            second.close()
            first.close()
            directory.deleteRecursively()
        }
    }
}

private class TestHubTransport : HubTransport {
    override val endpoint: String = "test-endpoint"
    val connections = Channel<HubConnection>(1)

    override fun prepare() = Unit

    override suspend fun accept(): HubConnection = connections.receive()

    override fun close() {
        connections.close()
    }
}

private class TestHubConnection : HubConnection {
    override val peerDescription: String = "uid=test"
    val reads = Channel<ByteArray>(1)
    val writes = Channel<ByteArray>(1)
    val closed = CompletableDeferred<Unit>()

    override suspend fun readChunk(): ByteArray? = reads.receiveCatching().getOrNull()

    override suspend fun write(bytes: ByteArray) {
        writes.send(bytes)
    }

    override fun close() {
        reads.close()
        writes.close()
        closed.complete(Unit)
    }
}
