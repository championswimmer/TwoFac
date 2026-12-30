package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.runtime.cliVaultSession

class LockCommand : CliktCommand(name = "lock"), KoinComponent {
    override fun help(context: Context): String = "Lock the active local or Desktop vault"

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            resolved.client.lock()
            echo(if (resolved.client.desktop) "Desktop vault locked" else "Local vault locked")
        } finally {
            session.close()
        }
    }
}
