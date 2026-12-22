package tech.arnav.twofac.settings

import ca.gosyer.appdirs.AppDirs
import io.github.xxfast.kstore.KStore
import io.github.xxfast.kstore.file.storeOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.Serializable
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import java.nio.file.Files
import java.nio.file.Paths

@Serializable
internal data class DesktopSettings(
    val trayIconEnabled: Boolean = false,
    val showUpcomingCode: Boolean = true,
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
) {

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
