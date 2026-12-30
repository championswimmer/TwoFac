@file:OptIn(ExperimentalUuidApi::class)

package tech.arnav.twofac.cli.storage

import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import tech.arnav.twofac.lib.storage.Storage
import tech.arnav.twofac.lib.storage.StoredAccount
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

class FileStorage(
    private val storageFilePath: Path
) : Storage {
    override suspend fun getAccountList(): List<StoredAccount> =
        withLockedStorage(storageFilePath) { readAccounts() }

    override suspend fun getAccount(accountLabel: String): StoredAccount? =
        withLockedStorage(storageFilePath) { readAccounts().firstOrNull { it.accountLabel == accountLabel } }

    override suspend fun getAccount(accountID: Uuid): StoredAccount? =
        withLockedStorage(storageFilePath) { readAccounts().firstOrNull { it.accountID == accountID } }

    override suspend fun saveAccount(account: StoredAccount): Boolean = runMutation { accounts ->
        val updatedAccounts = accounts.toMutableList()
        val existingIndex = updatedAccounts.indexOfFirst { it.accountID == account.accountID }
        if (existingIndex >= 0) {
            updatedAccounts[existingIndex] = account
        } else {
            updatedAccounts.add(account)
        }
        updatedAccounts to true
    }

    override suspend fun deleteAccount(accountID: Uuid): Boolean = runMutation { accounts ->
        val updatedAccounts = accounts.filterNot { it.accountID == accountID }
        updatedAccounts to (updatedAccounts.size != accounts.size)
    }

    override suspend fun deleteAllAccounts(): Boolean = try {
        withLockedStorage(storageFilePath) {
            if (SystemFileSystem.exists(storageFilePath)) {
                SystemFileSystem.delete(storageFilePath)
            }
        }
        true
    } catch (_: Exception) {
        false
    }

    /** Atomically replaces the storage contents with an empty list. */
    suspend fun reinitialize(): Boolean = try {
        withLockedStorage(storageFilePath) { writeAccounts(emptyList()) }
        true
    } catch (_: Exception) {
        false
    }

    private suspend fun runMutation(
        update: (List<StoredAccount>) -> Pair<List<StoredAccount>, Boolean>
    ): Boolean = try {
        withLockedStorage(storageFilePath) {
            val (updatedAccounts, changed) = update(readAccounts())
            if (changed) writeAccounts(updatedAccounts)
            changed
        }
    } catch (_: Exception) {
        false
    }

    private fun readAccounts(): List<StoredAccount> {
        if (!SystemFileSystem.exists(storageFilePath)) return emptyList()
        val buffer = Buffer()
        SystemFileSystem.source(storageFilePath).buffered().use { it.transferTo(buffer) }
        return storageJson.decodeFromString(buffer.readByteArray().decodeToString())
    }

    private fun writeAccounts(accounts: List<StoredAccount>) {
        storageFilePath.parent?.let(SystemFileSystem::createDirectories)
        val tempPath = storageFilePath.tempPath()
        createPrivateStorageTemp(tempPath)
        try {
            SystemFileSystem.sink(tempPath).buffered().use { sink ->
                sink.write(storageJson.encodeToString(accounts).encodeToByteArray())
                sink.flush()
            }
            SystemFileSystem.atomicMove(tempPath, storageFilePath)
        } finally {
            if (SystemFileSystem.exists(tempPath)) {
                SystemFileSystem.delete(tempPath)
            }
        }
    }

    private fun Path.tempPath(): Path = Path("$this.${Uuid.random()}.tmp")

    private companion object {
        val storageJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
