package tech.arnav.twofac.cli.storage

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

private val processStorageMutex = Mutex()

internal suspend fun <T> withLockedStorage(storagePath: Path, block: suspend () -> T): T =
    processStorageMutex.withLock {
        storagePath.parent?.let(SystemFileSystem::createDirectories)
        withStorageFileLock(Path("$storagePath.lock"), block)
    }

internal expect suspend fun <T> withStorageFileLock(
    lockPath: Path,
    block: suspend () -> T,
): T

internal expect fun createPrivateStorageTemp(path: Path)
