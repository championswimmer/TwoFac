package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.option
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.runtime.cliVaultSession

class AddCommand : CliktCommand(name = "add"), KoinComponent {
    override fun help(context: Context): String = "Adds a new otpauth://... account"

    private val uri by argument(help = "otpauth:// URI")
    private val passkey by option("-p", "--passkey", help = "Passkey (prompted only when required)")

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            resolved.client.unlockFromCli(this@AddCommand, passkey)
            warnIfForcingStandalone(resolved)
            if (!resolved.client.addAccount(uri)) {
                throw UsageError("Failed to add account")
            }
            echo("Account added successfully")
        } finally {
            session.close()
        }
    }
}
