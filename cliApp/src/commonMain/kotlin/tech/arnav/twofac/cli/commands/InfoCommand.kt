package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.mordant.table.Borders
import com.github.ajalt.mordant.table.table
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.getPlatform
import tech.arnav.twofac.cli.runtime.cliVaultSession
import tech.arnav.twofac.cli.storage.AppDirUtils
import tech.arnav.twofac.cli.storage.CliConfigStore
import tech.arnav.twofac.cli.theme.CliTheme
import tech.arnav.twofac.lib.libPlatform

class InfoCommand : CliktCommand(name = "info"), KoinComponent {
    override fun help(context: Context): String = "Display system and vault backend information"

    override fun run() {
        val styles = CliTheme.styles(terminal)
        val session = cliVaultSession()
        runBlocking {
            try {
                val resolved = session.resolve()
                echo(table {
                    header { style = styles.header; row("System Information") }
                    body {
                        cellBorders = Borders.ALL
                        row("Platform", getPlatform().name)
                        row("Library", libPlatform())
                        row("Data directory", getPlatform().appDirs.getUserDataDir())
                        row("Storage file", AppDirUtils.getStorageFilePath())
                        row("Vault mode", if (resolved.client.desktop) "Desktop Hub" else "Standalone")
                        row("Desktop state", resolved.state.name)
                        row("Endpoint", resolved.endpoint ?: "local file")
                        row("Configured backend", CliConfigStore.read().storageBackend.cliValue)
                    }
                })
            } finally { session.close() }
        }
    }
}
