package tech.arnav.twofac.lib

import tech.arnav.twofac.lib.crypto.Encoding.toByteString
import tech.arnav.twofac.lib.crypto.sharedCryptoTools
import kotlin.coroutines.cancellation.CancellationException
import tech.arnav.twofac.lib.importer.BulkImportResult
import tech.arnav.twofac.lib.importer.ImportAdapter
import tech.arnav.twofac.lib.importer.ImportResult
import tech.arnav.twofac.lib.backup.EncryptedAccountEntry
import tech.arnav.twofac.lib.backup.PlaintextAccountEntry
import tech.arnav.twofac.lib.otp.HOTP
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.otp.TOTP
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.lib.storage.Storage
import tech.arnav.twofac.lib.storage.StorageUtils.decryptURI
import tech.arnav.twofac.lib.storage.StorageUtils.toDecryptedURI
import tech.arnav.twofac.lib.storage.StorageUtils.toOTP
import tech.arnav.twofac.lib.storage.StorageUtils.toStoredAccount
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.lib.uri.OtpAuthURI
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@PublicApi
class TwoFacLib private constructor(
    val storage: Storage,
    @Volatile private var passKey: String?,
    @Volatile private var storeHasAccounts: Boolean?,
) {

    /**
     * Cached best-effort indicator of whether the store contains accounts.
     *
     * This value is `false` both when the store is empty **and** when the state has
     * not yet been determined (i.e. before the first [unlock] or [getAllAccounts] call).
     * Do not rely on it for authoritative UI decisions before a suspend-context check
     * has been performed; it will be populated lazily the first time
     * [checkUnlockedOrThrow] runs.
     */
    val isStoreInitialized: Boolean
        get() = storeHasAccounts == true

    companion object {
        private const val MISSING_STORE_MESSAGE =
            "No account store found. Enter password to create a new store."
        private const val LOCKED_STORE_MESSAGE =
            "Secrets store is locked. Enter password to unlock it."

        fun initialise(
            storage: Storage = MemoryStorage(), passKey: String? = null
        ): TwoFacLib {
            passKey?.let {
                require(it.isNotBlank()) { "Password key cannot be blank" }
            }
            if (storage is MemoryStorage) {
                println(
                    """
                    ⚠️[WARNING]: Using in-memory storage. This will not persist data across application restarts.
                    Use a persistent storage implementation for production use.
                """.trimIndent()
                )
            }
            return TwoFacLib(storage, passKey, null)
        }
    }

    private val cryptoTools = sharedCryptoTools

    @Volatile
    private var accountList: List<StoredAccount>? = null

    private suspend fun checkUnlockedOrThrow() {
        if (!isUnlocked()) {
            if (storeHasAccounts == null) {
                storeHasAccounts = storage.getAccountList().isNotEmpty()
            }
            // Now we know the state, so lockedStateMessage() will be correct
            error(lockedStateMessage())
        }
    }

    /**
     * Unlocks the library with the provided passkey and loads accounts into memory
     */
    suspend fun unlock(passKey: String) {
        require(passKey.isNotBlank()) { "Password key cannot be blank" }
        this.passKey = passKey
        // Load accounts from storage into memory
        val accounts = storage.getAccountList()
        this.accountList = accounts
        this.storeHasAccounts = accounts.isNotEmpty()
    }

    /**
     * Checks if the library is unlocked (passkey is set)
     */
    fun isUnlocked(): Boolean {
        return passKey != null
    }

    /**
     * Locks the vault by clearing the in-memory passkey and decrypted account cache.
     *
     * Encrypted records remain in [storage] and can be loaded again by [unlock].
     */
    fun lock() {
        passKey = null
        accountList = null
    }

    suspend fun getAllAccounts(): List<StoredAccount.DisplayAccount> {
        checkUnlockedOrThrow()
        val currentPassKey = passKey!! // Safe to use !! after isUnlocked() check
        val accounts = accountList
            ?: error("Account list is not loaded. This should not happen when unlocked.")
        return accounts.map { account ->
            val otp = account.toOTP(
                cryptoTools.createSigningKey(currentPassKey, account.salt.toByteString()),
            )
            account.forDisplay(
                accountLabel = otp.accountName,
                issuer = otp.issuer,
            )
        }
    }

    @OptIn(ExperimentalTime::class)
    suspend fun getAllAccountOTPs(
        nextOtpShownDuration: Long = 10,
    ): List<Pair<StoredAccount.DisplayAccount, OtpCodes>> {
        checkUnlockedOrThrow()
        val currentPassKey = passKey!! // Safe to use !! after isUnlocked() check
        val accounts = accountList
            ?: error("Account list is not loaded. This should not happen when unlocked.")
        return accounts.map { account ->
            val otpGen = account.toOTP(
                cryptoTools.createSigningKey(currentPassKey, account.salt.toByteString()),
            )
            val timeNow = Clock.System.now().epochSeconds

            val currentCode: String
            var nextCode: String? = null
            var nextCodeAt = 0L

            when (otpGen) {
                is HOTP -> {
                    currentCode = otpGen.generateOTP(otpGen.initialCounter)
                }

                is TOTP -> {
                    currentCode = otpGen.generateOTP(timeNow)
                    nextCodeAt = otpGen.nextCodeAt(timeNow)
                    if (nextOtpShownDuration > 0 && (nextCodeAt - timeNow) <= nextOtpShownDuration) {
                        nextCode = otpGen.generateOTP(nextCodeAt)
                    }
                }

                else -> throw IllegalArgumentException("Unknown OTP type: ${otpGen::class.simpleName}")
            }


            return@map Pair(
                account.forDisplay(
                    accountLabel = otpGen.accountName,
                    nextCodeAt = nextCodeAt,
                    issuer = otpGen.issuer,
                ),
                OtpCodes(currentOTP = currentCode, nextOTP = nextCode),
            )
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun addAccount(accountURI: String, color: AccountColorTag? = null): Boolean {
        checkUnlockedOrThrow()
        val currentPassKey = passKey!! // Safe to use !! after isUnlocked() check
        val otp = OtpAuthURI.parse(accountURI)
        val signingKey = cryptoTools.createSigningKey(currentPassKey)
        val account = otp.toStoredAccount(signingKey).copy(color = color)
        val success = storage.saveAccount(account)
        if (success) {
            // Refresh the in-memory account list
            accountList = storage.getAccountList()
            storeHasAccounts = accountList?.isNotEmpty() == true
        }
        return success
    }

    /**
     * Validates the entire input before writing. Storage has no transaction contract:
     * write failures are reported by index so callers can retry only failed records.
     */
    suspend fun addAccounts(accountURIs: List<String>): BulkImportResult {
        checkUnlockedOrThrow()
        require(accountURIs.isNotEmpty()) { "No accounts to import" }
        val otps = try {
            accountURIs.map { OtpAuthURI.parse(it) }
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid account import data")
        }
        // unlock() only loads encrypted records. Verify the current key before adding
        // any new record, otherwise a wrong password could mix keys in one vault.
        try {
            if (accountList == null) accountList = storage.getAccountList()
            getAllAccounts()
        } catch (e: CancellationException) {
            throw e
        } catch (failure: Throwable) {
            // WebCrypto rejects with a JS Throwable rather than a Kotlin Exception.
            if (failure is Error) throw failure
            passKey = null
            accountList = null
            throw IllegalStateException("Unable to unlock vault for import")
        }
        val imported = mutableListOf<Int>()
        val failed = mutableListOf<Int>()
        val currentPassKey = passKey ?: error("Vault is locked")
        val savedAccounts = mutableListOf<StoredAccount>()
        try {
            otps.forEachIndexed { index, otp ->
                try {
                    val account = otp.toStoredAccount(cryptoTools.createSigningKey(currentPassKey))
                    if (storage.saveAccount(account)) {
                        imported.add(index)
                        savedAccounts.add(account)
                    } else failed.add(index)
                } catch (e: CancellationException) {
                    throw e
                } catch (failure: Throwable) {
                    if (failure is Error) throw failure
                    failed.add(index)
                }
            }
        } finally {
            // Preserve known successful writes even if cancellation interrupts the batch.
            // A later cache reload failure must not turn saved records into retry candidates.
            accountList = accountList.orEmpty() + savedAccounts
            storeHasAccounts = accountList?.isNotEmpty() == true
        }
        return BulkImportResult(imported, failed)
    }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun deleteAccount(accountId: String): Boolean {
        checkUnlockedOrThrow()
        val parsedAccountId = Uuid.parse(accountId)
        val success = storage.deleteAccount(parsedAccountId)
        if (success) {
            accountList = storage.getAccountList()
            storeHasAccounts = accountList?.isNotEmpty() == true
        }
        return success
    }

    /**
     * Permanently deletes all encrypted records in the backing store.
     *
     * This is an intentional locked-vault recovery/reset operation: it must remain
     * available when a forgotten passkey prevents unlocking, and it never returns or
     * decrypts vault data. A successful call resets the in-memory account cache without
     * changing whether the library is currently unlocked.
     */
    suspend fun deleteAllAccountsFromStorage(): Boolean {
        val success = storage.deleteAllAccounts()
        if (success) {
            accountList = emptyList()
            storeHasAccounts = false
        }
        return success
    }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun updateAccountColor(accountId: String, color: AccountColorTag?): Boolean {
        checkUnlockedOrThrow()
        val parsedAccountId = try {
            Uuid.parse(accountId)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val accounts = accountList
            ?: error("Account list is not loaded. This should not happen when unlocked.")
        val account = accounts.find { it.accountID == parsedAccountId } ?: return false
        val success = storage.saveAccount(account.copy(color = color))
        if (success) {
            accountList = storage.getAccountList()
            storeHasAccounts = accountList?.isNotEmpty() == true
        }
        return success
    }

    /**
     * Import accounts from an external authenticator app using an ImportAdapter
     *
     * @param adapter The ImportAdapter for the specific authenticator app format
     * @param fileContent The raw content of the export file
     * @param password Optional password for encrypted exports
     * @return ImportResult containing success count or failure information
     */
    suspend fun importAccounts(
        adapter: ImportAdapter,
        fileContent: String,
        password: String? = null
    ): ImportResult {
        checkUnlockedOrThrow()

        // Parse the export file using the adapter
        val parseResult = adapter.parse(fileContent, password)

        return when (parseResult) {
            is ImportResult.Success -> {
                // Import each URI
                val successfulImports = mutableListOf<String>()
                val failedImports = mutableListOf<String>()

                parseResult.otpAuthUris.forEach { uri ->
                    try {
                        val success = addAccount(uri)
                        if (success) {
                            successfulImports.add(uri)
                        } else {
                            failedImports.add(uri)
                        }
                    } catch (e: Exception) {
                        failedImports.add(uri)
                    }
                }

                if (failedImports.isEmpty()) {
                    ImportResult.Success(successfulImports)
                } else {
                    ImportResult.Failure(
                        "Imported ${successfulImports.size} accounts, but ${failedImports.size} failed"
                    )
                }
            }

            is ImportResult.Failure -> parseResult
        }
    }

    /**
     * Returns the decrypted `otpauth://` URI for a single account by its ID.
     *
     * Requires the library to be unlocked so the secret can be decrypted.
     * Returns `null` if no account with the given ID exists.
     */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun getDecryptedUriForAccount(accountId: String): String? {
        checkUnlockedOrThrow()
        val currentPassKey = passKey!! // Safe to use !! after isUnlocked() check
        val accounts = accountList
            ?: error("Account list is not loaded. This should not happen when unlocked.")
        val parsedAccountId = try {
            Uuid.parse(accountId)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val account = accounts.find { it.accountID == parsedAccountId } ?: return null
        return account.toDecryptedURI(
            cryptoTools.createSigningKey(currentPassKey, account.salt.toByteString())
        )
    }

    /**
     * Exports all stored account URIs as decrypted otpauth:// strings.
     *
     * Requires the library to be unlocked so secrets can be decrypted.
     *
     * @return List of plaintext otpauth:// URIs for all accounts
     */
    suspend fun exportAccountsPlaintext(): List<String> {
        return exportAccountsPlaintextWithMetadata().map { it.uri }
    }

    suspend fun exportAccountsPlaintextWithMetadata(): List<PlaintextAccountEntry> {
        checkUnlockedOrThrow()
        val currentPassKey = passKey!! // Safe to use !! after isUnlocked() check
        val accounts = accountList
            ?: error("Account list is not loaded. This should not happen when unlocked.")
        return accounts.map { account ->
            PlaintextAccountEntry(
                uri = account.toDecryptedURI(
                    cryptoTools.createSigningKey(currentPassKey, account.salt.toByteString())
                ),
                color = account.color,
            )
        }
    }

    /**
     * Returns encrypted stored accounts exactly as they exist in storage.
     */
    suspend fun exportAccountsEncrypted(): List<StoredAccount> {
        checkUnlockedOrThrow()
        return accountList
            ?: error("Account list is not loaded. This should not happen when unlocked.")
    }

    private fun lockedStateMessage(): String =
        if (isStoreInitialized) LOCKED_STORE_MESSAGE else MISSING_STORE_MESSAGE

    suspend fun decryptEncryptedBackupAccount(
        entry: EncryptedAccountEntry,
        passKey: String,
    ): String {
        checkUnlockedOrThrow()
        require(passKey.isNotBlank()) { "Passkey cannot be blank" }
        return decryptURI(
            encryptedURI = entry.encryptedURI,
            passKey = passKey,
            salt = entry.salt,
        )
    }
}
