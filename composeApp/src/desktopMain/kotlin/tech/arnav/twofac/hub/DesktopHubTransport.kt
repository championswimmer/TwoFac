package tech.arnav.twofac.hub

import jdk.net.ExtendedSocketOptions
import jdk.net.UnixDomainPrincipal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

internal interface HubConnection : AutoCloseable {
    val peerDescription: String
    suspend fun readChunk(): ByteArray?
    suspend fun write(bytes: ByteArray)
}

internal interface HubTransport : AutoCloseable {
    val endpoint: String
    fun prepare()
    suspend fun accept(): HubConnection
}

internal class HubAlreadyRunningException : IOException("TwoFac Desktop Hub is already running")

internal class UnixDomainHubTransport(
    private val hubEndpoint: DesktopHubEndpoint,
) : HubTransport {
    override val endpoint: String = hubEndpoint.endpoint
    private var server: ServerSocketChannel? = null

    override fun prepare() {
        val socketPath = requireNotNull(hubEndpoint.socketPath)
        DesktopHubPaths.createPrivateDirectory(requireNotNull(hubEndpoint.runtimeDirectory))
        if (Files.exists(socketPath) && isReachable(socketPath)) {
            throw HubAlreadyRunningException()
        }
        Files.deleteIfExists(socketPath)
        val channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        try {
            channel.bind(UnixDomainSocketAddress.of(endpoint))
            Files.setPosixFilePermissions(socketPath, PosixFilePermissions.fromString("rw-------"))
            synchronized(this) { server = channel }
        } catch (failure: Throwable) {
            channel.close()
            Files.deleteIfExists(socketPath)
            throw failure
        }
    }

    override suspend fun accept(): HubConnection = withContext(Dispatchers.IO) {
        val currentServer = synchronized(this@UnixDomainHubTransport) {
            server ?: throw IOException("Unix hub transport is not prepared")
        }
        val socket = currentServer.accept()
        try {
            UnixHubConnection(socket, verifyPeer(socket))
        } catch (failure: Throwable) {
            socket.close()
            throw failure
        }
    }

    private fun verifyPeer(socket: SocketChannel): String {
        val principal = socket.getOption(ExtendedSocketOptions.SO_PEERCRED) as UnixDomainPrincipal
        val endpointOwner = Files.getOwner(requireNotNull(hubEndpoint.socketPath)).name
        if (principal.user().name != endpointOwner) {
            throw IOException("Rejected connection from another OS user")
        }
        return "uid=${principal.user().name}"
    }

    private fun isReachable(socketPath: java.nio.file.Path): Boolean = try {
        SocketChannel.open(UnixDomainSocketAddress.of(socketPath)).use { true }
    } catch (_: IOException) {
        false
    }

    override fun close() {
        val ownedServer = synchronized(this) {
            val current = server
            server = null
            current
        }
        ownedServer?.let {
            it.close()
            hubEndpoint.socketPath?.let(Files::deleteIfExists)
        }
    }
}

private class UnixHubConnection(
    private val channel: SocketChannel,
    override val peerDescription: String,
) : HubConnection {
    private val writeMutex = Mutex()

    override suspend fun readChunk(): ByteArray? = withContext(Dispatchers.IO) {
        val buffer = ByteBuffer.allocate(16 * 1024)
        when (val count = channel.read(buffer)) {
            -1 -> null
            0 -> ByteArray(0)
            else -> buffer.array().copyOf(count)
        }
    }

    override suspend fun write(bytes: ByteArray) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
            }
        }
    }

    override fun close() {
        channel.close()
    }
}

internal fun createHubTransport(endpoint: DesktopHubEndpoint): HubTransport =
    if (endpoint.socketPath != null) {
        UnixDomainHubTransport(endpoint)
    } else {
        WindowsNamedPipeHubTransport(endpoint)
    }
