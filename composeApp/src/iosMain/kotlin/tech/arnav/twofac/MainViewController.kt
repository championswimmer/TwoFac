package tech.arnav.twofac

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import tech.arnav.twofac.di.iosBackupModule
import tech.arnav.twofac.di.iosBiometricModule
import tech.arnav.twofac.di.iosCompanionSyncModule
import tech.arnav.twofac.di.iosOnboardingModule
import tech.arnav.twofac.di.iosQrModule
import tech.arnav.twofac.session.IosBiometricSessionManager
import tech.arnav.twofac.session.VaultUnlockCoordinator

private val iosLifecycleScope = CoroutineScope(
    SupervisorJob() + Dispatchers.Main.immediate,
)
private object IosLifecycleKoin : KoinComponent

fun MainViewController() = ComposeUIViewController {
    initKoin {
        modules(
            iosCompanionSyncModule(),
            iosBiometricModule,
            iosQrModule,
            iosOnboardingModule,
            iosBackupModule,
        )
    }
    App()
}

fun onIosApplicationStart() {
    iosLifecycleScope.launch {
        val coordinator = IosLifecycleKoin.get<VaultUnlockCoordinator>()
        coordinator.initialize()
        IosLifecycleKoin.get<IosBiometricSessionManager>().onLifecycleAccess()
    }
}

fun onIosApplicationForeground() {
    iosLifecycleScope.launch {
        val coordinator = IosLifecycleKoin.get<VaultUnlockCoordinator>()
        if (
            !coordinator.state.value.permitsNonManualUnlock &&
            coordinator.state.value.reason == null
        ) {
            coordinator.initialize()
        }
        IosLifecycleKoin.get<IosBiometricSessionManager>().onForeground()
    }
}
