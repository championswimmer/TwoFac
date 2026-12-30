package tech.arnav.twofac.storage

import io.github.xxfast.kstore.Codec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE

/** Adds a cross-process advisory lock around each KStore read or write. */
internal class LockedFileCodec<T : Any>(
    private val delegate: Codec<T>,
    private val lockPath: Path,
) : Codec<T> {
    override suspend fun encode(value: T?) = withFileLock {
        delegate.encode(value)
    }

    override suspend fun decode(): T? = withFileLock {
        delegate.decode()
    }

    private suspend fun <R> withFileLock(block: suspend () -> R): R = withContext(Dispatchers.IO) {
        lockPath.parent?.let(Files::createDirectories)
        FileChannel.open(lockPath, CREATE, WRITE).use { channel ->
            channel.lock().use {
                block()
            }
        }
    }
}
