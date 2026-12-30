package tech.arnav.twofac.host

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import ca.gosyer.appdirs.AppDirs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tech.arnav.twofac.lib.hub.DesktopHubDescriptor
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubFrameDecoder
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubRequest

internal interface NativeHostIo {
    fun readStdin(): ByteArray?
    fun writeStdout(bytes: ByteArray): Boolean
    fun readDescriptor(path: String): ByteArray?
    fun connect(descriptor: DesktopHubDescriptor): HostConnection?
    fun desktopPath(): String?
    fun launchDesktop(path: String): Boolean
}

internal object PlatformHostIo : NativeHostIo {
    override fun readStdin() = HostPlatform.readStdin()
    override fun writeStdout(bytes: ByteArray) = HostPlatform.writeStdout(bytes)
    override fun readDescriptor(path: String) = HostPlatform.readDescriptor(path)
    override fun connect(descriptor: DesktopHubDescriptor) = HostPlatform.connect(descriptor)
    override fun desktopPath() = HostPlatform.desktopPath()
    override fun launchDesktop(path: String) = HostPlatform.launchDesktop(path)
}

internal expect fun platformDescriptorPath(): String?

internal object NativeHostPaths {
    private val appDirs = AppDirs {
        appName = "TwoFac"
        appAuthor = "tech.arnav"
        macOS.useSpaceBetweenAuthorAndApp = false
    }

    fun dataDirectory(): String = appDirs.getUserDataDir()
    fun descriptorPath(): String = platformDescriptorPath()
        ?: "${dataDirectory().trimEnd('/', '\\')}/desktop-hub.json"
}

