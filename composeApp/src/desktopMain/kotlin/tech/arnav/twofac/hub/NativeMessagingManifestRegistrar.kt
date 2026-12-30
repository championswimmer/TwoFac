package tech.arnav.twofac.hub

import com.sun.jna.platform.win32.Advapi32
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.IntByReference
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.attribute.UserPrincipal
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val NATIVE_MESSAGING_HOST_NAME = "tech.arnav.twofac.host"
internal const val CHROME_RELEASE_EXTENSION_ID = "albmfcdjbemaakmaemedjdnlmbbggkbg"
internal const val FIREFOX_RELEASE_EXTENSION_ID = "twofac@arnav.tech"

internal enum class DesktopPlatform {
    LINUX,
    MACOS,
    WINDOWS,
}

internal enum class BrowserFamily(val manifestType: NativeManifestType) {
    CHROME(NativeManifestType.CHROMIUM),
    CHROMIUM(NativeManifestType.CHROMIUM),
    BRAVE(NativeManifestType.CHROMIUM),
    EDGE(NativeManifestType.CHROMIUM),
    VIVALDI(NativeManifestType.CHROMIUM),
    ARC(NativeManifestType.CHROMIUM),
    FIREFOX(NativeManifestType.FIREFOX),
}

internal enum class NativeManifestType {
    CHROMIUM,
    FIREFOX,
}

internal data class NativeMessagingTarget(
    val browser: BrowserFamily,
    val manifestPath: Path,
    val registryPath: String? = null,
    val installMarkers: Set<Path> = emptySet(),
)

