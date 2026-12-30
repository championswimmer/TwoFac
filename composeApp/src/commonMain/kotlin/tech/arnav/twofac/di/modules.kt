package tech.arnav.twofac.di

import org.koin.dsl.module
import tech.arnav.twofac.companion.CompanionSyncCoordinator
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.backup.BackupService
import tech.arnav.twofac.lib.backup.BackupTransport
import tech.arnav.twofac.lib.backup.BackupTransportRegistry
import tech.arnav.twofac.onboarding.BaseCommonOnboardingStepContributor
import tech.arnav.twofac.onboarding.CommonOnboardingStepContributor
import tech.arnav.twofac.onboarding.DefaultOnboardingGuideContextProvider
import tech.arnav.twofac.onboarding.OnboardingAutoShowResolver
import tech.arnav.twofac.onboarding.OnboardingGuideContextProvider
import tech.arnav.twofac.onboarding.OnboardingGuideRegistry
import tech.arnav.twofac.onboarding.OnboardingProgressRepository
import tech.arnav.twofac.onboarding.PlatformOnboardingStepContributor
import tech.arnav.twofac.onboarding.OnboardingProgressStore
import tech.arnav.twofac.onboarding.createOnboardingProgressStore
import tech.arnav.twofac.lib.storage.Storage
import tech.arnav.twofac.qr.CameraQRCodeReader
import tech.arnav.twofac.qr.ClipboardQRCodeReader
import tech.arnav.twofac.settings.AppPreferencesRepository
import tech.arnav.twofac.settings.AppPreferencesPasswordReauthenticationPolicyProvider
import tech.arnav.twofac.settings.createPlatformAppPreferencesRepository
import tech.arnav.twofac.session.PasswordReauthenticationPolicyProvider
import tech.arnav.twofac.session.VaultEventBus
import tech.arnav.twofac.session.VaultOperationGate
import tech.arnav.twofac.session.VaultUnlockCoordinator
import tech.arnav.twofac.storage.FileStorage
import tech.arnav.twofac.storage.createAccountsStore
import tech.arnav.twofac.viewmodels.AccountsViewModel
import tech.arnav.twofac.viewmodels.OnboardingViewModel
import tech.arnav.twofac.viewmodels.SettingsViewModel

val storageModule = module {
    single<Storage> {
        FileStorage(createAccountsStore())
    }
}

val appModule = module {
    single { VaultOperationGate() }
    single { VaultEventBus() }
    single<TwoFacLib> {
        TwoFacLib.initialise(storage = get())
    }
    single {
        VaultUnlockCoordinator(
            twoFacLib = get(),
            policyProvider = get(),
        )
    }
}

val settingsModule = module {
    single<AppPreferencesRepository> { createPlatformAppPreferencesRepository() }
    single<PasswordReauthenticationPolicyProvider> {
        AppPreferencesPasswordReauthenticationPolicyProvider(get())
    }
}

val backupModule = module {
    single<BackupTransportRegistry> {
        BackupTransportRegistry(
            transports = getAll<BackupTransport>(),
        )
    }
    single<BackupService> {
        BackupService(
            twoFacLib = get(),
            transportRegistry = get(),
        )
    }
}

val onboardingModule = module {
    single<CommonOnboardingStepContributor> { BaseCommonOnboardingStepContributor() }
    single { createOnboardingProgressStore() }
    single { OnboardingProgressStore(store = get()) }
    single<OnboardingProgressRepository> { get<OnboardingProgressStore>() }
    single<OnboardingGuideContextProvider> {
        DefaultOnboardingGuideContextProvider(
            twoFacLib = get(),
            vaultUnlockCoordinator = get(),
            sessionManager = getOrNull(),
            cameraQRCodeReader = getOrNull(),
            clipboardQRCodeReader = getOrNull(),
            backupService = getOrNull(),
            companionSyncCoordinator = getOrNull(),
        )
    }
    single {
        OnboardingGuideRegistry(
            commonContributors = getAll<CommonOnboardingStepContributor>(),
            platformContributors = getAll<PlatformOnboardingStepContributor>(),
        )
    }
    single { OnboardingAutoShowResolver() }
}

val viewModelModule = module {
    single<AccountsViewModel> {
        AccountsViewModel(
            twoFacLib = get(),
            vaultUnlockCoordinator = get(),
            companionSyncCoordinator = getOrNull<CompanionSyncCoordinator>(),
            sessionManager = getOrNull(),
            cameraQRCodeReader = getOrNull<CameraQRCodeReader>(),
            clipboardQRCodeReader = getOrNull<ClipboardQRCodeReader>(),
            vaultOperationGate = get(),
            vaultEventBus = get(),
        )
    }
    single<OnboardingViewModel> {
        OnboardingViewModel(
            contextProvider = get(),
            guideRegistry = get(),
            progressStore = get(),
            autoShowResolver = get(),
        )
    }
    single<SettingsViewModel> {
        SettingsViewModel(
            backupService = getOrNull(),
            twoFacLib = getOrNull(),
            vaultUnlockCoordinator = getOrNull(),
            companionSyncCoordinator = getOrNull(),
            sessionManager = getOrNull(),
            appPreferencesRepository = get(),
            accountsViewModel = getOrNull(),
            onboardingViewModel = getOrNull(),
        )
    }
}
