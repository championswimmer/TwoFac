package tech.arnav.twofac

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import tech.arnav.twofac.di.wasmBackupModule
import tech.arnav.twofac.di.wasmDesktopBridgeModule
import tech.arnav.twofac.di.wasmOnboardingModule
import tech.arnav.twofac.di.wasmQrModule
import tech.arnav.twofac.di.wasmSessionModule
import tech.arnav.twofac.screens.ExtensionRoot
import tech.arnav.twofac.session.BrowserVaultLifecycle
import tech.arnav.twofac.session.VaultLifecycleController
import tech.arnav.twofac.session.VaultUnlockCoordinator

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val koinApp = initKoin {
        modules(
            wasmSessionModule,
            wasmDesktopBridgeModule,
            wasmQrModule,
            wasmBackupModule,
            wasmOnboardingModule,
        )
    }

    val browserVaultLifecycle = BrowserVaultLifecycle(
        coordinator = VaultLifecycleController(
            koinApp.koin.get<VaultUnlockCoordinator>(),
        ),
    )

    ComposeViewport(document.body!!) {
        ExtensionRoot(browserVaultLifecycle = browserVaultLifecycle)
    }
}
