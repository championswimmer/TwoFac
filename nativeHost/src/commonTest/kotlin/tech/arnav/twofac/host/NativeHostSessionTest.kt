package tech.arnav.twofac.host

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.arnav.twofac.lib.hub.DesktopHubDescriptor
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubFrameDecoder
import tech.arnav.twofac.lib.hub.HubEvent
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalAtomicApi::class)
class NativeHostSessionTest {
    @Test
    fun connectsLiveDevelopmentDesktopWithoutTrustedBundledSibling() = runBlocking {
        val io = FakeHostIo(
            descriptor = descriptor("/development/bin/TwoFac"),
            installedDesktop = null,
        )
        NativeHostSession(this, io).use { session ->
            session.handle(HubProtocolCodec.encodeRequest(HubRequest(id = "dev", method = HubMethod.LIST_ACCOUNTS)))
        }

        assertEquals(1, io.connectCalls)
        assertEquals(0, io.launchCalls)
    }

    @Test
    fun usesExistingConnectionBeforeAttemptingLaunch() = runBlocking {
        val io = FakeHostIo(
            descriptor = descriptor("/bundle/bin/TwoFac"),
            installedDesktop = "/bundle/bin/TwoFac",
        )
        NativeHostSession(this, io).use { session ->
            session.handle(launchRequest("running"))
        }

        assertEquals(1, io.connectCalls)
        assertEquals(0, io.launchCalls)
        assertEquals("DESKTOP_RUNNING", launchState(io.browserPayloads.single()))
    }

    @Test
    fun launchesOnlyMatchingSiblingAndReconnectsDuringBoundedRetry() = runBlocking {
        val trusted = "/bundle/bin/TwoFac"
        val io = FakeHostIo(installedDesktop = trusted)
        io.onLaunch = { io.descriptor = descriptor(trusted) }

        NativeHostSession(this, io, retryCount = 2, retryDelayMillis = 0).use { session ->
            session.handle(launchRequest("missing"))
        }

        assertEquals(trusted, io.launchedPath)
        assertEquals(1, io.launchCalls)
        assertEquals(1, io.connectCalls)
        assertEquals("DESKTOP_RUNNING", launchState(io.browserPayloads.single()))
    }

    @Test
    fun neverLaunchesDescriptorForDifferentExecutable() = runBlocking {
        val io = FakeHostIo(
            descriptor = descriptor("/untrusted/TwoFac"),
            installedDesktop = "/bundle/bin/TwoFac",
            connectSucceeds = false,
        )
        NativeHostSession(this, io, retryCount = 1, retryDelayMillis = 0).use { session ->
            session.handle(launchRequest("mismatch"))
        }

        assertEquals(0, io.launchCalls)
        val state = launchState(io.browserPayloads.single())
        assertEquals("DESKTOP_INSTALLED_NOT_RUNNING", state)
    }

    @Test
    fun closesConnectionReturnedAfterEofCancellationRace() = runBlocking {
        val returned = FakeConnection()
        val connectEntered = AtomicBoolean(false)
        val releaseConnect = AtomicBoolean(false)
        val io = FakeHostIo(
            descriptor = descriptor("/development/bin/TwoFac"),
            connection = returned,
        )
        io.onConnect = {
            connectEntered.store(true)
            while (!releaseConnect.load()) Unit
        }
        val session = NativeHostSession(this, io)
        val pending = launch {
            session.handle(HubProtocolCodec.encodeRequest(HubRequest(id = "race", method = HubMethod.PING)))
        }
        repeat(100) {
            if (connectEntered.load()) return@repeat
            delay(5)
        }
        assertTrue(connectEntered.load())

        session.close()
        releaseConnect.store(true)
        pending.join()

        assertTrue(returned.isClosed)
    }

