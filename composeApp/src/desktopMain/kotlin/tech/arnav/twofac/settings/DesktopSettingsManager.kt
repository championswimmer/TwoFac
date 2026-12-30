package tech.arnav.twofac.settings

import ca.gosyer.appdirs.AppDirs
import io.github.xxfast.kstore.KStore
import io.github.xxfast.kstore.file.storeOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.Serializable
import tech.arnav.twofac.hub.BrowserIntegrationManifestRegistrar
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Paths

typealias PairedClientType = HubClientType

@Serializable
data class PairedClientRecord(
    val clientId: String,
    val clientType: HubClientType,
    val displayName: String,
    val tokenHash: String,
    val pairedAtEpochMillis: Long,
    val lastSeenEpochMillis: Long,
)

data class DesktopClientAccessInvalidation(
    val clientId: String? = null,
    val clientType: HubClientType? = null,
)

@Serializable
internal data class DesktopSettings(
    val trayIconEnabled: Boolean = false,
    val showUpcomingCode: Boolean = true,
    val cliIntegrationEnabled: Boolean = false,
    val browserIntegrationEnabled: Boolean = false,
    val pairedClients: List<PairedClientRecord> = emptyList(),
    val revokedClientIds: Set<String> = emptySet(),
    @Serializable(with = SafePasswordReauthenticationPolicySerializer::class)
    val passwordReauthenticationPolicy: PasswordReauthenticationPolicy = PasswordReauthenticationPolicy(),
)

private object DesktopSettingsStore {
    private val appDirs = AppDirs {
        appName = "TwoFac"
        appAuthor = "tech.arnav"
        macOS.useSpaceBetweenAuthorAndApp = false
    }

    val store: KStore<DesktopSettings>? by lazy {
        try {
            val dir = appDirs.getUserDataDir()
            SystemFileSystem.createDirectories(Path(dir))
            val filePath = Path(dir, "desktop_settings.json")
            migrateLegacyBooleanSettingsIfNeeded(filePath)
            ensureDesktopSettingsFileExists(filePath)
            storeOf(
                file = filePath,
                default = DesktopSettings(),
            )
        } catch (e: Exception) {
            println("Failed to initialize desktop settings store: ${e.message}")
            null
        }
    }
}

private fun migrateLegacyBooleanSettingsIfNeeded(filePath: Path) {
    if (!SystemFileSystem.exists(filePath)) return

    val raw = try {
        Files.readString(Paths.get(filePath.toString())).trim()
    } catch (_: Exception) {
        return
    }

    if (raw != "true" && raw != "false") return

    val migratedJson = """{"trayIconEnabled":$raw,"showUpcomingCode":true}"""
    SystemFileSystem.sink(filePath).buffered().use { sink ->
        sink.write(migratedJson.encodeToByteArray())
        sink.flush()
    }
}

private fun ensureDesktopSettingsFileExists(filePath: Path) {
    if (SystemFileSystem.exists(filePath)) return
    val defaultJson = """{"trayIconEnabled":false,"showUpcomingCode":true}"""
    SystemFileSystem.sink(filePath).buffered().use { sink ->
        sink.write(defaultJson.encodeToByteArray())
        sink.flush()
    }
}

