package tech.arnav.twofac.hub

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Advapi32
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinBase.INVALID_HANDLE_VALUE
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

private const val PIPE_ACCESS_DUPLEX = 0x00000003
private const val PIPE_TYPE_BYTE = 0x00000000
private const val PIPE_READMODE_BYTE = 0x00000000
private const val PIPE_WAIT = 0x00000000
private const val PIPE_REJECT_REMOTE_CLIENTS = 0x00000008
private const val FILE_FLAG_FIRST_PIPE_INSTANCE = 0x00080000
private const val ERROR_PIPE_CONNECTED = 535
private const val ERROR_BROKEN_PIPE = 109
private const val SDDL_REVISION_1 = 1
private const val PIPE_BUFFER_SIZE = 64 * 1024
private const val PIPE_UNLIMITED_INSTANCES = 255

private interface WindowsPipeSecurity : StdCallLibrary {
    fun ConvertStringSecurityDescriptorToSecurityDescriptorW(
        stringSecurityDescriptor: WString,
        revision: Int,
        securityDescriptor: PointerByReference,
        descriptorLength: IntByReference?,
    ): Boolean

    fun ImpersonateNamedPipeClient(pipe: WinNT.HANDLE): Boolean
}

private val pipeSecurity: WindowsPipeSecurity by lazy {
    Native.load("Advapi32", WindowsPipeSecurity::class.java)
}

internal class WindowsNamedPipeHubTransport(
    private val hubEndpoint: DesktopHubEndpoint,
) : HubTransport {
    override val endpoint: String = hubEndpoint.endpoint
    private var activePipe: WinNT.HANDLE? = null
    private var securityDescriptor: Pointer? = null
    private lateinit var securityAttributes: WinBase.SECURITY_ATTRIBUTES

    override fun prepare() {
        val currentUser = Advapi32Util.getAccountByName(System.getProperty("user.name"))
        val sid = currentUser.sidString
        val descriptor = PointerByReference()
        if (!pipeSecurity.ConvertStringSecurityDescriptorToSecurityDescriptorW(
                WString("D:P(A;;GA;;;$sid)"),
                SDDL_REVISION_1,
                descriptor,
                null,
            )
        ) {
            throw IOException("Unable to create named-pipe security descriptor: ${Native.getLastError()}")
        }
        securityDescriptor = descriptor.value
        securityAttributes = WinBase.SECURITY_ATTRIBUTES().apply {
            dwLength = com.sun.jna.platform.win32.WinDef.DWORD(size().toLong())
            lpSecurityDescriptor = descriptor.value
            bInheritHandle = false
            write()
        }
        // Creating the first instance during preparation enforces squatting protection
        // before the accept loop can receive any data.
        activePipe = createPipe(firstInstance = true)
    }

    override suspend fun accept(): HubConnection = withContext(Dispatchers.IO) {
        val pipe = synchronized(this@WindowsNamedPipeHubTransport) {
            activePipe ?: createPipe(firstInstance = false).also { activePipe = it }
        }
        if (!Kernel32.INSTANCE.ConnectNamedPipe(pipe, null) && Native.getLastError() != ERROR_PIPE_CONNECTED) {
            Kernel32.INSTANCE.CloseHandle(pipe)
            synchronized(this@WindowsNamedPipeHubTransport) { if (activePipe === pipe) activePipe = null }
            throw IOException("Named pipe connection failed: ${Native.getLastError()}")
        }
        try {
            val peer = verifyCurrentUser(pipe)
            synchronized(this@WindowsNamedPipeHubTransport) {
                if (activePipe === pipe) activePipe = null
            }
            WindowsPipeConnection(pipe, peer)
        } catch (failure: Throwable) {
            Kernel32.INSTANCE.DisconnectNamedPipe(pipe)
            Kernel32.INSTANCE.CloseHandle(pipe)
            synchronized(this@WindowsNamedPipeHubTransport) { if (activePipe === pipe) activePipe = null }
            throw failure
        }
    }

    private fun createPipe(firstInstance: Boolean): WinNT.HANDLE {
        val openMode = PIPE_ACCESS_DUPLEX or if (firstInstance) FILE_FLAG_FIRST_PIPE_INSTANCE else 0
        val pipe = Kernel32.INSTANCE.CreateNamedPipe(
            endpoint,
            openMode,
            PIPE_TYPE_BYTE or PIPE_READMODE_BYTE or PIPE_WAIT or PIPE_REJECT_REMOTE_CLIENTS,
            PIPE_UNLIMITED_INSTANCES,
            PIPE_BUFFER_SIZE,
            PIPE_BUFFER_SIZE,
            0,
            securityAttributes,
        )
        if (INVALID_HANDLE_VALUE == pipe) {
            throw IOException("Unable to bind named pipe: ${Native.getLastError()}")
        }
        return pipe
    }

    private fun verifyCurrentUser(pipe: WinNT.HANDLE): String {
        if (!pipeSecurity.ImpersonateNamedPipeClient(pipe)) {
            throw IOException("Unable to impersonate named-pipe client")
        }
        try {
            val token = com.sun.jna.platform.win32.WinNT.HANDLEByReference()
            if (!Advapi32.INSTANCE.OpenThreadToken(
                    Kernel32.INSTANCE.GetCurrentThread(),
                    WinNT.TOKEN_QUERY,
                    true,
                    token,
                )
            ) {
                throw IOException("Unable to open pipe client token")
            }
            return try {
                val clientSid = Advapi32Util.getTokenAccount(token.value).sidString
                val currentSid = Advapi32Util.getAccountByName(System.getProperty("user.name")).sidString
                if (clientSid != currentSid) throw IOException("Rejected named-pipe client from another OS user")
                "sid=$clientSid"
            } finally {
                Kernel32.INSTANCE.CloseHandle(token.value)
            }
        } finally {
            Advapi32.INSTANCE.RevertToSelf()
        }
    }

    override fun close() {
        val pipe: WinNT.HANDLE?
        synchronized(this) {
            pipe = activePipe
            activePipe = null
        }
        pipe?.let {
            Kernel32.INSTANCE.DisconnectNamedPipe(it)
            Kernel32.INSTANCE.CloseHandle(it)
        }
        // The descriptor is allocated once for the process lifetime by Windows and is
        // reclaimed on process exit; active transport handles are closed above.
        securityDescriptor = null
    }
}

