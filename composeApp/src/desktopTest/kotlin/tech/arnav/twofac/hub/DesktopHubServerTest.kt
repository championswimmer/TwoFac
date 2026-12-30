package tech.arnav.twofac.hub

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubPingResult
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubResponse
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