internal data class NativeMessagingPlatformPaths(
    val platform: DesktopPlatform,
    val home: Path,
    val localAppData: Path,
    val programFiles: List<Path>,
    val pathDirectories: List<Path>,
) {
    fun targets(): List<NativeMessagingTarget> = when (platform) {
        DesktopPlatform.LINUX -> linuxTargets()
        DesktopPlatform.MACOS -> macOsTargets()
        DesktopPlatform.WINDOWS -> windowsTargets()
    }

    private fun linuxTargets(): List<NativeMessagingTarget> {
        val config = home.resolve(".config")
        val commands = pathDirectories
        return listOf(
            target(BrowserFamily.CHROME, config.resolve("google-chrome/NativeMessagingHosts"), listOf(config.resolve("google-chrome")) + commands.map { it.resolve("google-chrome") }),
            target(BrowserFamily.CHROMIUM, config.resolve("chromium/NativeMessagingHosts"), listOf(config.resolve("chromium")) + commands.map { it.resolve("chromium") } + commands.map { it.resolve("chromium-browser") }),
            target(BrowserFamily.BRAVE, config.resolve("BraveSoftware/Brave-Browser/NativeMessagingHosts"), listOf(config.resolve("BraveSoftware/Brave-Browser")) + commands.map { it.resolve("brave-browser") } + commands.map { it.resolve("brave") }),
            target(BrowserFamily.EDGE, config.resolve("microsoft-edge/NativeMessagingHosts"), listOf(config.resolve("microsoft-edge")) + commands.map { it.resolve("microsoft-edge") }),
            target(BrowserFamily.VIVALDI, config.resolve("vivaldi/NativeMessagingHosts"), listOf(config.resolve("vivaldi")) + commands.map { it.resolve("vivaldi") } + commands.map { it.resolve("vivaldi-stable") }),
            target(BrowserFamily.FIREFOX, home.resolve(".mozilla/native-messaging-hosts"), listOf(home.resolve(".mozilla/firefox")) + commands.map { it.resolve("firefox") }),
        )
    }

    private fun macOsTargets(): List<NativeMessagingTarget> {
        val support = home.resolve("Library/Application Support")
        return listOf(
            macTarget(BrowserFamily.CHROME, support.resolve("Google/Chrome"), listOf("/Applications/Google Chrome.app")),
            macTarget(BrowserFamily.CHROMIUM, support.resolve("Chromium"), listOf("/Applications/Chromium.app")),
            macTarget(BrowserFamily.BRAVE, support.resolve("BraveSoftware/Brave-Browser"), listOf("/Applications/Brave Browser.app")),
            macTarget(BrowserFamily.EDGE, support.resolve("Microsoft Edge"), listOf("/Applications/Microsoft Edge.app")),
            macTarget(BrowserFamily.VIVALDI, support.resolve("Vivaldi"), listOf("/Applications/Vivaldi.app")),
            macTarget(BrowserFamily.ARC, support.resolve("Arc/User Data"), listOf("/Applications/Arc.app")),
            macTarget(
                BrowserFamily.FIREFOX,
                support.resolve("Mozilla"),
                listOf("/Applications/Firefox.app"),
                profileMarkers = listOf(support.resolve("Firefox")),
            ),
        )
    }

    private fun macTarget(
        browser: BrowserFamily,
        profileRoot: Path,
        applications: List<String>,
        profileMarkers: List<Path> = listOf(profileRoot),
    ): NativeMessagingTarget {
        val applicationPaths = applications.map { Paths.get(it) }
        val userApplications = applicationPaths.map { home.resolve("Applications").resolve(it.fileName) }
        return target(
            browser,
            profileRoot.resolve("NativeMessagingHosts"),
            profileMarkers + applicationPaths + userApplications,
        )
    }

    private fun windowsTargets(): List<NativeMessagingTarget> {
        val manifests = localAppData.resolve("TwoFac/NativeMessagingHosts")
        return listOf(
            windowsTarget(BrowserFamily.CHROME, manifests.resolve("$NATIVE_MESSAGING_HOST_NAME.chromium.json"), "Software\\Google\\Chrome\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", "Google\\Chrome\\Application\\chrome.exe"),
            windowsTarget(BrowserFamily.CHROMIUM, manifests.resolve("$NATIVE_MESSAGING_HOST_NAME.chromium.json"), "Software\\Chromium\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", "Chromium\\Application\\chromium.exe"),
            windowsTarget(BrowserFamily.EDGE, manifests.resolve("$NATIVE_MESSAGING_HOST_NAME.chromium.json"), "Software\\Microsoft\\Edge\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", "Microsoft\\Edge\\Application\\msedge.exe"),
            windowsTarget(BrowserFamily.BRAVE, manifests.resolve("$NATIVE_MESSAGING_HOST_NAME.chromium.json"), "Software\\BraveSoftware\\Brave-Browser\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", "BraveSoftware\\Brave-Browser\\Application\\brave.exe"),
            windowsTarget(BrowserFamily.FIREFOX, manifests.resolve("$NATIVE_MESSAGING_HOST_NAME.firefox.json"), "Software\\Mozilla\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", "Mozilla Firefox\\firefox.exe"),
        )
    }

    private fun windowsTarget(
        browser: BrowserFamily,
        manifestPath: Path,
        registryPath: String,
        programFilesRelativePath: String,
    ): NativeMessagingTarget {
        val profileMarker = localAppData.resolve(browser.windowsProfileDirectory())
        return NativeMessagingTarget(
            browser = browser,
            manifestPath = manifestPath,
            registryPath = registryPath,
            installMarkers = setOf(profileMarker) + programFiles.map { it.resolve(programFilesRelativePath) },
        )
    }

    private fun BrowserFamily.windowsProfileDirectory(): String = when (this) {
        BrowserFamily.CHROME -> "Google/Chrome"
        BrowserFamily.CHROMIUM -> "Chromium"
        BrowserFamily.EDGE -> "Microsoft/Edge"
        BrowserFamily.BRAVE -> "BraveSoftware/Brave-Browser"
        BrowserFamily.FIREFOX -> "Mozilla/Firefox"
        BrowserFamily.VIVALDI, BrowserFamily.ARC -> error("Not registered on Windows")
    }

    private fun target(browser: BrowserFamily, directory: Path, markers: List<Path>) = NativeMessagingTarget(
        browser = browser,
        manifestPath = directory.resolve("$NATIVE_MESSAGING_HOST_NAME.json"),
        installMarkers = markers.toSet(),
    )

    companion object {
        private fun safeSystemPath(value: String): Path? =
            value.takeIf(String::isNotBlank)?.let { runCatching { Paths.get(it) }.getOrNull() }

        fun current(): NativeMessagingPlatformPaths {
            val osName = System.getProperty("os.name").lowercase()
            val platform = when {
                osName.contains("mac") -> DesktopPlatform.MACOS
                osName.contains("win") -> DesktopPlatform.WINDOWS
                else -> DesktopPlatform.LINUX
            }
            val env = System.getenv()
            val home = Paths.get(System.getProperty("user.home"))
            val localAppData = env["LOCALAPPDATA"]?.let(::safeSystemPath) ?: home.resolve("AppData/Local")
            val programFiles = listOfNotNull(env["ProgramFiles"], env["ProgramFiles(x86)"])
                .mapNotNull(::safeSystemPath)
            val pathDirectories = env["PATH"].orEmpty().split(System.getProperty("path.separator"))
                .filter(String::isNotBlank)
                .mapNotNull(::safeSystemPath)
            return NativeMessagingPlatformPaths(platform, home, localAppData, programFiles, pathDirectories)
        }
    }
}

