package tech.arnav.twofac.host

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.reinterpret
import platform.posix.EINTR
import platform.posix.O_NOFOLLOW
import platform.posix.O_NONBLOCK
import platform.posix.O_RDONLY
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.S_IFSOCK
import platform.posix.S_IRWXG
import platform.posix.S_IRWXO
import platform.posix.STDIN_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix.errno
import platform.posix.fstat
import platform.posix.getuid
import platform.posix.lstat
import platform.posix.open
import platform.posix.read
import platform.posix.shutdown
import platform.posix.stat
import platform.posix.write
import tech.arnav.twofac.host.unix.twofac_connect_unix
import tech.arnav.twofac.host.unix.twofac_current_executable
import tech.arnav.twofac.host.unix.twofac_launch_desktop
import tech.arnav.twofac.host.unix.twofac_peer_matches_current_user
import tech.arnav.twofac.lib.hub.DesktopHubDescriptor

internal actual fun platformDescriptorPath(): String? = null

@OptIn(ExperimentalForeignApi::class)
internal actual object HostPlatform {
    actual fun readStdin(): ByteArray? = readFd(STDIN_FILENO, CHUNK_BYTES)

    actual fun writeStdout(bytes: ByteArray): Boolean = writeFd(STDOUT_FILENO, bytes)

    actual fun readDescriptor(path: String): ByteArray? = memScoped {
        val fd = open(path, O_RDONLY or O_NOFOLLOW or O_NONBLOCK)
        if (fd < 0) return@memScoped null
        try {
            val metadata = alloc<stat>()
            if (fstat(fd, metadata.ptr) != 0 ||
                metadata.st_mode.toInt() and S_IFMT != S_IFREG ||
                metadata.st_uid.toULong() != getuid().toULong() ||
                metadata.st_mode.toInt() and (S_IRWXG or S_IRWXO) != 0 ||
                metadata.st_size < 0 ||
                metadata.st_size > MAX_DESCRIPTOR_BYTES
            ) {
                return@memScoped null
            }
            val result = ByteArray(metadata.st_size.toInt())
            var offset = 0
            while (offset < result.size) {
                val count = result.usePinned {
                    read(fd, it.addressOf(offset), (result.size - offset).convert())
                }
                if (count == 0L) return@memScoped null
                if (count < 0L) {
                    if (errno == EINTR) continue
                    return@memScoped null
                }
                offset += count.toInt()
            }
            val extra = alloc<ByteVar>()
            if (read(fd, extra.ptr, 1.convert()) != 0L) null else result
        } finally {
            platform.posix.close(fd)
        }
    }

    actual fun connect(descriptor: DesktopHubDescriptor): HostConnection? = memScoped {
        val endpoint = canonicalEndpoint(descriptor.endpoint) ?: return@memScoped null
        val expected = expectedSocketPath()?.let(::canonicalPath) ?: return@memScoped null
        if (endpoint != expected) return@memScoped null

        val socketMetadata = alloc<stat>()
        if (lstat(endpoint, socketMetadata.ptr) != 0 ||
            socketMetadata.st_mode.toInt() and S_IFMT != S_IFSOCK ||
            socketMetadata.st_uid.toULong() != getuid().toULong() ||
            socketMetadata.st_mode.toInt() and (S_IRWXG or S_IRWXO) != 0
        ) {
            return@memScoped null
        }
        val directory = parentPath(endpoint) ?: return@memScoped null
        val directoryMetadata = alloc<stat>()
        if (lstat(directory, directoryMetadata.ptr) != 0 ||
            directoryMetadata.st_uid.toULong() != getuid().toULong() ||
            directoryMetadata.st_mode.toInt() and (S_IRWXG or S_IRWXO) != 0
        ) {
            return@memScoped null
        }

        val fd = twofac_connect_unix(endpoint)
        if (fd < 0 || twofac_peer_matches_current_user(fd) == 0) {
            if (fd >= 0) platform.posix.close(fd)
            return@memScoped null
        }
        PosixHostConnection(fd)
    }

    actual fun desktopPath(): String? = desktopSibling(
        setOf("twofac-native-host", "twofac-native-host.kexe"),
    )

    actual fun cliDesktopPath(): String? = desktopSibling(setOf("2fac", "2fac.kexe"))

    actual fun launchDesktop(path: String): Boolean =
        path == desktopPath() && twofac_launch_desktop(path) != 0

    actual fun launchCliDesktop(path: String): Boolean =
        path == cliDesktopPath() && twofac_launch_desktop(path) != 0

    private fun desktopSibling(names: Set<String>): String? {
        val executable = posixCurrentExecutablePath()?.let(::canonicalPath) ?: return null
        if (executable.substringAfterLast('/') !in names || !isTrustedExecutable(executable)) return null
        val sibling = "${parentPath(executable) ?: return null}/TwoFac"
        if (!isTrustedExecutable(sibling)) return null
        val desktop = canonicalPath(sibling) ?: return null
        return desktop.takeIf { it == sibling && sameOwner(executable, it) }
    }
}

