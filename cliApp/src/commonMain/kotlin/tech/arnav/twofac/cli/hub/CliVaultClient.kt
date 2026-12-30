package tech.arnav.twofac.cli.hub

import kotlinx.coroutines.channels.ReceiveChannel
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.cli.storage.CliStorageBackend

/** Vault access used by CLI commands and TUI screens. No implementation persists a passkey. */
interface CliVaultClient : AutoCloseable {
    val desktop: Boolean
    val events: ReceiveChannel<HubMethod>

    suspend fun unlock(passkey: String?, prompt: () -> String?)
    suspend fun lock()
    suspend fun getAllAccountOTPs(): List<Pair<StoredAccount.DisplayAccount, OtpCodes>>
    suspend fun addAccount(uri: String): Boolean
    suspend fun deleteAccount(accountId: String): Boolean
    suspend fun updateAccountColor(accountId: String, color: AccountColorTag?): Boolean
}

/** Result of selecting either the Desktop Hub or the canonical local vault. */
data class ResolvedVault(
    val client: CliVaultClient,
    val state: DesktopHubDetectionState,
    val endpoint: String?,
)

/** Resolves [backend] without treating an unavailable or untrusted Hub as local access. */
suspend fun resolveVault(
    backend: CliStorageBackend,
    launchDesktop: Boolean,
    standalone: () -> TwoFacLib,
): ResolvedVault = HubVaultResolver.resolve(backend, launchDesktop, standalone)
