package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import tech.arnav.twofac.cli.runtime.cliVaultSession
import tech.arnav.twofac.cli.storage.CliConfigStore
import tech.arnav.twofac.cli.storage.CliStorageBackend
import tech.arnav.twofac.cli.storage.FileStorage
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.storage.Storage

class StorageCommand : CliktCommand(name = "storage") {
    override fun help(context: Context): String = "Manage CLI backend and account storage"

    override val invokeWithoutSubcommand: Boolean = true

    private val selectedBackend by option(
        "--use-backend",
        help = "Persisted default backend for future invocations",
    ).choice("auto", "desktop", "standalone")

    init {
        subcommands(
            StorageCleanCommand(),
            StorageDeleteCommand(),
            StorageReinitializeCommand(),
            BackupCommand(),
        )
    }

    override fun run() {
        selectedBackend?.let { backendValue ->
            val backend = CliStorageBackend.fromCliValue(backendValue)
                ?: throw UsageError("Unsupported backend '$backendValue'")
            val existingConfig = CliConfigStore.read()
            if (!CliConfigStore.write(existingConfig.copy(storageBackend = backend))) {
                throw UsageError("Failed to persist backend selection")
            }
            echo("✓ Storage backend set to ${backend.cliValue}")
        }

        if (currentContext.invokedSubcommands.isEmpty() && selectedBackend == null) {
            throw PrintHelpMessage(currentContext)
        }
    }
}

class StorageDeleteCommand : CliktCommand(name = "delete"), KoinComponent {
    override fun help(context: Context): String = "Delete all locally stored accounts"
    private val twoFacLib: TwoFacLib by inject()
    private val yes by option("-y", "--yes", help = "Skip destructive confirmation").flag()

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            requireStandaloneForFileOperation(resolved)
            warnIfForcingStandalone(resolved)
            if (!confirmDestructiveOperation(yes)) return@runBlocking

            if (twoFacLib.deleteAllAccountsFromStorage()) {
                echo("✓ Deleted all accounts from storage.")
                echo("A fresh storage file will be created by the next local write.")
            } else {
                throw UsageError("Failed to delete accounts from storage")
            }
        } finally {
            session.close()
        }
    }
}

class StorageCleanCommand : CliktCommand(name = "clean"), KoinComponent {
    override fun help(context: Context): String = "Delete all accounts and leave a valid empty storage file"
    private val storage: Storage by inject()
    private val twoFacLib: TwoFacLib by inject()
    private val yes by option("-y", "--yes", help = "Skip destructive confirmation").flag()

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            requireStandaloneForFileOperation(resolved)
            warnIfForcingStandalone(resolved)
            if (!confirmDestructiveOperation(yes)) return@runBlocking

            val activeStorage = storage
            val cleaned = if (activeStorage is FileStorage) activeStorage.reinitialize() else twoFacLib.deleteAllAccountsFromStorage()
            if (!cleaned) throw UsageError("Failed to clean storage")
            echo("✓ Storage cleaned and reinitialized safely.")
        } finally {
            session.close()
        }
    }
}

class StorageReinitializeCommand : CliktCommand(name = "reinitialize"), KoinComponent {
    override fun help(context: Context): String = "Recreate local storage from scratch"
    private val storage: Storage by inject()
    private val twoFacLib: TwoFacLib by inject()
    private val yes by option("-y", "--yes", help = "Skip destructive confirmation").flag()

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            requireStandaloneForFileOperation(resolved)
            warnIfForcingStandalone(resolved)
            if (!confirmDestructiveOperation(yes)) return@runBlocking

            val activeStorage = storage
            val reinitialized = if (activeStorage is FileStorage) activeStorage.reinitialize() else twoFacLib.deleteAllAccountsFromStorage()
            if (!reinitialized) throw UsageError("Failed to reset storage")
            echo("✓ Storage reinitialized successfully.")
        } finally {
            session.close()
        }
    }
}

private fun CliktCommand.confirmDestructiveOperation(skipConfirmation: Boolean): Boolean {
    if (skipConfirmation) return true

    echo("This operation modifies all existing accounts and cannot be undone unless you have a backup.")
    echo("Type DELETE to confirm:")
    val confirmation = readlnOrNull()?.trim()
    if (confirmation != "DELETE") {
        echo("Operation cancelled.")
        return false
    }
    return true
}
