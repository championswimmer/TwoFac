package tech.arnav.twofac.cli.commands

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.mordant.animation.animation
import com.github.ajalt.mordant.rendering.BorderType
import com.github.ajalt.mordant.table.Borders
import com.github.ajalt.mordant.table.table
import com.github.ajalt.mordant.widgets.Padding
import com.github.ajalt.mordant.widgets.ProgressBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.hub.CliVaultClient
import tech.arnav.twofac.cli.runtime.cliVaultSession
import tech.arnav.twofac.cli.storage.CliConfigStore
import tech.arnav.twofac.cli.theme.CliIssuerIcons
import tech.arnav.twofac.cli.theme.CliTheme
import tech.arnav.twofac.cli.theme.CliThemeStyles
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.otp.OtpCodes
import tech.arnav.twofac.lib.storage.StoredAccount
import tech.arnav.twofac.lib.theme.timerStateByRemainingProgress
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

typealias DisplayAccountsStatic = List<Pair<StoredAccount.DisplayAccount, OtpCodes>>

class DisplayCommand : CliktCommand(), KoinComponent {
    override fun help(context: Context): String = "(default) Displays all OTPs of registered accounts."

    val passkey by option("-p", "--passkey", help = "Passkey (prompted only when required)")

    override fun run() {
        val styles = CliTheme.styles(terminal)
        val isInteractive = terminal.terminalInfo.inputInteractive && terminal.terminalInfo.outputInteractive
        val iconsEnabled = CliConfigStore.read().issuerIconsEnabled
        val session = cliVaultSession()

        runBlocking {
            try {
                val resolved = session.resolve()
                val client = resolved.client
                client.unlockFromCli(this@DisplayCommand, passkey)
                warnIfForcingStandalone(resolved)
                val mode = if (client.desktop) "Desktop Hub" else "Standalone"
                echo(styles.footer("Mode: $mode"))
                val displayAccounts = client.getAllAccountOTPs()

                if (isInteractive) {
                    val animation = terminal.animation<DisplayAccountsStatic> { accounts ->
                        createTable(accounts, styles, iconsEnabled)
                    }
                    echo("\n")
                    var accounts = displayAccounts
                    animation.update(accounts)
                    var endedByVault = false
                    for (iteration in 0 until 2.minutes.inWholeSeconds.toInt()) {
                        if (client.consumeSecurityEvents()) {
                            animation.update(emptyList())
                            echo(styles.danger("Vault locked or Desktop Hub disconnected; OTPs cleared."))
                            endedByVault = true
                            break
                        }
                        if (client.consumeAccountRefreshEvent()) {
                            accounts = runCatching { client.getAllAccountOTPs() }.getOrElse {
                                animation.update(emptyList())
                                echo(styles.danger("Desktop Hub disconnected; OTPs cleared."))
                                endedByVault = true
                                emptyList()
                            }
                        }
                        if (!endedByVault) {
                            accounts = runCatching { client.getAllAccountOTPs() }.getOrElse {
                                animation.update(emptyList())
                                echo(styles.danger("Vault became unavailable; OTPs cleared."))
                                endedByVault = true
                                emptyList()
                            }
                            animation.update(accounts)
                            delay(1.seconds.inWholeMilliseconds)
                        }
                    }
                    if (!endedByVault) echo(styles.footer("Exiting display command after 2 minutes of inactivity."))
                } else {
                    echo(createTable(displayAccounts, styles, iconsEnabled))
                }
            } finally {
                session.close()
            }
        }
    }

    @OptIn(ExperimentalTime::class)
    internal fun createTable(
        displayAccounts: DisplayAccountsStatic,
        styles: CliThemeStyles,
        iconsEnabled: Boolean,
    ) = table {
        borderType = BorderType.SQUARE_DOUBLE_SECTION_SEPARATOR
        header {
            style = styles.header
            row("Color", "Account", "OTP", "Validity")
        }
        body {
            column(1) {
                style = styles.key
            }
            column(2) {
                style = styles.otp
                cellBorders = Borders.ALL
                padding = Padding(0, 1, 0, 1)
            }
            displayAccounts.forEach { (account, otp) ->
                val currentTimeSec = Clock.System.now().epochSeconds
                val elapsedTimeSec = currentTimeSec - (account.nextCodeAt - 30)
                val leftTimeSec = 30 - elapsedTimeSec
                val remainingProgress = (leftTimeSec.toFloat() / 30f).coerceIn(0f, 1f)
                val timerStyle = styles.timer(timerStateByRemainingProgress(remainingProgress))
                row {
                    cell(styles.accountColorSwatch(account.color))
                    cell(CliIssuerIcons.formatAccountLabel(account.accountLabel, account.issuer, iconsEnabled))
                    cell(otp.currentOTP.split("").joinToString(" "))
                    cell(
                        ProgressBar(
                            total = 30L,
                            completed = elapsedTimeSec.coerceIn(0L..30L),
                            width = 15,
                            separatorChar = "$leftTimeSec",
                            pendingStyle = styles.timerTrack,
                            separatorStyle = timerStyle,
                            completeStyle = timerStyle,
                            finishedStyle = timerStyle,
                        )
                    )
                }
            }
        }
        footer {
            cellBorders = Borders.NONE
            style = styles.footer
            row("Press Ctrl-C key to exit")
        }
    }
}

private fun CliVaultClient.consumeSecurityEvents(): Boolean {
    var securityEvent = false
    while (true) {
        val result = events.tryReceive()
        if (!result.isSuccess) return securityEvent || result.isClosed
        securityEvent = securityEvent || when (result.getOrNull()) {
            HubMethod.VAULT_LOCKED, HubMethod.HUB_SHUTTING_DOWN -> true
            else -> false
        }
    }
}

private fun CliVaultClient.consumeAccountRefreshEvent(): Boolean {
    var refresh = false
    while (true) {
        val result = events.tryReceive()
        if (!result.isSuccess) return refresh
        refresh = refresh || result.getOrNull() == HubMethod.ACCOUNTS_CHANGED
    }
}
