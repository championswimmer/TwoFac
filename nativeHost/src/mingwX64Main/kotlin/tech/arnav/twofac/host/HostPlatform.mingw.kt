package tech.arnav.twofac.host

import ca.gosyer.appdirs.AppDirsException
import kotlin.concurrent.AtomicInt
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import platform.posix.memset
import platform.windows.CREATE_NO_WINDOW
import platform.windows.CSIDL_LOCAL_APPDATA
import platform.windows.CloseHandle
import platform.windows.CreateEventW
import platform.windows.DWORDVar
import platform.windows.CreateFileW
import platform.windows.CreateProcessW
import platform.windows.ERROR_BROKEN_PIPE
import platform.windows.ERROR_INSUFFICIENT_BUFFER
import platform.windows.ERROR_IO_PENDING
import platform.windows.FALSE
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.FILE_ATTRIBUTE_REPARSE_POINT
import platform.windows.FILE_FLAG_OVERLAPPED
import platform.windows.FILE_SHARE_DELETE
import platform.windows.FILE_SHARE_READ
import platform.windows.FILE_SHARE_WRITE
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.GetCurrentProcess
import platform.windows.GetFileAttributesW
import platform.windows.GetLastError
import platform.windows.GetLengthSid
import platform.windows.GetModuleFileNameW
import platform.windows.GetNamedPipeServerProcessId
import platform.windows.GetOverlappedResult
import platform.windows.GetProcessId
import platform.windows.GetStdHandle
import platform.windows.GetTokenInformation
import platform.windows.HANDLE
import platform.windows.HANDLEVar
import platform.windows.INFINITE
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.MAX_PATH
import platform.windows.OVERLAPPED
import platform.windows.OPEN_EXISTING
import platform.windows.OpenProcess
import platform.windows.OpenProcessToken
import platform.windows.PROCESS_QUERY_LIMITED_INFORMATION
import platform.windows.PROCESS_INFORMATION
import platform.windows.ReadFile
import platform.windows.SECURITY_IDENTIFICATION
import platform.windows.SECURITY_SQOS_PRESENT
import platform.windows.SHGetFolderPathW
import platform.windows.STARTUPINFOW
import platform.windows.STD_INPUT_HANDLE
import platform.windows.STD_OUTPUT_HANDLE
import platform.windows.Sleep
import platform.windows.TOKEN_QUERY
import platform.windows.TOKEN_USER
import platform.windows.WaitForSingleObject
import platform.windows.WAIT_OBJECT_0
import platform.windows.WriteFile
import platform.windows.CancelIoEx
import tech.arnav.twofac.lib.hub.DesktopHubDescriptor

private const val IO_CHUNK_SIZE = 64 * 1024
private const val MAX_DESCRIPTOR_SIZE = 64 * 1024
private const val SID_REVISION = 1
private const val TOKEN_USER_INFORMATION_CLASS = 1
private const val HOST_EXECUTABLE_NAME = "twofac-native-host.exe"
private const val CLI_EXECUTABLE_NAME = "2fac.exe"
private const val DESKTOP_EXECUTABLE_NAME = "TwoFac.exe"

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformDescriptorPath(): String? = memScoped {
    // AppDirs defaults to roaming=false, matching Desktop's local AppData path.
    val appData = allocArray<UShortVar>(MAX_PATH)
    val result = SHGetFolderPathW(null, CSIDL_LOCAL_APPDATA, null, 0u, appData)
    if (result != 0) {
        throw AppDirsException("Unable to resolve Windows local AppData directory (HRESULT $result)")
    }
    val path = appData.toKString()
    if (path.isBlank()) throw AppDirsException("Windows roaming AppData directory is blank")
    "${path.trimEnd('\\')}\\tech.arnav\\TwoFac\\desktop-hub.json"
}

