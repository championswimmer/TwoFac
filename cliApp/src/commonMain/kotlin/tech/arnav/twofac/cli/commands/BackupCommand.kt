package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.mordant.terminal.prompt
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import tech.arnav.twofac.cli.backup.LocalFileBackupTransport
import tech.arnav.twofac.cli.runtime.cliVaultSession
import tech.arnav.twofac.cli.storage.AppDirUtils
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.backup.BackupResult
import tech.arnav.twofac.lib.backup.BackupService
import tech.arnav.twofac.lib.backup.BackupTransportRegistry

private const val LOCAL_PROVIDER_ID = "local"

private fun localBackupService(twoFacLib: TwoFacLib, dir: Path): BackupService {
    return BackupService(
        twoFacLib = twoFacLib,
        transportRegistry = BackupTransportRegistry(transports = listOf(LocalFileBackupTransport(dir))),
    )
}

class BackupCommand : CliktCommand(name = "backup") {
    override fun help(context: Context) = "Backup and restore accounts via local JSON files"
    init { subcommands(ExportCommand(), ImportCommand()) }
    override fun run() = Unit
}

class ExportCommand : CliktCommand(name = "export"), KoinComponent {
    override fun help(context: Context) = "Export all accounts to a local backup file"
    private val twoFacLib: TwoFacLib by inject()
    private val outputDir by option("-o", "--output-dir", help = "Directory for the backup")
    private val encrypted by option("--encrypted", help = "Keep account data encrypted").flag()
    private val passkey by option("-p", "--passkey", help = "Passkey (prompted only when required)")

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            requireStandaloneForFileOperation(resolved)
            warnIfForcingStandalone(resolved)
            resolved.client.unlockFromCli(this@ExportCommand, passkey)

            val dir = outputDir?.let { Path(it) } ?: AppDirUtils.getBackupDirPath(forceCreate = true)
            val service = localBackupService(twoFacLib, dir)
            when (val result = service.createBackup(LOCAL_PROVIDER_ID, encrypted = encrypted)) {
                is BackupResult.Success -> echo(
                    "✓ Exported ${twoFacLib.getAllAccounts().size} account(s) " +
                        "as ${if (encrypted) "an encrypted" else "a plaintext"} backup to ${Path(dir, result.value.id)}"
                )
                is BackupResult.Failure -> throw UsageError("Error: Export failed: ${result.message}")
            }
        } finally { session.close() }
    }
}

class ImportCommand : CliktCommand(name = "import"), KoinComponent {
    override fun help(context: Context) = "Restore accounts from a local backup file"
    private val twoFacLib: TwoFacLib by inject()
    private val inputDir by option("-i", "--input-dir", help = "Directory containing backups")
    private val backupFile by option("-f", "--file", help = "Backup filename (defaults to newest)")
    private val currentPasskey by option("-p", "--passkey", help = "Current app passkey")
    private val backupPasskey by option("--backup-passkey", help = "Encrypted-backup passkey")

    override fun run() = runBlocking {
        val session = cliVaultSession()
        try {
            val resolved = session.resolve()
            requireStandaloneForFileOperation(resolved)
            warnIfForcingStandalone(resolved)
            val dir = inputDir?.let { Path(it) } ?: AppDirUtils.getBackupDirPath()
            val service = localBackupService(twoFacLib, dir)

            val resolvedBackupId = backupFile ?: run {
                val result = service.listBackups(LOCAL_PROVIDER_ID)
                if (result is BackupResult.Failure) throw UsageError("Error: Failed to list backups: ${result.message}")
                (result as BackupResult.Success).value.maxByOrNull { it.createdAt }?.id
                    ?: throw UsageError("Error: No backup files found in $dir")
            }
            val payload = when (val result = service.inspectBackup(LOCAL_PROVIDER_ID, resolvedBackupId)) {
                is BackupResult.Success -> result.value
                is BackupResult.Failure -> throw UsageError("Error: Import failed: ${result.message}")
            }

            val resolvedBackupPasskey = if (payload.encrypted) {
                echo("This backup contains encrypted accounts.")
                (backupPasskey ?: terminal.prompt("Enter the passkey used when this backup was created (to decrypt)", hideInput = true))?.takeIf { it.isNotBlank() }
                    ?: throw UsageError("Error: Backup passkey is required.")
            } else null
            if (resolvedBackupPasskey != null) {
                val valid = payload.encryptedAccounts.firstOrNull()?.let {
                    runCatching { twoFacLib.decryptEncryptedBackupAccount(it, resolvedBackupPasskey) }.isSuccess
                } ?: true
                if (!valid) throw UsageError("Incorrect passkey — could not decrypt the backup accounts.")
            }

            val resolvedCurrentPasskey = (currentPasskey ?: terminal.prompt("Enter your current app passkey (to save restored accounts to storage)", hideInput = true))
                ?.takeIf { it.isNotBlank() } ?: throw UsageError("Error: Current app passkey is required.")
            resolved.client.unlockFromCli(this@ImportCommand, resolvedCurrentPasskey)

            when (val result = service.restoreBackup(
                LOCAL_PROVIDER_ID,
                resolvedBackupId,
                backupPasskey = resolvedBackupPasskey,
                currentPasskey = resolvedCurrentPasskey,
            )) {
                is BackupResult.Success -> echo("✓ Imported ${result.value} account(s) from $resolvedBackupId")
                is BackupResult.Failure -> throw UsageError("Error: Import failed: ${result.message}")
            }
        } finally { session.close() }
    }
}
