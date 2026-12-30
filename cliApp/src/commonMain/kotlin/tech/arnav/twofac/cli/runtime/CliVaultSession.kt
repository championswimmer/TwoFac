package tech.arnav.twofac.cli.runtime

import org.koin.core.component.KoinComponent
import tech.arnav.twofac.cli.hub.ResolvedVault
import tech.arnav.twofac.cli.hub.resolveVault
import tech.arnav.twofac.cli.storage.CliConfigStore
import tech.arnav.twofac.cli.storage.CliStorageBackend
import tech.arnav.twofac.lib.TwoFacLib

/** Per-process backend overrides and the lazily resolved vault used by a command or TUI. */
class CliVaultSession(
    private val standalone: () -> TwoFacLib,
    private val configuredBackend: () -> CliStorageBackend = { CliConfigStore.read().storageBackend },
) : AutoCloseable {
    private var backendOverride: CliStorageBackend? = null
    private var launchDesktop: Boolean = false
    private var resolved: ResolvedVault? = null

    fun configure(backend: CliStorageBackend?, launchDesktop: Boolean) {
        check(resolved == null) { "Vault has already been resolved" }
        backendOverride = backend
        this.launchDesktop = launchDesktop
    }

    suspend fun resolve(): ResolvedVault {
        return resolved ?: resolveVault(
            backend = backendOverride ?: configuredBackend(),
            launchDesktop = launchDesktop,
            standalone = standalone,
        ).also { resolved = it }
    }

    override fun close() {
        resolved?.client?.close()
        resolved = null
        backendOverride = null
        launchDesktop = false
    }
}

/** Keeps direct command tests and embedders working even when they only register TwoFacLib. */
fun KoinComponent.cliVaultSession(): CliVaultSession {
    val koin = getKoin()
    return runCatching { koin.get<CliVaultSession>() }.getOrNull()
        ?: CliVaultSession(standalone = { koin.get<TwoFacLib>() })
}