internal interface NativeMessagingWindowsRegistry {
    fun setDefaultValue(key: String, value: String)
    fun removeKey(key: String)
}

internal object HkcuNativeMessagingRegistry : NativeMessagingWindowsRegistry {
    override fun setDefaultValue(key: String, value: String) {
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, key)
        check(Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key)) {
            "Unable to create native messaging registry key"
        }
        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, key, value)
    }

    override fun removeKey(key: String) {
        if (Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key)) {
            Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, key)
        }
    }
}

internal data class NativeMessagingRegistrationResult(
    val registeredBrowsers: Set<BrowserFamily> = emptySet(),
    val failures: List<String> = emptyList(),
) {
    val isSuccessful: Boolean get() = failures.isEmpty()
}

internal interface BrowserIntegrationManifestRegistrar {
    fun synchronize(enabled: Boolean): NativeMessagingRegistrationResult
}

internal class DesktopNativeMessagingManifestRegistrar(
    private val paths: NativeMessagingPlatformPaths = NativeMessagingPlatformPaths.current(),
    private val registry: NativeMessagingWindowsRegistry = HkcuNativeMessagingRegistry,
    private val properties: Map<String, String?> = debugAndPackagingProperties(),
    private val processCommand: Path? = currentProcessCommand(),
    private val exists: (Path) -> Boolean = Files::exists,
    private val executable: (Path) -> Boolean = Files::isExecutable,
    private val logger: (String) -> Unit = { println(it) },
) : BrowserIntegrationManifestRegistrar {

    override fun synchronize(enabled: Boolean): NativeMessagingRegistrationResult {
        val failures = mutableListOf<String>()
        val targets = paths.targets()
        if (isDebugDevelopmentRun() && !hasCompleteDebugOverride()) {
            val message = "Native host debug registration skipped: helper path and extension ID are both required"
            failures += message
            logger(message)
            return NativeMessagingRegistrationResult(failures = failures)
        }
        val chromeExtensionId = if (enabled) resolveChromiumExtensionId(failures) else null
        if (enabled && chromeExtensionId == null) {
            // An incomplete or malformed debug run must not erase manifests created by a packaged app.
            return NativeMessagingRegistrationResult(failures = failures)
        }
        val helper = if (enabled) resolveAndValidateHelperOrNull(failures) else null

        // Disable and a missing packaged helper clear every known stale entry, including entries for
        // browsers no longer installed or belonging to an older app location. Broken debug runs do
        // not touch potentially valid packaged manifests.
        if (!enabled || helper == null && !isDebugDevelopmentRun()) {
            for (target in targets.distinctCleanupTargets()) {
                runIsolated(failures, "unregister ${target.browser.name.lowercase()}") {
                    removeTarget(target)
                }
            }
            return NativeMessagingRegistrationResult(failures = failures)
        }

        if (helper == null) return NativeMessagingRegistrationResult(failures = failures)
        val registered = linkedSetOf<BrowserFamily>()

        val installedTargets = targets.filter { it.isInstalled() }
        for (target in targets) {
            if (target !in installedTargets) {
                runIsolated(failures, "clean stale ${target.browser.name.lowercase()} registration") {
                    removeTarget(
                        target,
                        removeManifest = installedTargets.none { it.manifestPath == target.manifestPath },
                    )
                }
                continue
            }
            runIsolated(failures, "register ${target.browser.name.lowercase()}") {
                val contents = manifestContents(target.browser.manifestType, helper, chromeExtensionId!!)
                atomicPrivateWrite(target.manifestPath, contents)
                target.registryPath?.let { registry.setDefaultValue(it, target.manifestPath.toString()) }
                registered += target.browser
            }
        }
        return NativeMessagingRegistrationResult(registeredBrowsers = registered, failures = failures)
    }

    private fun NativeMessagingTarget.isInstalled(): Boolean = installMarkers.any { exists(it) }

    private fun resolveAndValidateHelperOrNull(failures: MutableList<String>): Path? {
        return try {
            val packagedLauncher = properties[JPACKAGE_APP_PATH_PROPERTY]?.takeIf(String::isNotBlank)?.let(Paths::get)
            val debugDevelopmentRun = isDebugDevelopmentRun()
            val helper = when {
                packagedLauncher != null -> siblingHelper(packagedLauncher, paths.platform)
                debugDevelopmentRun -> properties[DEBUG_HELPER_PATH_PROPERTY]!!
                    .let(Paths::get)
                else -> siblingHelper(processCommand ?: error("Unable to locate the Desktop launcher"), paths.platform)
            }.toAbsolutePath().normalize()
            validateHelper(helper, executable, allowKexe = debugDevelopmentRun)
            helper
        } catch (failure: Exception) {
            failures += "Native host helper is unavailable: ${failure.message ?: failure.javaClass.simpleName}"
            logger("Failed to resolve native messaging helper: ${failure.message}")
            null
        }
    }

    private fun isDebugDevelopmentRun(): Boolean {
        if (properties[JPACKAGE_APP_PATH_PROPERTY]?.isNotBlank() == true) return false
        val command = processCommand?.fileName?.toString()?.lowercase().orEmpty()
        return command == "java" || command == "java.exe"
    }

    private fun hasCompleteDebugOverride(): Boolean =
        !properties[DEBUG_HELPER_PATH_PROPERTY].isNullOrBlank() &&
            !properties[DEBUG_EXTENSION_ID_PROPERTY].isNullOrBlank()

    private fun resolveChromiumExtensionId(failures: MutableList<String>): String? {
        val debugId = properties[DEBUG_EXTENSION_ID_PROPERTY]?.takeIf(String::isNotBlank)
        if (isDebugDevelopmentRun()) {
            if (debugId == null || !CHROME_EXTENSION_ID_PATTERN.matches(debugId)) {
                failures += "Debug extension ID is invalid"
                logger("Ignoring unsafe native messaging debug extension ID")
                return null
            }
            return debugId
        }
        if (!isDebugDevelopmentRun() && debugId != null) {
            logger("Ignoring native messaging debug extension ID in a packaged/non-Java runtime")
        }
        return CHROME_RELEASE_EXTENSION_ID
    }

    private fun removeTarget(target: NativeMessagingTarget, removeManifest: Boolean = true) {
        target.registryPath?.let(registry::removeKey)
        if (removeManifest) {
            Files.deleteIfExists(target.manifestPath)
        }
    }

    private fun List<NativeMessagingTarget>.distinctCleanupTargets(): List<NativeMessagingTarget> =
        distinctBy { listOf(it.manifestPath.toString(), it.registryPath) }

    private fun runIsolated(failures: MutableList<String>, operation: String, action: () -> Unit) {
        try {
            action()
        } catch (failure: Exception) {
            val message = "$operation failed: ${failure.message ?: failure.javaClass.simpleName}"
            failures += message
            logger(message)
        }
    }

    private companion object {
        const val JPACKAGE_APP_PATH_PROPERTY = "jpackage.app-path"
        const val DEBUG_HELPER_PATH_PROPERTY = "twofac.nativeHost.debugPath"
        const val DEBUG_EXTENSION_ID_PROPERTY = "twofac.nativeHost.debugExtensionId"
        val CHROME_EXTENSION_ID_PATTERN = Regex("[a-p]{32}")

        fun debugAndPackagingProperties(): Map<String, String?> = mapOf(
            JPACKAGE_APP_PATH_PROPERTY to System.getProperty(JPACKAGE_APP_PATH_PROPERTY),
            DEBUG_HELPER_PATH_PROPERTY to System.getProperty(DEBUG_HELPER_PATH_PROPERTY),
            DEBUG_EXTENSION_ID_PROPERTY to System.getProperty(DEBUG_EXTENSION_ID_PROPERTY),
        )
    }
}

