package tech.arnav.twofac.cli.hub

import kotlinx.coroutines.delay
import tech.arnav.twofac.cli.storage.CliStorageBackend
import tech.arnav.twofac.host.HubCliConnection
import tech.arnav.twofac.host.HubCliPlatformAdapter
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.DesktopHubDescriptor
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState

internal interface HubPlatformAccess {
    fun descriptorPath(): String
    fun readDescriptor(path: String): ByteArray?
    fun connect(descriptor: DesktopHubDescriptor): HubCliConnection?
    fun desktopPath(): String?
    fun launchDesktop(path: String): Boolean
}

private object ProductionHubPlatform : HubPlatformAccess {
    override fun descriptorPath() = HubCliPlatformAdapter.descriptorPath()
    override fun readDescriptor(path: String) = HubCliPlatformAdapter.readDescriptor(path)
    override fun connect(descriptor: DesktopHubDescriptor) = HubCliPlatformAdapter.connect(descriptor)
    override fun desktopPath() = HubCliPlatformAdapter.desktopPath()
    override fun launchDesktop(path: String) = HubCliPlatformAdapter.launchDesktop(path)
}

internal object HubVaultResolver {
    suspend fun resolve(
        backend: CliStorageBackend,
        launchDesktop: Boolean,
        standalone: () -> TwoFacLib,
    ): ResolvedVault = resolve(
        backend = backend,
        launchDesktop = launchDesktop,
        standalone = standalone,
        platform = ProductionHubPlatform,
        retryCount = DEFAULT_RETRY_COUNT,
        retryDelayMillis = DEFAULT_RETRY_DELAY_MILLIS,
    )

    internal suspend fun resolve(
        backend: CliStorageBackend,
        launchDesktop: Boolean,
        standalone: () -> TwoFacLib,
        platform: HubPlatformAccess,
        retryCount: Int,
        retryDelayMillis: Long,
    ): ResolvedVault {
        val path = platform.descriptorPath()
        val rawDescriptor = platform.readDescriptor(path)
        val descriptor = rawDescriptor?.let {
            decodeDescriptor(it) ?: throw CliVaultException(
                "Desktop Hub descriptor is invalid or uses an unsupported protocol; " +
                    "update Desktop and retry",
            )
        }
        val installedPath = platform.desktopPath()
        val stateWithoutLaunch = when {
            installedPath != null || descriptor != null || rawDescriptor != null ->
                DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING
            else -> DesktopHubDetectionState.DESKTOP_NOT_INSTALLED
        }

        if (backend == CliStorageBackend.STANDALONE) {
            val probe = probeRunning(descriptor, platform)
            return standaloneResult(standalone, probe?.state ?: stateWithoutLaunch, probe?.endpoint)
        }

        val existing = connectAndVerify(descriptor, platform)
        if (existing != null) return existing

        if (launchDesktop && descriptorLaunchAllowed(descriptor, installedPath, rawDescriptor)) {
            val trustedPath = installedPath
            if (trustedPath != null && platform.launchDesktop(trustedPath)) {
                repeat(retryCount) {
                    delay(retryDelayMillis)
                    val refreshedBytes = platform.readDescriptor(path)
                    val refreshed = refreshedBytes?.let {
                        decodeDescriptor(it) ?: throw CliVaultException(
                            "Desktop launched with an invalid or unsupported Hub descriptor; " +
                                "update Desktop and retry",
                        )
                    }
                    val connected = connectAndVerify(refreshed, platform)
                    if (connected != null) return connected
                }
                throw CliVaultException(
                    "Desktop launched but its Hub did not become ready within " +
                        "${retryCount * retryDelayMillis} ms; confirm Desktop has started and retry",
                )
            }
        }

        return when (backend) {
            CliStorageBackend.DESKTOP -> throw CliVaultException(
                when (stateWithoutLaunch) {
                    DesktopHubDetectionState.DESKTOP_NOT_INSTALLED ->
                        "Desktop is not installed; use standalone storage or retry with --launch-desktop"
                    else -> "Desktop Hub is not available; retry with --launch-desktop"
                },
            )
            CliStorageBackend.AUTO -> standaloneResult(standalone, stateWithoutLaunch)
            CliStorageBackend.STANDALONE -> error("Handled above")
        }
    }

    private fun probeRunning(
        descriptor: DesktopHubDescriptor?,
        platform: HubPlatformAccess,
    ): ResolvedProbe? {
        if (descriptor == null) return null
        val connection = platform.connect(descriptor) ?: return null
        connection.close()
        return ResolvedProbe(DesktopHubDetectionState.DESKTOP_RUNNING, descriptor.endpoint)
    }

    private suspend fun connectAndVerify(
        descriptor: DesktopHubDescriptor?,
        platform: HubPlatformAccess,
    ): ResolvedVault? {
        if (descriptor == null) return null
        val connection = platform.connect(descriptor) ?: return null
        val client = DesktopHubCliClient(connection)
        try {
            client.start()
            return ResolvedVault(
                client = client,
                state = DesktopHubDetectionState.DESKTOP_RUNNING,
                endpoint = descriptor.endpoint,
            )
        } catch (failure: CliVaultException) {
            client.close()
            // A connection that established but then failed its protocol/auth check must not
            // silently bypass the running Desktop authority by opening the local vault.
            throw failure
        } catch (failure: Throwable) {
            client.close()
            throw CliVaultException("Desktop Hub connection is invalid")
        }
    }

    private fun descriptorLaunchAllowed(
        descriptor: DesktopHubDescriptor?,
        installedPath: String?,
        rawDescriptor: ByteArray?,
    ): Boolean = when {
        installedPath == null -> false
        descriptor == null -> rawDescriptor == null
        else -> descriptor.executablePath == installedPath
    }

    private fun decodeDescriptor(bytes: ByteArray): DesktopHubDescriptor? = try {
        DesktopHubDescriptorCodec.decode(bytes)
    } catch (_: Throwable) {
        null
    }

    private fun standaloneResult(
        standalone: () -> TwoFacLib,
        state: DesktopHubDetectionState?,
        endpoint: String? = null,
    ): ResolvedVault = ResolvedVault(
        client = StandaloneCliClient(standalone()),
        state = state ?: DesktopHubDetectionState.DESKTOP_NOT_INSTALLED,
        endpoint = endpoint,
    )

    private data class ResolvedProbe(
        val state: DesktopHubDetectionState,
        val endpoint: String,
    )

    private const val DEFAULT_RETRY_COUNT = 10
    private const val DEFAULT_RETRY_DELAY_MILLIS = 200L
}