private class WindowsPipeConnection(
    private val pipe: WinNT.HANDLE,
    override val peerDescription: String,
) : HubConnection {
    private val writeMutex = Mutex()
    private var closed = false

    override suspend fun readChunk(): ByteArray? = withContext(Dispatchers.IO) {
        if (closed) return@withContext null
        val buffer = ByteArray(PIPE_BUFFER_SIZE)
        val read = IntByReference()
        if (Kernel32.INSTANCE.ReadFile(pipe, buffer, buffer.size, read, null)) {
            if (read.value == 0) null else buffer.copyOf(read.value)
        } else if (Native.getLastError() == ERROR_BROKEN_PIPE) {
            null
        } else {
            throw IOException("Named pipe read failed: ${Native.getLastError()}")
        }
    }

    override suspend fun write(bytes: ByteArray) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                var offset = 0
                while (offset < bytes.size) {
                    val count = IntByReference()
                    val chunk = bytes.copyOfRange(offset, bytes.size)
                    if (!Kernel32.INSTANCE.WriteFile(pipe, chunk, chunk.size, count, null)) {
                        throw IOException("Named pipe write failed: ${Native.getLastError()}")
                    }
                    if (count.value <= 0) throw IOException("Named pipe write made no progress")
                    offset += count.value
                }
                Kernel32.INSTANCE.FlushFileBuffers(pipe)
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        Kernel32.INSTANCE.DisconnectNamedPipe(pipe)
        Kernel32.INSTANCE.CloseHandle(pipe)
    }
}