internal fun siblingHelper(launcher: Path, platform: DesktopPlatform): Path {
    val expectedLauncher = if (platform == DesktopPlatform.WINDOWS) "TwoFac.exe" else "TwoFac"
    check(launcher.fileName?.toString().equals(expectedLauncher, ignoreCase = platform == DesktopPlatform.WINDOWS)) {
        "Unexpected Desktop launcher path"
    }
    val helperName = if (platform == DesktopPlatform.WINDOWS) "twofac-native-host.exe" else "twofac-native-host"
    return launcher.resolveSibling(helperName)
}

internal fun validateHelper(
    helper: Path,
    executable: (Path) -> Boolean = Files::isExecutable,
    allowKexe: Boolean = false,
) {
    val allowedNames = buildSet {
        add("twofac-native-host")
        add("twofac-native-host.exe")
        if (allowKexe) add("twofac-native-host.kexe")
    }
    check(helper.fileName?.toString() in allowedNames) { "Native host helper has an unexpected name" }
    check(Files.isRegularFile(helper, LinkOption.NOFOLLOW_LINKS)) { "Native host helper is not a regular file" }
    check(!Files.isSymbolicLink(helper)) { "Native host helper must not be a symbolic link" }
    check(executable(helper)) { "Native host helper is not executable" }
    val posix = Files.getFileAttributeView(
        helper,
        PosixFileAttributeView::class.java,
        LinkOption.NOFOLLOW_LINKS,
    )?.readAttributes()
    if (posix != null) {
        check(isTrustedPosixOwner(posix.owner())) { "Native host helper is owned by another user" }
        check(PosixFilePermission.GROUP_WRITE !in posix.permissions() && PosixFilePermission.OTHERS_WRITE !in posix.permissions()) {
            "Native host helper is writable by another user"
        }
    } else {
        validatePrivateAcl(helper)
    }
}

