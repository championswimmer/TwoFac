package tech.arnav.twofac.hub

import kotlinx.coroutines.CancellationException
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.HubAddAccountParams
import tech.arnav.twofac.lib.hub.HubMutationResult
import tech.arnav.twofac.lib.storage.Storage
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.session.SessionManager
import tech.arnav.twofac.session.VaultOperationGate
import tech.arnav.twofac.session.VaultUnlockCoordinator

/**
 * Verifies and migrates the browser-owned standalone vault without exposing its
 * plaintext account material to any long-lived application state.
 */
internal class BrowserMigration(
    private val storage: Storage,
    private val sessionManager: SessionManager,
    private val vaultUnlockCoordinator: VaultUnlockCoordinator,
    private val operationGate: VaultOperationGate,
) {
    private var verifiedImportSnapshot: List<StoredAccount>? = null

    fun hasVerifiedImport(): Boolean = verifiedImportSnapshot != null

    suspend fun hasAccounts(): Boolean = try {
        storage.getAccountList().isNotEmpty()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Throwable) {
        if (failure is Error) throw failure
        false
    }

    suspend fun importAccounts(
        password: String,
        send: suspend (List<HubAddAccountParams>) -> HubMutationResult,
        listIds: suspend () -> Set<String>,
    ): Boolean = operationGate.transact {
        verifiedImportSnapshot = null
        if (password.isBlank()) false else importVerifiedSnapshot(password, send, listIds)
    }

    suspend fun wipe(): Boolean = operationGate.transact {
        val snapshot = verifiedImportSnapshot ?: return@transact false
        val current = try {
            storage.getAccountList()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            verifiedImportSnapshot = null
            return@transact false
        }

        if (current != snapshot) {
            verifiedImportSnapshot = null
            return@transact false
        }

        val deleted = try {
            storage.deleteAllAccounts()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            false
        }
        if (!deleted) return@transact false

        verifiedImportSnapshot = null
        val isEmpty = try {
            storage.getAccountList().isEmpty()
        } catch (cancellation: CancellationException) {
            // The delete may already have completed; still clear decryptable state.
            clearLocalSessionState()
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) {
                clearLocalSessionState()
                throw failure
            }
            clearLocalSessionState()
            return@transact false
        }
        if (!isEmpty) {
            clearLocalSessionState()
            return@transact false
        }
        clearLocalSessionState()
    }

    private suspend fun importVerifiedSnapshot(
        password: String,
        send: suspend (List<HubAddAccountParams>) -> HubMutationResult,
        listIds: suspend () -> Set<String>,
    ): Boolean {
        val isolatedVault = TwoFacLib.initialise(storage = storage)
        return try {
            isolatedVault.unlock(password)
            val snapshot = isolatedVault.exportAccountsEncrypted()
            if (snapshot.isEmpty()) return false

            val plaintext = isolatedVault.exportAccountsPlaintextWithMetadata()
            if (plaintext.size != snapshot.size) return false
            val params = plaintext.mapIndexed { index, account ->
                HubAddAccountParams(
                    otpAuthUri = account.uri,
                    accountLabel = snapshot[index].accountLabel,
                    color = account.color,
                )
            }

            val result = send(params)
            if (result.accountIds.size != params.size || result.accountIds.any(String::isBlank)) {
                return false
            }
            val remoteIds = listIds()
            if (result.accountIds.any { it !in remoteIds }) return false
            if (storage.getAccountList() != snapshot) return false

            verifiedImportSnapshot = snapshot
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            false
        } finally {
            isolatedVault.lock()
        }
    }

    private suspend fun clearLocalSessionState(): Boolean {
        var cleared = true
        try {
            vaultUnlockCoordinator.resetPolicyAfterStorageReset()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            cleared = false
        }
        try {
            // Also disables browser secure-unlock enrollment and removes retained passkeys.
            sessionManager.setRememberPasskey(false)
        } catch (failure: Throwable) {
            if (failure is Error) throw failure
            cleared = false
        }
        return cleared
    }
}
