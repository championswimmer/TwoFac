package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.option
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.runtime.cliVaultSession

class RemoveCommand : CliktCommand(name = "remove"), KoinComponent {
    override fun help(context: Context): String = "Remove an account by account ID"

    private val accountId by argument(help = "Account ID to remove")
    private val passkey by option("-p", "--passkey", help = "Passkey (prompted only when required)")

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            resolved.client.unlockFromCli(this@RemoveCommand, passkey)
            warnIfForcingStandalone(resolved)
            if (!resolved.client.deleteAccount(accountId)) {
                throw UsageError("Error: Account not found for account ID '$accountId'.")
            }
            echo("Account removed successfully")
        } finally {
            session.close()
        }
    }
}