@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
private class PosixHostConnection(private var descriptor: Int) : HostConnection {
    private val closed = AtomicBoolean(false)

    override fun read(): ByteArray? = readFd(descriptor, CHUNK_BYTES)

    override fun write(bytes: ByteArray): Boolean = writeFd(descriptor, bytes)

    override fun close() {
        if (!closed.compareAndSet(expectedValue = false, newValue = true)) return
        val owned = descriptor
        descriptor = -1
        shutdown(owned, 2)
        platform.posix.close(owned)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readFd(fd: Int, limit: Int): ByteArray? {
    if (fd < 0) return null
    val buffer = ByteArray(limit)
    return buffer.usePinned { pinned ->
        loop@ while (true) {
            when (val count = read(fd, pinned.addressOf(0), limit.convert())) {
                0L -> return@usePinned null
                else -> if (count > 0) {
                    return@usePinned buffer.copyOf(count.toInt())
                } else if (errno != EINTR) {
                    return@usePinned null
                }
            }
        }
        @Suppress("UNREACHABLE_CODE") null
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun writeFd(fd: Int, bytes: ByteArray): Boolean {
    if (fd < 0) return false
    var offset = 0
    return bytes.usePinned { pinned ->
        while (offset < bytes.size) {
            val count = write(fd, pinned.addressOf(offset), (bytes.size - offset).convert())
            if (count > 0) offset += count.toInt()
            else if (count < 0 && errno == EINTR) continue
            else return@usePinned false
        }
        true
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun posixCurrentExecutablePath(): String? = memScoped {
    val buffer = ByteArray(4096)
    buffer.usePinned {
        val length = twofac_current_executable(it.addressOf(0), buffer.size.convert())
        if (length <= 0) null else buffer.decodeToString(0, length.toInt())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun canonicalPath(path: String): String? = platform.posix.realpath(path, null)?.let { resolved ->
    try {
        resolved.toKString()
    } finally {
        platform.posix.free(resolved)
    }
}

private fun canonicalEndpoint(path: String): String? =
    path.takeIf { it.isNotBlank() && it.startsWith('/') }?.let(::canonicalPath)

@OptIn(ExperimentalForeignApi::class)
private fun isTrustedExecutable(path: String): Boolean = memScoped {
    val metadata = alloc<stat>()
    lstat(path, metadata.ptr) == 0 &&
        metadata.st_mode.toInt() and S_IFMT == S_IFREG &&
        (metadata.st_uid.toULong() == getuid().toULong() || metadata.st_uid.toULong() == 0uL) &&
        metadata.st_mode.toInt() and 0b010010 == 0 &&
        metadata.st_mode.toInt() and 0b001001001 != 0
}

@OptIn(ExperimentalForeignApi::class)
private fun sameOwner(first: String, second: String): Boolean = memScoped {
    val firstMetadata = alloc<stat>()
    val secondMetadata = alloc<stat>()
    lstat(first, firstMetadata.ptr) == 0 &&
        lstat(second, secondMetadata.ptr) == 0 &&
        firstMetadata.st_uid.toULong() == secondMetadata.st_uid.toULong()
}

private fun parentPath(path: String): String? = path.substringBeforeLast('/', "").ifEmpty { null }

internal expect fun expectedSocketPath(): String?

private const val CHUNK_BYTES = 16 * 1024
private const val MAX_DESCRIPTOR_BYTES = 64L * 1024L