class DesktopSettingsManager internal constructor(
    private val store: KStore<DesktopSettings>? = DesktopSettingsStore.store,
    private val browserManifestRegistrar: BrowserIntegrationManifestRegistrar? = null,
) {

    private val browserManifestMutex = Mutex()

    private val _accessInvalidations = MutableSharedFlow<DesktopClientAccessInvalidation>(
        extraBufferCapacity = 64,
    )
    val accessInvalidations: SharedFlow<DesktopClientAccessInvalidation> =
        _accessInvalidations.asSharedFlow()

    // These must stay suspend (no runBlocking): callers may run on the UI thread, which the
    // store's coroutines also need, so blocking it deadlocks the app.
    private suspend fun currentSettings(): DesktopSettings {
        return try {
            store?.get() ?: failClosedDesktopSettings()
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            failClosedDesktopSettings()
        }
    }

    private suspend fun updateSettings(update: (DesktopSettings) -> DesktopSettings) {
        try {
            val current = currentSettings()
            store?.set(update(current))
        } catch (e: Exception) {
            println("Failed to save desktop settings: ${e.message}")
        }
    }

    private suspend fun requireUpdateSettings(update: (DesktopSettings) -> DesktopSettings) {
        val backingStore = checkNotNull(store) { "Desktop settings store is unavailable" }
        backingStore.set(update(backingStore.get() ?: DesktopSettings()))
    }

    internal suspend fun loadDesktopSettings(): DesktopSettings = currentSettings()

    suspend fun isTrayIconEnabled(): Boolean {
        return currentSettings().trayIconEnabled
    }

    val isTrayIconEnabledFlow: Flow<Boolean> = store?.updates
        ?.map { (it ?: failClosedDesktopSettings()).trayIconEnabled }
        ?.catch { failure ->
            if (failure is CancellationException) throw failure
            emit(false)
        }
        ?: flowOf(false)

    suspend fun setTrayIconEnabled(enabled: Boolean) {
        updateSettings { it.copy(trayIconEnabled = enabled) }
    }

    val isCliIntegrationEnabledFlow: Flow<Boolean> = store?.updates
        ?.map { (it ?: failClosedDesktopSettings()).cliIntegrationEnabled }
        ?.catch { emit(false) }
        ?: flowOf(false)

    val isBrowserIntegrationEnabledFlow: Flow<Boolean> = store?.updates
        ?.map { (it ?: failClosedDesktopSettings()).browserIntegrationEnabled }
        ?.catch { emit(false) }
        ?: flowOf(false)

    val pairedClientsFlow: Flow<List<PairedClientRecord>> = store?.updates
        ?.map { (it ?: failClosedDesktopSettings()).pairedClients }
        ?.catch { emit(emptyList()) }
        ?: flowOf(emptyList())

    suspend fun setCliIntegrationEnabled(enabled: Boolean) {
        val affected = if (enabled) emptyList() else currentSettings().pairedClients.filter {
            it.clientType == HubClientType.CLI
        }
        requireUpdateSettings { it.copy(cliIntegrationEnabled = enabled) }
        affected.forEach { _accessInvalidations.tryEmit(DesktopClientAccessInvalidation(clientId = it.clientId)) }
        if (!enabled) {
            _accessInvalidations.tryEmit(DesktopClientAccessInvalidation(clientType = HubClientType.CLI))
        }
    }

    suspend fun setBrowserIntegrationEnabled(enabled: Boolean) {
        val affected = if (enabled) emptyList() else currentSettings().pairedClients.filter {
            it.clientType != HubClientType.CLI
        }
        requireUpdateSettings { it.copy(browserIntegrationEnabled = enabled) }
        affected.forEach { _accessInvalidations.tryEmit(DesktopClientAccessInvalidation(clientId = it.clientId)) }
        if (!enabled) {
            listOf(
                HubClientType.CHROME_EXTENSION,
                HubClientType.FIREFOX_EXTENSION,
                HubClientType.OTHER,
            ).forEach {
                _accessInvalidations.tryEmit(DesktopClientAccessInvalidation(clientType = it))
            }
        }
        synchronizeBrowserManifest()
    }

    internal suspend fun synchronizeBrowserIntegrationRegistration() {
        synchronizeBrowserManifest()
    }

    private suspend fun synchronizeBrowserManifest() {
        val registrar = browserManifestRegistrar ?: return
        try {
            browserManifestMutex.withLock {
                val enabled = currentSettings().browserIntegrationEnabled
                withContext(Dispatchers.IO) {
                    registrar.synchronize(enabled)
                }
            }
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            println("Failed to synchronize native messaging manifests: ${failure.message}")
        }
    }

    internal suspend fun savePairedClient(client: PairedClientRecord) {
        requireUpdateSettings { settings ->
            settings.copy(
                pairedClients = settings.pairedClients.filterNot { it.clientId == client.clientId } + client,
                revokedClientIds = settings.revokedClientIds - client.clientId,
            )
        }
    }

    internal suspend fun markClientSeen(clientId: String, seenAtEpochMillis: Long) {
        updateSettings { settings ->
            settings.copy(
                pairedClients = settings.pairedClients.map {
                    if (it.clientId == clientId && it.lastSeenEpochMillis < seenAtEpochMillis) {
                        it.copy(lastSeenEpochMillis = seenAtEpochMillis)
                    } else {
                        it
                    }
                },
            )
        }
    }

    suspend fun revokeClient(clientId: String) {
        requireUpdateSettings { settings ->
            settings.copy(
                pairedClients = settings.pairedClients.filterNot { it.clientId == clientId },
                revokedClientIds = settings.revokedClientIds + clientId,
            )
        }
        _accessInvalidations.tryEmit(DesktopClientAccessInvalidation(clientId = clientId))
    }

    suspend fun loadAppPreferences(): AppPreferences {
        return currentSettings().toAppPreferences()
    }

    val appPreferencesFlow: Flow<AppPreferences> = store?.updates
        ?.map {
            (it ?: failClosedDesktopSettings()).toAppPreferences()
        }
        ?.catch { failure ->
            if (failure is CancellationException) throw failure
            emit(failClosedDesktopSettings().toAppPreferences())
        }
        ?: flowOf(failClosedDesktopSettings().toAppPreferences())

    suspend fun setShowUpcomingCode(enabled: Boolean) {
        updateSettings { it.copy(showUpcomingCode = enabled) }
    }

    suspend fun setPasswordReauthenticationPolicy(policy: PasswordReauthenticationPolicy) {
        updateSettings { it.copy(passwordReauthenticationPolicy = policy) }
    }

    private fun DesktopSettings.toAppPreferences(): AppPreferences = AppPreferences(
        showUpcomingCode = showUpcomingCode,
        passwordReauthenticationPolicy = passwordReauthenticationPolicy,
    )
}

private fun failClosedDesktopSettings() = DesktopSettings(
    passwordReauthenticationPolicy = PasswordReauthenticationPolicy(
        interval = tech.arnav.twofac.lib.security.PasswordReauthenticationInterval.TWO_DAYS,
    ),
)
