package tech.arnav.twofac.cli.storage

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.io.files.Path
import platform.windows.CREATE_NEW
import platform.windows.CloseHandle
import platform.windows.CreateFileW
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.FILE_SHARE_DELETE
import platform.windows.FILE_SHARE_READ
import platform.windows.FILE_SHARE_WRITE
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.LOCKFILE_EXCLUSIVE_LOCK
import platform.windows.LockFileEx
import platform.windows.OPEN_ALWAYS
import platform.windows.OVERLAPPED
import platform.windows.UnlockFileEx
import platform.posix.memset

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun <T> withStorageFileLock(
    lockPath: Path,
    block: suspend () -> T,
): T {
    val handle = CreateFileW(
        lockPath.toString(),
        GENERIC_READ.toUInt() or GENERIC_WRITE.toUInt(),
        FILE_SHARE_READ.toUInt() or FILE_SHARE_WRITE.toUInt() or FILE_SHARE_DELETE.toUInt(),
        null,
        OPEN_ALWAYS.toUInt(),
        FILE_ATTRIBUTE_NORMAL.toUInt(),
        null,
    )
    if (handle == INVALID_HANDLE_VALUE) error("Unable to open storage lock $lockPath")

    memScoped {
        val overlapped = alloc<OVERLAPPED>()
        memset(overlapped.ptr, 0, sizeOf<OVERLAPPED>().toULong())
        if (LockFileEx(handle, LOCKFILE_EXCLUSIVE_LOCK.toUInt(), 0u, UInt.MAX_VALUE, 0u, overlapped.ptr) == 0) {
            CloseHandle(handle)
            error("Unable to acquire storage lock $lockPath")
        }
    }
    return try {
        block()
    } finally {
        try {
            memScoped {
                val overlapped = alloc<OVERLAPPED>()
                memset(overlapped.ptr, 0, sizeOf<OVERLAPPED>().toULong())
                UnlockFileEx(handle, 0u, UInt.MAX_VALUE, 0u, overlapped.ptr)
            }
        } finally {
            CloseHandle(handle)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun createPrivateStorageTemp(path: Path) {
    val handle = CreateFileW(
        path.toString(),
        GENERIC_WRITE.toUInt(),
        0u,
        null,
        CREATE_NEW.toUInt(),
        FILE_ATTRIBUTE_NORMAL.toUInt(),
        null,
    )
    if (handle == INVALID_HANDLE_VALUE) error("Unable to create private storage temp $path")
    CloseHandle(handle)
}
