package tech.arnav.twofac.hub

import ca.gosyer.appdirs.AppDirs
import com.sun.jna.platform.win32.Advapi32Util
import kotlinx.coroutines.flow.asSharedFlow
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.Locale

internal data class DesktopHubEndpoint(
    val endpoint: String,
    val runtimeDirectory: Path?,
    val socketPath: Path?,
    val discoveryDirectory: Path,
)

internal object DesktopHubPaths {
    private val appDirs = AppDirs {
        appName = "TwoFac"
        appAuthor = "tech.arnav"
        macOS.useSpaceBetweenAuthorAndApp = false
    }

    fun forCurrentOs(): DesktopHubEndpoint {
        val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
        val dataDirectory = Path.of(appDirs.getUserDataDir())
        Files.createDirectories(dataDirectory)
        if (os.contains("windows")) {
            val account = Advapi32Util.getAccountByName(System.getProperty("user.name"))
            return DesktopHubEndpoint(
                endpoint = "\\\\.\\pipe\\tech.arnav.twofac.hub.${account.sidString}",
                runtimeDirectory = null,
                socketPath = null,
                discoveryDirectory = dataDirectory,
            )
        }

        val runtimeDirectory = if (os.contains("linux")) {
            System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }?.let(Path::of)
                ?: dataDirectory.resolve("run")
        } else {
            dataDirectory.resolve("run")
        }.resolve("twofac")
        createPrivateDirectory(runtimeDirectory)
        val socketPath = runtimeDirectory.resolve("hub.sock")
        return DesktopHubEndpoint(
            endpoint = socketPath.toString(),
            runtimeDirectory = runtimeDirectory,
            socketPath = socketPath,
            discoveryDirectory = dataDirectory,
        )
    }

    fun createPrivateDirectory(directory: Path) {
        Files.createDirectories(directory)
        try {
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"))
        } catch (_: UnsupportedOperationException) {
            // Windows uses ACLs on the named object rather than POSIX permissions.
        }
    }
}

class DesktopHubUiEvents {
    private val focusRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val focus: kotlinx.coroutines.flow.SharedFlow<Unit> = focusRequests.asSharedFlow()

    fun requestFocus() {
        focusRequests.tryEmit(Unit)
    }
}
