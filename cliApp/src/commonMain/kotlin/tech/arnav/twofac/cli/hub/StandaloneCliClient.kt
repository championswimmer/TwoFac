package tech.arnav.twofac.cli.hub

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag

/** Direct access to the canonical local vault, with no IPC or persisted passkey. */
class StandaloneCliClient(private val lib: TwoFacLib) : CliVaultClient {
    override val desktop: Boolean = false
    private val eventChannel = Channel<HubMethod>(capacity = 8)
    override val events: ReceiveChannel<HubMethod> = eventChannel

    override suspend fun unlock(passkey: String?, prompt: () -> String?) {
        if (lib.isUnlocked()) return
        val supplied = passkey ?: prompt()
        if (supplied.isNullOrBlank()) throw CliVaultException("Vault password is required")
        try {
            lib.unlock(supplied)
            // Unlock alone only loads encrypted records; decrypting verifies the key.
            lib.getAllAccounts()
        } catch (failure: CancellationException) {
            lib.lock()
            throw failure
        } catch (_: Throwable) {
            lib.lock()
            throw CliVaultException("Unable to unlock the local vault")
        }
    }

    override suspend fun lock() {
        lib.lock()
        eventChannel.trySend(HubMethod.VAULT_LOCKED)
    }

    override suspend fun getAllAccountOTPs(): List<Pair<StoredAccount.DisplayAccount, OtpCodes>> =
        lib.getAllAccountOTPs()

    override suspend fun addAccount(uri: String): Boolean = lib.addAccount(uri)

    override suspend fun deleteAccount(accountId: String): Boolean = lib.deleteAccount(accountId)

    override suspend fun updateAccountColor(accountId: String, color: AccountColorTag?): Boolean =
        lib.updateAccountColor(accountId, color)

    override fun close() {
        lib.lock()
        eventChannel.trySend(HubMethod.VAULT_LOCKED)
        eventChannel.close()
    }
}

class CliVaultException internal constructor(
    message: String,
    internal val hubCode: tech.arnav.twofac.lib.hub.HubErrorCode? = null,
) : IllegalStateException(message)
