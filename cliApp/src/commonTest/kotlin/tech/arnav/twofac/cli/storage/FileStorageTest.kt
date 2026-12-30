package tech.arnav.twofac.cli.storage

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import tech.arnav.twofac.lib.storage.StoredAccount
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
class FileStorageTest {
    private val directory = Path("build/file-storage-tests-${Uuid.random()}")
    private val storagePath = Path(directory, AppDirUtils.ACCOUNTS_STORAGE_FILE_NAME)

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
    fun concurrentReadModifyWriteDoesNotLoseUpdates() = runBlocking {
        val first = FileStorage(storagePath)
        val second = FileStorage(storagePath)
        val expectedIds = (0 until 40).map { Uuid.random() }.toSet()

        coroutineScope {
            expectedIds.forEachIndexed { index, id ->
                launch {
                    check((if (index % 2 == 0) first else second).saveAccount(account(id)))
                }
            }
        }

        assertEquals(expectedIds, first.getAccountList().map { it.accountID }.toSet())
        assertTrue(SystemFileSystem.exists(Path("$storagePath.lock")))
        assertFalse(SystemFileSystem.list(directory).any { it.toString().endsWith(".tmp") })
    }

    @Test
    fun deletesUseTheSameFreshLockedSnapshot() = runBlocking {
        val storage = FileStorage(storagePath)
        val retained = account(Uuid.random())
        val removed = account(Uuid.random())
        assertTrue(storage.saveAccount(retained))
        assertTrue(storage.saveAccount(removed))

        assertTrue(storage.deleteAccount(removed.accountID))
        assertEquals(listOf(retained), FileStorage(storagePath).getAccountList())
        assertFalse(storage.deleteAccount(removed.accountID))
        assertTrue(storage.deleteAllAccounts())
        assertFalse(SystemFileSystem.exists(storagePath))
    }

    @Test
    fun reinitializeAtomicallyWritesAnEmptyList() = runBlocking {
        val storage = FileStorage(storagePath)
        assertTrue(storage.saveAccount(account(Uuid.random())))

        assertTrue(storage.reinitialize())

        assertTrue(SystemFileSystem.exists(storagePath))
        assertTrue(storage.getAccountList().isEmpty())
        assertFalse(SystemFileSystem.list(directory).any { it.toString().endsWith(".tmp") })
    }

    private fun account(id: Uuid) = StoredAccount(
        accountID = id,
        accountLabel = id.toString(),
        salt = "salt",
        encryptedURI = "encrypted",
    )
}
