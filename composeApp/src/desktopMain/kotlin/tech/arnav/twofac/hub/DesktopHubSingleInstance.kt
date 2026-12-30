package tech.arnav.twofac.hub

import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase.INVALID_HANDLE_VALUE
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import java.io.IOException
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.UUID

internal object DesktopHubSingleInstance {
    suspend fun requestFocus(endpoint: DesktopHubEndpoint): Boolean = withContext(Dispatchers.IO) {
        val payload = focusRequest()
        try {
            if (endpoint.socketPath != null) {
                focusUnix(endpoint, payload)
            } else {
                focusWindows(endpoint, payload)
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun focusRequest(): ByteArray = HubFrameCodec.encode(
        HubProtocolCodec.encodeRequest(
            HubRequest(
                id = UUID.randomUUID().toString(),
                method = HubMethod.PING,
                clientId = "desktop-instance",
            ),
        ),
    )

    private fun focusUnix(endpoint: DesktopHubEndpoint, payload: ByteArray): Boolean {
        SocketChannel.open(UnixDomainSocketAddress.of(endpoint.endpoint)).use { channel ->
            val output = ByteBuffer.wrap(payload)
            while (output.hasRemaining()) channel.write(output)
            return readAnyFrame(channel)
        }
    }

    private fun readAnyFrame(channel: SocketChannel): Boolean = Selector.open().use { selector ->
        channel.configureBlocking(false)
        channel.register(selector, SelectionKey.OP_READ)
        if (selector.select(3_000) == 0) return@use false
        val buffer = ByteBuffer.allocate(16 * 1024)
        channel.read(buffer) > 0
    }

    private fun focusWindows(endpoint: DesktopHubEndpoint, payload: ByteArray): Boolean {
        val pipe = Kernel32.INSTANCE.CreateFile(
            endpoint.endpoint,
            WinNT.GENERIC_READ or WinNT.GENERIC_WRITE,
            0,
            null,
            WinNT.OPEN_EXISTING,
            0,
            null,
        )
        if (INVALID_HANDLE_VALUE == pipe) {
            throw IOException("Existing Desktop Hub pipe is unavailable: ${Native.getLastError()}")
        }
        return try {
            val written = IntByReference()
            if (!Kernel32.INSTANCE.WriteFile(pipe, payload, payload.size, written, null) ||
                written.value != payload.size
            ) {
                return false
            }
            val response = ByteArray(16 * 1024)
            val read = IntByReference()
            Kernel32.INSTANCE.ReadFile(pipe, response, response.size, read, null) && read.value > 0
        } finally {
            Kernel32.INSTANCE.CloseHandle(pipe)
        }
    }
}