internal fun manifestContents(type: NativeManifestType, helper: Path, chromeExtensionId: String): ByteArray {
    val manifest = buildJsonObject {
        put("name", NATIVE_MESSAGING_HOST_NAME)
        put("description", "TwoFac Desktop native messaging host")
        put("path", helper.toString())
        put("type", "stdio")
        if (type == NativeManifestType.CHROMIUM) {
            put("allowed_origins", buildJsonArray { add("chrome-extension://$chromeExtensionId/") })
        } else {
            put("allowed_extensions", buildJsonArray { add(FIREFOX_RELEASE_EXTENSION_ID) })
        }
    }
    return manifest.toString().toByteArray(StandardCharsets.UTF_8)
}

internal fun atomicPrivateWrite(path: Path, contents: ByteArray) {
    val directory = path.parent ?: error("Manifest path must have a parent")
    ensurePrivateDirectory(directory)
    var temporary: Path? = null
    try {
        temporary = if (supportsPosixAttributes()) {
            Files.createTempFile(
                directory,
                ".${path.fileName}.",
                ".tmp",
                PosixFilePermissions.asFileAttribute(privateFilePermissions()),
            )
        } else {
            Files.createTempFile(directory, ".${path.fileName}.", ".tmp")
        }
        Files.write(temporary, contents, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
        restrictPrivateFile(temporary)
        Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        temporary = null
        restrictPrivateFile(path)
    } finally {
        temporary?.let(Files::deleteIfExists)
    }
}

private fun ensurePrivateDirectory(directory: Path) {
    if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
        check(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(directory)) {
            "Manifest directory is not a safe directory"
        }
        val posix = Files.getFileAttributeView(
            directory,
            PosixFileAttributeView::class.java,
            LinkOption.NOFOLLOW_LINKS,
        )?.readAttributes()
        if (posix != null) {
            check(isTrustedPosixOwner(posix.owner())) {
                "Manifest directory is owned by another user"
            }
            check(PosixFilePermission.GROUP_WRITE !in posix.permissions() && PosixFilePermission.OTHERS_WRITE !in posix.permissions()) {
                "Manifest directory is writable by another user"
            }
        }
        return
    }
    if (supportsPosixAttributes()) {
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(privateDirectoryPermissions()))
        Files.setPosixFilePermissions(directory, privateDirectoryPermissions())
    } else {
        Files.createDirectories(directory)
        restrictPrivateAcl(directory)
    }
}

