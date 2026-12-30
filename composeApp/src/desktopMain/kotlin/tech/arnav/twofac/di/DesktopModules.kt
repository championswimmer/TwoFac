package tech.arnav.twofac.di

import org.koin.core.qualifier.named
import org.koin.dsl.binds
import org.koin.dsl.module
import tech.arnav.twofac.backup.LocalFileBackupTransport
import tech.arnav.twofac.lib.backup.BackupTransport
import tech.arnav.twofac.onboarding.DesktopOnboardingContributor
import tech.arnav.twofac.onboarding.PlatformOnboardingStepContributor
import tech.arnav.twofac.qr.ClipboardQRCodeReader
import tech.arnav.twofac.qr.DesktopClipboardQRCodeReader
import tech.arnav.twofac.session.BiometricSessionManager
import tech.arnav.twofac.session.DesktopBiometricSessionManager
import tech.arnav.twofac.session.DesktopSecureUnlockBackend
import tech.arnav.twofac.session.MacOSKeychainBackend
import tech.arnav.twofac.session.SecureSessionManager
import tech.arnav.twofac.session.SessionManager
import tech.arnav.twofac.session.UnsupportedDesktopSecureUnlockBackend
import tech.arnav.twofac.session.VaultEventBus
import tech.arnav.twofac.session.VaultUnlockCoordinator
import tech.arnav.twofac.settings.DesktopSettingsManager
import tech.arnav.twofac.hub.BrowserIntegrationManifestRegistrar
import tech.arnav.twofac.hub.DesktopHubDiscoveryWriter
import tech.arnav.twofac.hub.DesktopNativeMessagingManifestRegistrar
import tech.arnav.twofac.hub.DesktopHubEndpoint
import tech.arnav.twofac.hub.DesktopHubPaths
import tech.arnav.twofac.hub.DesktopHubServer
import tech.arnav.twofac.hub.DesktopHubUiEvents
import tech.arnav.twofac.hub.DesktopHubAuthorizationDecision
import tech.arnav.twofac.hub.DesktopHubClientAuthorizer
import tech.arnav.twofac.hub.DesktopHubVaultService
import tech.arnav.twofac.hub.createHubTransport

val desktopBackupModule = module {
    single<BackupTransport>(named("local")) {
        LocalFileBackupTransport()
    }
}

val desktopQrModule = module {
    single<ClipboardQRCodeReader> { DesktopClipboardQRCodeReader() }
}

val desktopSettingsModule = module {
    single<BrowserIntegrationManifestRegistrar> { DesktopNativeMessagingManifestRegistrar() }
    single<DesktopSettingsManager> { DesktopSettingsManager(browserManifestRegistrar = get()) }
}

val desktopOnboardingModule = module {
    single<PlatformOnboardingStepContributor> { DesktopOnboardingContributor() }
}

val desktopHubModule = module {
    single { DesktopHubPaths.forCurrentOs() }
    single { DesktopHubUiEvents() }
    single { DesktopHubClientAuthorizer(get(), get()) }
    single {
        val endpoint = get<DesktopHubEndpoint>()
        DesktopHubDiscoveryWriter(
            directory = endpoint.discoveryDirectory,
            endpoint = endpoint.endpoint,
            desktopVersion = desktopVersion(),
        )
    }
    single {
        DesktopHubVaultService(
            twoFacLib = get(),
            vaultUnlockCoordinator = get(),
            biometricSessionManager = get(),
            accountsViewModel = get(),
            operationGate = get(),
            eventBus = get(),
            clientAuthorizer = get(),
            desktopVersion = desktopVersion(),
        )
    }
    single {
        val clientAuthorizer = get<DesktopHubClientAuthorizer>()
        DesktopHubServer(
            transport = createHubTransport(get()),
            discoveryWriter = get(),
            requestHandler = get<DesktopHubVaultService>(),
            vaultEvents = get<VaultUnlockCoordinator>().events,
            accountEvents = get<VaultEventBus>().accountsChanged,
            clientAccessInvalidations = get<DesktopSettingsManager>().accessInvalidations,
            eventAuthorizer = { request -> clientAuthorizer.authorize(request) is DesktopHubAuthorizationDecision.Authorized },
            uiEvents = get(),
        )
    }
}

private fun desktopVersion(): String =
    System.getProperty("jpackage.app-version")
        ?: DesktopHubServer::class.java.`package`?.implementationVersion
        ?: "dev"

val desktopSessionModule = module {
    val osName = System.getProperty("os.name")?.lowercase() ?: ""
    single<DesktopSecureUnlockBackend> {
        if (osName.contains("mac")) {
            MacOSKeychainBackend()
        } else {
            UnsupportedDesktopSecureUnlockBackend()
        }
    }
    single { DesktopBiometricSessionManager(get(), vaultUnlockCoordinator = get()) } binds arrayOf(
        BiometricSessionManager::class,
        SecureSessionManager::class,
        SessionManager::class,
    )
}
