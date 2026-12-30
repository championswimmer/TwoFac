package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.UsageError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import tech.arnav.twofac.cli.hub.CliVaultClient
import tech.arnav.twofac.cli.hub.ResolvedVault
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.AccountColorTag
import kotlin.test.Test
import kotlin.test.assertFailsWith

class CliCommandSafetyTest {
    @Test
    fun standaloneOverrideCannotWriteWhileDesktopIsRunning() {
        val vault = ResolvedVault(
            client = StandaloneTestClient,
            state = DesktopHubDetectionState.DESKTOP_RUNNING,
            endpoint = null,
        )

        assertFailsWith<UsageError> {
            SafetyTestCommand().requireStandaloneForFileOperation(vault)
        }
    }

    @Test
    fun desktopClientCannotPerformLocalFileOperation() {
        val vault = ResolvedVault(
            client = DesktopTestClient,
            state = DesktopHubDetectionState.DESKTOP_RUNNING,
            endpoint = "test-endpoint",
        )

        assertFailsWith<UsageError> {
            SafetyTestCommand().requireStandaloneForFileOperation(vault)
        }
    }
}

private class SafetyTestCommand : CliktCommand() {
    override fun run() = Unit
}

private open class TestClient(override val desktop: Boolean) : CliVaultClient {
    private val eventChannel = Channel<HubMethod>()
    override val events: ReceiveChannel<HubMethod> = eventChannel
    override suspend fun unlock(passkey: String?, prompt: () -> String?) = Unit
    override suspend fun lock() = Unit
    override suspend fun getAllAccountOTPs(): List<Pair<StoredAccount.DisplayAccount, OtpCodes>> = emptyList()
    override suspend fun addAccount(uri: String): Boolean = true
    override suspend fun deleteAccount(accountId: String): Boolean = true
    override suspend fun updateAccountColor(accountId: String, color: AccountColorTag?): Boolean = true
    override fun close() {
        eventChannel.close()
    }
}

private object StandaloneTestClient : TestClient(false)
private object DesktopTestClient : TestClient(true)