@OptIn(ExperimentalAtomicApi::class)
internal class NativeHostSession(
    private val scope: CoroutineScope,
    private val io: NativeHostIo = PlatformHostIo,
    private val retryCount: Int = DEFAULT_RETRY_COUNT,
    private val retryDelayMillis: Long = DEFAULT_RETRY_DELAY_MILLIS,
) : AutoCloseable {
    private val connectionMutex = Mutex()
    private val stdoutMutex = Mutex()
    private var connection: HostConnection? = null
    private var readerJob: Job? = null
    private val closed = AtomicBoolean(false)

    suspend fun handle(payload: ByteArray) {
        when (val envelope = HostMessageCodec.decodeBrowserRequest(payload)) {
            is BrowserEnvelope.Launch -> handleLaunch(envelope.request)
            is BrowserEnvelope.Hub -> handleHub(envelope.request)
        }
    }

    private suspend fun handleLaunch(request: HostLaunchRequest) {
        val connected = ensureConnected(launchIfNeeded = true)
        val state = detectionState(connected)
        writeBrowser(HostMessageCodec.encodeLaunchResponse(request.id, state, canLaunchDesktop()))
    }

    private suspend fun handleHub(request: HubRequest) {
        if (ensureConnected()) {
            val active = currentConnection()
            if (active != null && writeConnection(active, HostMessageCodec.encodeHubRequest(request))) return
            closeConnection()
        }

        if (request.method == HubMethod.PING || request.method == HubMethod.GET_STATUS) {
            writeBrowser(HostMessageCodec.encodeOfflineResponse(request, detectionState(), canLaunchDesktop()))
        } else {
            writeBrowser(HostMessageCodec.encodeUnavailable(request))
        }
    }

    private suspend fun ensureConnected(launchIfNeeded: Boolean = false): Boolean =
        connectionMutex.withLock {
            if (closed.load()) return@withLock false
            if (connection != null) return@withLock true

            var descriptor = readDescriptor()
            if (connectDescriptor(descriptor)) return@withLock true

            if (!launchIfNeeded || !canLaunchDescriptor(descriptor)) return@withLock false
            val trustedDesktop = desktopPath() ?: return@withLock false
            if (!withContext(Dispatchers.IO) { io.launchDesktop(trustedDesktop) }) return@withLock false

            repeat(retryCount) {
                delay(retryDelayMillis)
                descriptor = readDescriptor()
                if (connectDescriptor(descriptor)) return@withLock true
            }
            false
        }

    private suspend fun readDescriptor(): DesktopHubDescriptor? = withContext(Dispatchers.IO) {
        val bytes = io.readDescriptor(NativeHostPaths.descriptorPath()) ?: return@withContext null
        try {
            DesktopHubDescriptorCodec.decode(bytes)
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun connectDescriptor(descriptor: DesktopHubDescriptor?): Boolean {
        val newConnection = descriptor?.let {
            withContext(Dispatchers.IO) { io.connect(it) }
        } ?: return false
        if (closed.load()) {
            newConnection.close()
            return false
        }
        connection = newConnection
        val relay = scope.launch(Dispatchers.IO) { relayDesktop(newConnection) }
        readerJob = relay
        if (closed.load()) {
            if (connection === newConnection) connection = null
            relay.cancel()
            newConnection.close()
            return false
        }
        return true
    }

    private suspend fun canLaunchDescriptor(descriptor: DesktopHubDescriptor?): Boolean {
        val trustedDesktop = desktopPath() ?: return false
        if (descriptor != null) return descriptor.executablePath == trustedDesktop
        val bytes = withContext(Dispatchers.IO) { io.readDescriptor(NativeHostPaths.descriptorPath()) }
        return bytes == null
    }

    private suspend fun canLaunchDesktop(): Boolean = canLaunchDescriptor(readDescriptor())

    private suspend fun desktopPath(): String? = withContext(Dispatchers.IO) { io.desktopPath() }

    private suspend fun detectionState(running: Boolean = false): DesktopHubDetectionState {
        if (running || currentConnection() != null) return DesktopHubDetectionState.DESKTOP_RUNNING
        if (desktopPath() != null || readDescriptor() != null || rawDescriptorExists()) {
            return DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING
        }
        return DesktopHubDetectionState.DESKTOP_NOT_INSTALLED
    }

    private suspend fun rawDescriptorExists(): Boolean = withContext(Dispatchers.IO) {
        io.readDescriptor(NativeHostPaths.descriptorPath()) != null
    }

    private suspend fun relayDesktop(active: HostConnection) {
        val decoder = HubFrameDecoder()
        try {
            while (true) {
                val chunk = active.read() ?: break
                for (payload in decoder.append(chunk)) {
                    if (!writeBrowser(HostMessageCodec.normalizeRelay(payload))) break
                }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Throwable) {
            // A malformed or closed IPC peer terminates only this relay.
        } finally {
            if (currentConnection() === active) closeConnection()
        }
    }

    private suspend fun writeConnection(active: HostConnection, payload: ByteArray): Boolean =
        withContext(Dispatchers.IO) { active.write(HubFrameCodec.encode(payload)) }

    private suspend fun writeBrowser(payload: ByteArray): Boolean = stdoutMutex.withLock {
        withContext(Dispatchers.IO) { io.writeStdout(HubFrameCodec.encode(payload)) }
    }

    private suspend fun currentConnection(): HostConnection? = connectionMutex.withLock {
        connection?.takeUnless { closed.load() }
    }

    private suspend fun closeConnection() {
        val active = connectionMutex.withLock {
            val current = connection
            connection = null
            current
        }
        active?.close()
    }

    override fun close() {
        if (!closed.compareAndSet(expectedValue = false, newValue = true)) return
        readerJob?.cancel()
        connection?.close()
        connection = null
    }

    private companion object {
        const val DEFAULT_RETRY_COUNT = 100
        const val DEFAULT_RETRY_DELAY_MILLIS = 100L
    }
}

internal suspend fun runNativeHost(io: NativeHostIo = PlatformHostIo) {
    coroutineScope {
        val stdinFinished = CompletableDeferred<Unit>()
        val requests = Channel<ByteArray>(capacity = REQUEST_QUEUE_CAPACITY)
        val session = NativeHostSession(this, io)
        val worker = launch {
            for (payload in requests) {
                try {
                    session.handle(payload)
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: Throwable) {
                    hostError("request processing failed: ${failure::class.simpleName ?: "unknown error"}")
                }
            }
        }

        launch(Dispatchers.IO) {
            val decoder = HubFrameDecoder()
            try {
                while (true) {
                    val chunk = io.readStdin() ?: break
                    for (payload in decoder.append(chunk)) {
                        requests.send(payload)
                    }
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Throwable) {
                hostError("native host stdin processing failed")
            } finally {
                stdinFinished.complete(Unit)
            }
        }

        try {
            stdinFinished.await()
        } finally {
            session.close()
            requests.close()
            worker.cancelAndJoin()
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun hostError(message: String) {
    platform.posix.fprintf(platform.posix.stderr, "twofac-native-host: %s\n", message)
    platform.posix.fflush(platform.posix.stderr)
}

fun main() {
    try {
        runBlocking { runNativeHost() }
    } catch (failure: Throwable) {
        hostError("native host terminated: ${failure::class.simpleName ?: "unknown error"}")
        throw failure
    }
}

private const val REQUEST_QUEUE_CAPACITY = 4