private inline fun <T> locked(lock: AtomicInt, block: () -> T): T {
    while (!lock.compareAndSet(0, 1)) Sleep(1u)
    return try {
        block()
    } finally {
        lock.value = 0
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual object HostPlatform {
    actual fun readStdin(): ByteArray? {
        val handle = GetStdHandle(STD_INPUT_HANDLE)
        if (invalidHandle(handle)) {
            hostError("stdin is unavailable")
            return null
        }
        return readSynchronous(handle, reportErrors = true)
    }

    actual fun writeStdout(bytes: ByteArray): Boolean =
        writeSynchronous(GetStdHandle(STD_OUTPUT_HANDLE), bytes).also { written ->
            if (!written) hostError("stdout write failed")
        }

    actual fun readDescriptor(path: String): ByteArray? = memScoped {
        val handle = CreateFileW(
            path,
            GENERIC_READ,
            (FILE_SHARE_READ or FILE_SHARE_WRITE or FILE_SHARE_DELETE).toUInt(),
            null,
            OPEN_EXISTING.toUInt(),
            FILE_ATTRIBUTE_NORMAL.toUInt(),
            null,
        )
        if (invalidHandle(handle)) return@memScoped null

        try {
            val chunks = mutableListOf<ByteArray>()
            var total = 0
            while (true) {
                val chunk = readSynchronous(handle) ?: break
                if (chunk.isEmpty()) continue
                total += chunk.size
                if (total > MAX_DESCRIPTOR_SIZE) return@memScoped null
                chunks += chunk
            }
            ByteArray(total).also { result ->
                var offset = 0
                chunks.forEach { chunk ->
                    chunk.copyInto(result, offset)
                    offset += chunk.size
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            CloseHandle(handle)
        }
    }

    actual fun connect(descriptor: DesktopHubDescriptor): HostConnection? {
        val currentSid = currentUserSid() ?: return null
        if (!isExpectedPipeEndpoint(descriptor.endpoint, sidToString(currentSid) ?: return null)) return null
        if (descriptor.pid <= 0 || descriptor.pid > UInt.MAX_VALUE.toLong()) return null

        return memScoped {
            val handle = CreateFileW(
                descriptor.endpoint,
                GENERIC_READ or GENERIC_WRITE.toUInt(),
                0u,
                null,
                OPEN_EXISTING.toUInt(),
                (
                    FILE_FLAG_OVERLAPPED or
                        SECURITY_SQOS_PRESENT or
                        SECURITY_IDENTIFICATION
                    ).toUInt(),
                null,
            )
            if (invalidHandle(handle)) return@memScoped null
            val pipeHandle = handle ?: return@memScoped null

            val accepted = validatePipeServer(pipeHandle, descriptor.pid.toUInt())
            if (!accepted) {
                CloseHandle(handle)
                return@memScoped null
            }
            WindowsPipeConnection(pipeHandle)
        }
    }

    actual fun desktopPath(): String? {
        val hostPath = processImagePath() ?: return null
        return desktopSiblingPath(hostPath)?.let(::validateDesktopExecutable)
    }

    actual fun cliDesktopPath(): String? {
        val cliPath = processImagePath() ?: return null
        return cliDesktopSiblingPath(cliPath)?.let(::validateDesktopExecutable)
    }

    actual fun launchDesktop(path: String): Boolean = launchTrustedSibling(path, desktopPath())

    actual fun launchCliDesktop(path: String): Boolean = launchTrustedSibling(path, cliDesktopPath())

    private fun launchTrustedSibling(path: String, trustedPath: String?): Boolean = memScoped {
        val fixedPath = trustedPath ?: return@memScoped false
        if (!fixedPath.equals(path, ignoreCase = true)) return@memScoped false
        val separator = fixedPath.lastIndexOf('\\')
        if (separator < 0) return@memScoped false

        val startup = alloc<STARTUPINFOW>()
        memset(startup.ptr, 0, sizeOf<STARTUPINFOW>().toULong())
        startup.cb = sizeOf<STARTUPINFOW>().toUInt()
        val process = alloc<PROCESS_INFORMATION>()
        val launched = CreateProcessW(
            fixedPath,
            null,
            null,
            null,
            FALSE,
            CREATE_NO_WINDOW.toUInt(),
            null,
            fixedPath.substring(0, separator),
            startup.ptr,
            process.ptr,
        ) != 0
        if (launched) {
            CloseHandle(process.hThread)
            CloseHandle(process.hProcess)
        }
        launched
    }

    private fun validatePipeServer(pipe: HANDLE?, pid: UInt): Boolean {
        if (invalidHandle(pipe)) return false
        val serverPid = memScoped {
            val value = alloc<DWORDVar>()
            if (GetNamedPipeServerProcessId(pipe, value.ptr) == 0) return@memScoped null
            value.value
        } ?: return false
        if (serverPid != pid) return false

        val process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION.toUInt(), FALSE, pid)
        if (invalidHandle(process)) return false
        return try {
            if (GetProcessId(process) != pid) return false
            val current = currentUserSid() ?: return false
            val server = tokenSid(process) ?: return false
            current.contentEquals(server)
        } finally {
            CloseHandle(process)
        }
    }

    private fun currentUserSid(): ByteArray? = tokenSid(GetCurrentProcess())

    private fun tokenSid(process: HANDLE?): ByteArray? = memScoped {
        val token = alloc<HANDLEVar>()
        if (OpenProcessToken(process, TOKEN_QUERY.toUInt(), token.ptr) == 0) return@memScoped null
        try {
            readTokenSid(token.value)
        } finally {
            CloseHandle(token.value)
        }
    }

    private fun readTokenSid(token: HANDLE?): ByteArray? = memScoped {
        if (invalidHandle(token)) return@memScoped null
        val required = alloc<DWORDVar>()
        if (GetTokenInformation(token, TOKEN_USER_INFORMATION_CLASS.toUInt(), null, 0u, required.ptr) != 0 ||
            GetLastError() != ERROR_INSUFFICIENT_BUFFER.toUInt()
        ) {
            return@memScoped null
        }
        val capacity = required.value.toInt()
        if (capacity <= 0) return@memScoped null
        val tokenUserBuffer = allocArray<ByteVar>(capacity)
        if (GetTokenInformation(
                token,
                TOKEN_USER_INFORMATION_CLASS.toUInt(),
                tokenUserBuffer,
                required.value,
                required.ptr,
            ) == 0
        ) {
            return@memScoped null
        }
        val sid = tokenUserBuffer.reinterpret<TOKEN_USER>().pointed.User.Sid ?: return@memScoped null
        val length = GetLengthSid(sid).toInt()
        if (length <= 0) return@memScoped null
        ByteArray(length).also { bytes ->
            bytes.usePinned { pinned -> memcpy(pinned.addressOf(0), sid, length.toULong()) }
        }
    }

    private fun processImagePath(): String? = memScoped {
        var capacity = 1024
        repeat(4) {
            val buffer = allocArray<UShortVar>(capacity)
            val written = GetModuleFileNameW(null, buffer, capacity.toUInt()).toInt()
            if (written == 0) return@memScoped null
            if (written < capacity - 1) return@memScoped buffer.toKString()
            capacity *= 2
        }
        null
    }
}

@OptIn(ExperimentalForeignApi::class)
private class WindowsPipeConnection(private val pipe: HANDLE) : HostConnection {
    private val stateLock = AtomicInt(0)
    private val writeLock = AtomicInt(0)
    private var closed = false
    private var closeFinished = false
    private var activeOperations = 0

    override fun read(): ByteArray? = withOverlappedOperation { event, overlapped, transferred ->
        val result = ByteArray(IO_CHUNK_SIZE)
        result.usePinned { pinned ->
            val started = locked(stateLock) {
                if (closed) return@locked false
                activeOperations++
                val completed = ReadFile(
                    pipe,
                    pinned.addressOf(0),
                    result.size.toUInt(),
                    transferred,
                    overlapped,
                ) != 0
                if (!completed && GetLastError() != ERROR_IO_PENDING.toUInt()) {
                    activeOperations--
                    false
                } else {
                    true
                }
            }
            if (!started) return@withOverlappedOperation null
            try {
                if (!waitAndCollect(event, overlapped, transferred)) null
                else if (transferred.pointed.value == 0u) null
                else result.copyOf(transferred.pointed.value.toInt())
            } finally {
                finishOperation()
            }
        }
    }

    override fun write(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return locked(stateLock) { !closed }
        return locked(writeLock) {
            bytes.usePinned { pinned ->
                var offset = 0
                while (offset < bytes.size) {
                    val count = minOf(IO_CHUNK_SIZE, bytes.size - offset)
                    val wrote = withOverlappedOperation { event, overlapped, transferred ->
                        val started = locked(stateLock) {
                            if (closed) return@locked false
                            activeOperations++
                            val completed = WriteFile(
                                pipe,
                                pinned.addressOf(offset),
                                count.toUInt(),
                                transferred,
                                overlapped,
                            ) != 0
                            if (!completed && GetLastError() != ERROR_IO_PENDING.toUInt()) {
                                activeOperations--
                                false
                            } else {
                                true
                            }
                        }
                        if (!started) return@withOverlappedOperation 0
                        try {
                            if (waitAndCollect(event, overlapped, transferred)) {
                                transferred.pointed.value.toInt()
                            } else {
                                0
                            }
                        } finally {
                            finishOperation()
                        }
                    }
                    if (wrote == null || wrote <= 0 || wrote > count) return@locked false
                    offset += wrote
                }
                true
            }
        }
    }

    override fun close() {
        val owner = locked(stateLock) {
            if (closed) false else {
                closed = true
                CancelIoEx(pipe, null)
                true
            }
        }
        if (!owner) {
            while (!locked(stateLock) { closeFinished }) Sleep(1u)
            return
        }

        while (true) {
            val idle = locked(stateLock) { activeOperations == 0 }
            if (idle) break
            Sleep(1u)
        }
        CloseHandle(pipe)
        locked(stateLock) { closeFinished = true }
    }

    private fun finishOperation() {
        locked(stateLock) { activeOperations-- }
    }

    private fun <T> withOverlappedOperation(
        block: (HANDLE?, CPointer<OVERLAPPED>, CPointer<DWORDVar>) -> T,
    ): T? = memScoped {
        val event = CreateEventW(null, 1, 0, null) ?: return@memScoped null
        try {
            val overlapped = alloc<OVERLAPPED>()
            memset(overlapped.ptr, 0, sizeOf<OVERLAPPED>().toULong())
            overlapped.hEvent = event
            block(event, overlapped.ptr, alloc<DWORDVar>().ptr)
        } finally {
            CloseHandle(event)
        }
    }

    private fun waitAndCollect(
        event: HANDLE?,
        overlapped: CPointer<OVERLAPPED>,
        transferred: CPointer<DWORDVar>,
    ): Boolean {
        if (WaitForSingleObject(event, INFINITE) != WAIT_OBJECT_0) return false
        return GetOverlappedResult(pipe, overlapped, transferred, FALSE) != 0
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readSynchronous(handle: HANDLE?, reportErrors: Boolean = false): ByteArray? {
    if (invalidHandle(handle)) return null
    val buffer = ByteArray(IO_CHUNK_SIZE)
    return memScoped {
        val count = alloc<DWORDVar>()
        val success = buffer.usePinned { pinned ->
            ReadFile(handle, pinned.addressOf(0), buffer.size.toUInt(), count.ptr, null)
        }
        when {
            success != 0 -> if (count.value == 0u) {
                null
            } else buffer.copyOf(count.value.toInt())
            GetLastError() == ERROR_BROKEN_PIPE.toUInt() -> null
            else -> {
                if (reportErrors) hostError("stdin read failed with Windows error ${GetLastError()}")
                null
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun writeSynchronous(handle: HANDLE?, bytes: ByteArray): Boolean {
    if (invalidHandle(handle)) return false
    if (bytes.isEmpty()) return true
    return bytes.usePinned { pinned ->
        memScoped {
            var offset = 0
            val count = alloc<DWORDVar>()
            while (offset < bytes.size) {
                count.value = 0u
                val size = minOf(IO_CHUNK_SIZE, bytes.size - offset).toUInt()
                if (WriteFile(handle, pinned.addressOf(offset), size, count.ptr, null) == 0) return@memScoped false
                if (count.value == 0u || count.value > size) return@memScoped false
                offset += count.value.toInt()
            }
            true
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun validateDesktopExecutable(path: String): String? {
    val attributes = GetFileAttributesW(path)
    if (attributes == INVALID_FILE_ATTRIBUTES) return null
    if ((attributes and FILE_ATTRIBUTE_DIRECTORY.toUInt()) != 0u ||
        (attributes and FILE_ATTRIBUTE_REPARSE_POINT.toUInt()) != 0u
    ) {
        return null
    }
    return path
}

@OptIn(ExperimentalForeignApi::class)
private fun invalidHandle(handle: HANDLE?): Boolean =
    handle == null || handle == INVALID_HANDLE_VALUE

internal fun desktopSiblingPath(hostPath: String): String? {
    val separator = hostPath.lastIndexOf('\\')
    if (separator <= 0) return null
    val fileName = hostPath.substring(separator + 1)
    if (!fileName.equals(HOST_EXECUTABLE_NAME, ignoreCase = true)) return null
    return "${hostPath.substring(0, separator)}\\$DESKTOP_EXECUTABLE_NAME"
}

private fun cliDesktopSiblingPath(cliPath: String): String? {
    val separator = cliPath.lastIndexOf('\\')
    if (separator <= 0) return null
    val fileName = cliPath.substring(separator + 1)
    if (!fileName.equals(CLI_EXECUTABLE_NAME, ignoreCase = true)) return null
    return "${cliPath.substring(0, separator)}\\$DESKTOP_EXECUTABLE_NAME"
}

internal fun isExpectedPipeEndpoint(endpoint: String, currentSid: String): Boolean =
    endpoint.equals("\\\\.\\pipe\\tech.arnav.twofac.hub.$currentSid", ignoreCase = true)

internal fun sidToString(sid: ByteArray): String? {
    if (sid.size < 8 || sid[0].toInt() != SID_REVISION) return null
    val subAuthorityCount = sid[1].toInt() and 0xff
    if (subAuthorityCount > 15 || sid.size != 8 + subAuthorityCount * 4) return null

    var authority = 0L
    for (index in 2..7) authority = (authority shl 8) or (sid[index].toLong() and 0xff)
    return buildString {
        append("S-")
        append(SID_REVISION)
        append('-')
        append(authority)
        repeat(subAuthorityCount) { index ->
            val offset = 8 + index * 4
            var subAuthority = 0L
            repeat(4) { byte ->
                subAuthority = subAuthority or ((sid[offset + byte].toLong() and 0xff) shl (byte * 8))
            }
            append('-')
            append(subAuthority)
        }
    }
}
