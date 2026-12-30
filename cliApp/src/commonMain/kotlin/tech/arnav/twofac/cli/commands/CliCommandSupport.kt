package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.mordant.terminal.prompt
import tech.arnav.twofac.cli.hub.CliVaultClient
import tech.arnav.twofac.cli.hub.ResolvedVault
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState

internal suspend fun CliVaultClient.unlockFromCli(
    command: CliktCommand,
    passkey: String?,
) {
    unlock(passkey) {
        command.terminal.prompt("Enter passkey", hideInput = true)
    }
}

internal fun CliktCommand.requireStandaloneForFileOperation(resolved: ResolvedVault) {
    if (resolved.client.desktop || resolved.state == DesktopHubDetectionState.DESKTOP_RUNNING) {
        throw UsageError(
            "This file operation is blocked while Desktop is running. " +
                "Close Desktop, wait for it to stop, and retry."
        )
    }
}

internal fun CliktCommand.warnIfForcingStandalone(resolved: ResolvedVault) {
    if (!resolved.client.desktop && resolved.state == DesktopHubDetectionState.DESKTOP_RUNNING) {
        echo(
            "Warning: Desktop is running. Local changes may compete with its session; " +
                "close Desktop or rerun without --standalone.",
            err = true,
        )
    }
}
