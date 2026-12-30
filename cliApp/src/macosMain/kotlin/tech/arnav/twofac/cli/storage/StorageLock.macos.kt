package tech.arnav.twofac.cli.storage

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.io.files.Path
import platform.posix.F_SETLK
import platform.posix.F_SETLKW
import platform.posix.F_UNLCK
import platform.posix.F_WRLCK
import platform.posix.O_CREAT
import platform.posix.O_EXCL
import platform.posix.O_RDWR
import platform.posix.O_WRONLY
import platform.posix.SEEK_SET
import platform.posix.close
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.open

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun <T> withStorageFileLock(
    lockPath: Path,
    block: suspend () -> T,
): T {
    val descriptor = open(lockPath.toString(), O_RDWR or O_CREAT, 0x180)
    if (descriptor == -1) error("Unable to open storage lock $lockPath (errno $errno)")

    try {
        updateLock(descriptor, F_WRLCK, "acquire", lockPath)
    } catch (failure: Throwable) {
        close(descriptor)
        throw failure
    }
    return try {
        block()
    } finally {
        try {
            updateLock(descriptor, F_UNLCK, "release", lockPath)
        } finally {
            close(descriptor)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun createPrivateStorageTemp(path: Path) {
    val descriptor = open(path.toString(), O_WRONLY or O_CREAT or O_EXCL, 0x180)
    if (descriptor == -1) error("Unable to create private storage temp $path (errno $errno)")
    close(descriptor)
}

@OptIn(ExperimentalForeignApi::class)
private fun updateLock(descriptor: Int, lockType: Int, operation: String, lockPath: Path) {
    val result = memScoped {
        val record = alloc<flock>()
        record.l_type = lockType.toShort()
        record.l_whence = SEEK_SET.toShort()
        record.l_start = 0
        record.l_len = 0
        fcntl(descriptor, if (lockType == F_UNLCK) F_SETLK else F_SETLKW, record.ptr)
    }
    if (result == -1) error("Unable to $operation storage lock $lockPath (errno $errno)")
}
