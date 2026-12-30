package tech.arnav.twofac.cli.storage

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.posix.F_SETLKW
import platform.posix.F_UNLCK
import platform.posix.F_WRLCK
import platform.posix.O_CREAT
import platform.posix.O_RDWR
import platform.posix.SEEK_SET
import platform.posix._exit
import platform.posix.close
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.fork
import platform.posix.open
import platform.posix.pipe
import platform.posix.read
import platform.posix.usleep
import platform.posix.waitpid
import platform.posix.write
import kotlin.concurrent.AtomicInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalForeignApi::class, ExperimentalUuidApi::class)
class StorageLockLinuxTest {
    private val directory = Path("build/storage-lock-tests-${Uuid.random()}")
    private val lockPath = Path(directory, "accounts.json.lock")

    @BeforeTest
    fun setup() {
        SystemFileSystem.createDirectories(directory)
    }

    @AfterTest
    fun cleanup() {
        if (!SystemFileSystem.exists(directory)) return
        SystemFileSystem.list(directory).forEach(SystemFileSystem::delete)
        SystemFileSystem.delete(directory)
    }

    @Test
    fun fcntlRecordLockBlocksAnIndependentProcess() = runBlocking {
        val pipeDescriptors = IntArray(2)
        assertEquals(0, pipe(pipeDescriptors.refTo(0)))
        val child = fork()
        assertTrue(child >= 0)

        if (child == 0) {
            close(pipeDescriptors[0])
            val descriptor = open(lockPath.toString(), O_RDWR or O_CREAT, 0x180)
            if (descriptor == -1 || updateRecordLock(descriptor, F_WRLCK) == -1) _exit(1)
            memScoped {
                val marker = alloc<ByteVar>()
                marker.value = 1
                if (write(pipeDescriptors[1], marker.ptr, 1u).toInt() != 1) _exit(1)
            }
            usleep(500_000u)
            updateRecordLock(descriptor, F_UNLCK)
            close(descriptor)
            close(pipeDescriptors[1])
            _exit(0)
        }

        close(pipeDescriptors[1])
        memScoped { assertEquals(1, read(pipeDescriptors[0], alloc<ByteVar>().ptr, 1u).toInt()) }
        close(pipeDescriptors[0])

        val attempted = AtomicInt(0)
        val waiter = async(Dispatchers.Default) {
            attempted.value = 1
            withStorageFileLock(lockPath) { Unit }
        }
        while (attempted.value == 0) delay(1)
        assertTrue(waiter.isActive, "POSIX fcntl lock should not be acquired while the child owns it")
        waiter.await()

        memScoped {
            val status = alloc<IntVar>()
            assertTrue(waitpid(child, status.ptr, 0) == child)
            assertEquals(0, status.value)
        }
    }

    private fun updateRecordLock(descriptor: Int, type: Int): Int = memScoped {
        val record = alloc<flock>()
        record.l_type = type.toShort()
        record.l_whence = SEEK_SET.toShort()
        record.l_start = 0
        record.l_len = 0
        fcntl(descriptor, F_SETLKW, record.ptr)
    }
}