private fun restrictPrivateFile(path: Path) {
    if (supportsPosixAttributes()) {
        Files.setPosixFilePermissions(path, privateFilePermissions())
    } else {
        restrictPrivateAcl(path)
    }
}

private fun supportsPosixAttributes(): Boolean =
    java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")

private fun isTrustedPosixOwner(owner: UserPrincipal): Boolean {
    val name = owner.name.substringAfterLast('\\')
    return name == System.getProperty("user.name") || name == "root"
}

internal val WINDOWS_WRITE_PERMISSIONS: Set<AclEntryPermission> = setOf(
    AclEntryPermission.DELETE,
    AclEntryPermission.DELETE_CHILD,
    AclEntryPermission.WRITE_DATA,
    AclEntryPermission.APPEND_DATA,
    AclEntryPermission.WRITE_ATTRIBUTES,
    AclEntryPermission.WRITE_NAMED_ATTRS,
    AclEntryPermission.WRITE_ACL,
    AclEntryPermission.WRITE_OWNER,
)

private fun validatePrivateAcl(path: Path) {
    val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)
        ?: error("Native host security attributes are unavailable")
    check(WindowsSecurityIdentity.isTrusted(view.owner)) { "Native host file is owned by another user" }
    val unsafe = view.acl.any { entry ->
        entry.type() == AclEntryType.ALLOW &&
            entry.permissions().any { it in WINDOWS_WRITE_PERMISSIONS } &&
            !WindowsSecurityIdentity.isTrusted(entry.principal())
    }
    check(!unsafe) { "Native host file is writable by another user" }
}

private object WindowsSecurityIdentity {
    private val trustedSids: Set<String> by lazy {
        setOf(
            currentProcessUserSid(),
            wellKnownSid(WinNT.WELL_KNOWN_SID_TYPE.WinLocalSystemSid),
            wellKnownSid(WinNT.WELL_KNOWN_SID_TYPE.WinBuiltinAdministratorsSid),
        )
    }

    fun isTrusted(principal: UserPrincipal): Boolean = sidOf(principal) in trustedSids

    private fun sidOf(principal: UserPrincipal): String {
        val name = principal.name
        return if (name.startsWith("S-", ignoreCase = true)) {
            name.uppercase()
        } else {
            Advapi32Util.getAccountByName(name).sidString.uppercase()
        }
    }

    private fun currentProcessUserSid(): String {
        val token = WinNT.HANDLEByReference()
        check(Advapi32.INSTANCE.OpenProcessToken(
            Kernel32.INSTANCE.GetCurrentProcess(),
            WinNT.TOKEN_QUERY,
            token,
        )) { "Unable to inspect the current process token" }
        return try {
            Advapi32Util.getTokenAccount(token.value).sidString.uppercase()
        } finally {
            Kernel32.INSTANCE.CloseHandle(token.value)
        }
    }

    private fun wellKnownSid(sidType: Int): String {
        val sid = WinNT.PSID(WinNT.SECURITY_MAX_SID_SIZE)
        val size = IntByReference(WinNT.SECURITY_MAX_SID_SIZE)
        check(Advapi32.INSTANCE.CreateWellKnownSid(sidType, null, sid, size)) {
            "Unable to resolve a trusted Windows SID"
        }
        return sid.sidString.uppercase()
    }
}

private fun restrictPrivateAcl(path: Path) {
    val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)
        ?: error("Native host security attributes are unavailable")
    val ownerOnly = AclEntry.newBuilder()
        .setType(AclEntryType.ALLOW)
        .setPrincipal(view.owner)
        .setPermissions(AclEntryPermission.values().toSet())
        .build()
    view.acl = listOf(ownerOnly)
    validatePrivateAcl(path)
}

private fun privateDirectoryPermissions(): Set<PosixFilePermission> = setOf(
    PosixFilePermission.OWNER_READ,
    PosixFilePermission.OWNER_WRITE,
    PosixFilePermission.OWNER_EXECUTE,
)

private fun privateFilePermissions(): Set<PosixFilePermission> = setOf(
    PosixFilePermission.OWNER_READ,
    PosixFilePermission.OWNER_WRITE,
)

internal fun currentProcessCommand(): Path? = ProcessHandle.current().info().command().orElse(null)?.let(Paths::get)
