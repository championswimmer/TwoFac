package tech.arnav.twofac.app

import android.app.Application
import ca.gosyer.appdirs.impl.attachAppDirs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import tech.arnav.twofac.initKoin
import tech.arnav.twofac.di.androidBackupModule
import tech.arnav.twofac.di.androidBiometricModule
import tech.arnav.twofac.di.androidOnboardingModule
import tech.arnav.twofac.di.androidQrModule
import tech.arnav.twofac.di.androidWearSyncModule
import tech.arnav.twofac.session.AndroidBiometricSessionManager
import tech.arnav.twofac.session.VaultUnlockCoordinator
import tech.arnav.twofac.wear.PhoneCapabilityRegistrar

class TwoFacApplication : Application() {
    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        attachAppDirs()
        PhoneCapabilityRegistrar.register(this)
        initKoin {
            modules(
                androidWearSyncModule(this@TwoFacApplication),
                androidBiometricModule(this@TwoFacApplication) {
                    MainActivity.currentActivityOrThrow()
                },
                androidQrModule,
                androidOnboardingModule,
                androidBackupModule(this@TwoFacApplication) {
                    MainActivity.currentActivityOrThrow()
                },
            )
        }
        checkVaultAccessOnApplicationStart()
    }

    fun checkVaultAccessOnActivityStart() {
        checkVaultAccess(foreground = false)
    }

    fun checkVaultAccessOnForeground() {
        checkVaultAccess(foreground = true)
    }

    private fun checkVaultAccessOnApplicationStart() {
        lifecycleScope.launch {
            val coordinator = GlobalContext.get().get<VaultUnlockCoordinator>()
            coordinator.initialize()
            GlobalContext.get().get<AndroidBiometricSessionManager>().onLifecycleAccess()
        }
    }

    private fun checkVaultAccess(foreground: Boolean) {
        lifecycleScope.launch {
            val coordinator = GlobalContext.get().get<VaultUnlockCoordinator>()
            if (!coordinator.state.value.permitsNonManualUnlock &&
                coordinator.state.value.reason == null
            ) {
                coordinator.initialize()
            }
            val manager = GlobalContext.get().get<AndroidBiometricSessionManager>()
            if (foreground) manager.onForeground() else manager.onLifecycleAccess()
        }
    }
}
