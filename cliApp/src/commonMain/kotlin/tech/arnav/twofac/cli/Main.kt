package tech.arnav.twofac.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.core.context.startKoin
import tech.arnav.twofac.cli.commands.AccountsCommand
import tech.arnav.twofac.cli.commands.DisplayCommand
import tech.arnav.twofac.cli.commands.InfoCommand
import tech.arnav.twofac.cli.commands.LockCommand
import tech.arnav.twofac.cli.commands.StorageCommand
import tech.arnav.twofac.cli.hub.CliVaultException
import tech.arnav.twofac.cli.di.appModule
import tech.arnav.twofac.cli.di.storageModule
import tech.arnav.twofac.cli.runtime.CliMode
import tech.arnav.twofac.cli.runtime.CliModeResolver
import tech.arnav.twofac.cli.runtime.CliVaultSession
import tech.arnav.twofac.cli.runtime.DefaultCliModeResolver
import tech.arnav.twofac.cli.storage.CliStorageBackend
import tech.arnav.twofac.cli.tui.TuiApp
import kotlin.system.exitProcess

class MainCommand(
    private val modeResolver: CliModeResolver = DefaultCliModeResolver,
    private val runInteractiveMode: (() -> Unit)? = null,
) : CliktCommand(), KoinComponent {
    private val session: CliVaultSession by inject()

    override val invokeWithoutSubcommand = true

    private val backendName by option(
        "--backend",
        help = "Backend for this invocation: auto, desktop, or standalone",
    ).choice("auto", "desktop", "standalone")
    private val desktop by option("--desktop", help = "Require the Desktop Hub for this invocation").flag()
    private val standalone by option("--standalone", help = "Force direct local vault access for this invocation").flag()
    private val launchDesktop by option(
        "--launch-desktop",
        help = "Launch the installed Desktop app and connect to its Hub",
    ).flag()

    override fun run() {
        val override = resolveInvocationBackend()
        if (currentContext.invokedSubcommands.isNotEmpty()) {
            if (override != null || launchDesktop) session.configure(override, launchDesktop)
            return
        }

        when (
            modeResolver.resolve(
                inputInteractive = terminal.terminalInfo.inputInteractive,
                outputInteractive = terminal.terminalInfo.outputInteractive,
            )
        ) {
            CliMode.INTERACTIVE -> {
                runInteractiveMode?.invoke() ?: run {
                    if (override != null || launchDesktop) session.configure(override, launchDesktop)
                    TuiApp().run()
                }
            }
            CliMode.NON_INTERACTIVE -> throw PrintHelpMessage(currentContext)
        }
    }

    private fun resolveInvocationBackend(): CliStorageBackend? {
        val explicit = backendName?.let(CliStorageBackend::fromCliValue)
        val selections = listOfNotNull(explicit, if (desktop) CliStorageBackend.DESKTOP else null, if (standalone) CliStorageBackend.STANDALONE else null)
        if (selections.size > 1) {
            throw UsageError("Use only one of --backend, --desktop, or --standalone")
        }
        return selections.singleOrNull()
    }
}

fun main(args: Array<String>) {
    startKoin {
        modules(storageModule, appModule)
    }

    val command = MainCommand().subcommands(
        DisplayCommand(),
        InfoCommand(),
        AccountsCommand(),
        LockCommand(),
        StorageCommand(),
    )
    val exitCode = runCliBoundary({ command.main(args) }) { println(it) }
    if (exitCode != 0) exitProcess(exitCode)
}

internal fun runCliBoundary(
    run: () -> Unit,
    reportError: (String) -> Unit,
): Int = try {
    run()
    0
} catch (failure: CliVaultException) {
    val message = (failure.message ?: "Vault operation failed")
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .trim()
    reportError("Error: ${message.ifBlank { "Vault operation failed" }}")
    1
}
