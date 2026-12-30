package tech.arnav.twofac.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.koin.compose.koinInject
import tech.arnav.twofac.App
import tech.arnav.twofac.hub.DesktopBridgeClient
import tech.arnav.twofac.hub.DesktopPhase
import tech.arnav.twofac.session.BrowserVaultLifecycle
import tech.arnav.twofac.theme.TwoFacTheme

/** Routes the browser UI without mixing the local-vault view model into linked Desktop screens. */
@Composable
internal fun ExtensionRoot(
    browserVaultLifecycle: BrowserVaultLifecycle,
    client: DesktopBridgeClient = koinInject(),
) {
    val state by client.state.collectAsState()
    var localLifecycleStarted by remember { mutableStateOf(false) }

    LaunchedEffect(client) {
        client.start()
    }
    LaunchedEffect(state.phase, browserVaultLifecycle) {
        if (!localLifecycleStarted && state.phase.usesLocalVault()) {
            browserVaultLifecycle.start()
            localLifecycleStarted = true
        }
    }

    when (state.phase) {
        DesktopPhase.UNSUPPORTED,
        DesktopPhase.STANDALONE,
        DesktopPhase.MISSING -> App()

        DesktopPhase.CONNECTING,
        DesktopPhase.STOPPED,
        DesktopPhase.PAIRING,
        DesktopPhase.LOCKED,
        DesktopPhase.MANUAL,
        DesktopPhase.CONNECTED,
        DesktopPhase.ERROR -> TwoFacTheme {
            RemoteDesktopScreen(state = state, client = client)
        }
    }
}

private fun DesktopPhase.usesLocalVault(): Boolean = when (this) {
    DesktopPhase.UNSUPPORTED,
    DesktopPhase.STANDALONE,
    DesktopPhase.MISSING -> true

    DesktopPhase.CONNECTING,
    DesktopPhase.STOPPED,
    DesktopPhase.PAIRING,
    DesktopPhase.LOCKED,
    DesktopPhase.MANUAL,
    DesktopPhase.CONNECTED,
    DesktopPhase.ERROR -> false
}