    @Test
    fun relaysResponsesAndUnsolicitedEventsAsValidatedFrames() = runBlocking {
        val response = HubProtocolCodec.encodeResponse(
            HubResponse(id = "request", method = HubMethod.PING, result = Json.parseToJsonElement("{}")),
        )
        val event = HubProtocolCodec.encodeEvent(
            HubEvent(id = "event", method = HubMethod.VAULT_LOCKED),
        )
        val io = FakeHostIo(
            descriptor = descriptor("/development/bin/TwoFac"),
            connection = FakeConnection(HubFrameCodec.encode(response) + HubFrameCodec.encode(event)),
        )
        val session = NativeHostSession(this, io)
        try {
            session.handle(HubProtocolCodec.encodeRequest(HubRequest(id = "request", method = HubMethod.PING)))
            repeat(100) {
                if (io.browserPayloads.size == 2) return@repeat
                delay(5)
            }
            assertEquals(listOf("response", "event"), io.browserPayloads.map(::envelopeType))
        } finally {
            session.close()
        }
    }

    @Test
    fun offlinePingUsesNativeFramesWithoutInventingVaultData() = runBlocking {
        val io = FakeHostIo()
        NativeHostSession(this, io).use { session ->
            session.handle(HubProtocolCodec.encodeRequest(HubRequest(id = "offline", method = HubMethod.PING)))
        }

        val result = HubProtocolCodec.decodeResponse(io.browserPayloads.single()).result?.jsonObject
            ?: error("Missing offline result")
        assertEquals(setOf("state", "canLaunchDesktop"), result.keys)
        assertEquals("DESKTOP_NOT_INSTALLED", result["state"]?.jsonPrimitive?.content)
        assertEquals("false", result["canLaunchDesktop"]?.jsonPrimitive?.content)
    }

    private fun launchRequest(id: String): ByteArray =
        """{"protocolVersion":"1.0","id":"$id","type":"request","method":"hub.launchDesktop"}"""
            .encodeToByteArray()

    private fun launchState(frame: ByteArray): String = Json.parseToJsonElement(frame.decodeToString())
        .jsonObject["result"]!!.jsonObject["state"]!!.jsonPrimitive.content

    private fun envelopeType(bytes: ByteArray): String = Json.parseToJsonElement(bytes.decodeToString())
        .jsonObject["type"]!!.jsonPrimitive.content

    private fun descriptor(executablePath: String) = DesktopHubDescriptor(
        desktopVersion = "1.0.0",
        executablePath = executablePath,
        endpoint = "/private/twofac/hub.sock",
        pid = 1234,
        updatedAtEpochMillis = 1,
    )
}

private class FakeHostIo(
    var descriptor: DesktopHubDescriptor? = null,
    private val installedDesktop: String? = null,
    private val connectSucceeds: Boolean = true,
    private val connection: HostConnection = FakeConnection(),
) : NativeHostIo {
    val stdout = mutableListOf<ByteArray>()
    var browserPayloads: List<ByteArray> = emptyList()
    var connectCalls = 0
    var launchCalls = 0
    var launchedPath: String? = null
    var onLaunch: () -> Unit = {}
    var onConnect: () -> Unit = {}

    override fun readStdin(): ByteArray? = null

    override fun writeStdout(bytes: ByteArray): Boolean {
        stdout += bytes
        browserPayloads = HubFrameDecoder().let { decoder ->
            stdout.flatMap { decoder.append(it) }
        }
        return true
    }

    override fun readDescriptor(path: String): ByteArray? =
        descriptor?.let(DesktopHubDescriptorCodec::encode)

    override fun connect(descriptor: DesktopHubDescriptor): HostConnection? {
        connectCalls++
        onConnect()
        return if (connectSucceeds) connection else null
    }

    override fun desktopPath(): String? = installedDesktop

    override fun launchDesktop(path: String): Boolean {
        launchCalls++
        launchedPath = path
        onLaunch()
        return true
    }
}

@OptIn(ExperimentalAtomicApi::class)
private class FakeConnection(private var scriptedRead: ByteArray? = null) : HostConnection {
    private val closed = AtomicBoolean(false)
    val isClosed: Boolean get() = closed.load()

    override fun read(): ByteArray? {
        scriptedRead?.let {
            scriptedRead = null
            return it
        }
        while (!closed.load()) Unit
        return null
    }

    override fun write(bytes: ByteArray): Boolean = true

    override fun close() {
        closed.store(true)
    }
}
