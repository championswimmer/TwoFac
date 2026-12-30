package tech.arnav.twofac.hub

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class NativeMessagingManifestRegistrarTest {
    @Test
    fun `maps every required Linux manifest path`() {
        val home = Files.createTempDirectory("twofac-paths-")
        val targets = linuxPaths(home).targets().associateBy { it.browser }

        assertEquals(home.resolve(".config/google-chrome/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.CHROME]!!.manifestPath)
        assertEquals(home.resolve(".config/chromium/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.CHROMIUM]!!.manifestPath)
        assertEquals(home.resolve(".config/BraveSoftware/Brave-Browser/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.BRAVE]!!.manifestPath)
        assertEquals(home.resolve(".config/microsoft-edge/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.EDGE]!!.manifestPath)
        assertEquals(home.resolve(".config/vivaldi/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.VIVALDI]!!.manifestPath)
        assertEquals(home.resolve(".mozilla/native-messaging-hosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.FIREFOX]!!.manifestPath)
    }

    @Test
    fun `maps every required macOS manifest path`() {
        val home = Files.createTempDirectory("twofac-paths-")
        val support = home.resolve("Library/Application Support")
        val targets = macPaths(home).targets().associateBy { it.browser }

        assertEquals(support.resolve("Google/Chrome/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.CHROME]!!.manifestPath)
        assertEquals(support.resolve("Chromium/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.CHROMIUM]!!.manifestPath)
        assertEquals(support.resolve("BraveSoftware/Brave-Browser/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.BRAVE]!!.manifestPath)
        assertEquals(support.resolve("Microsoft Edge/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.EDGE]!!.manifestPath)
        assertEquals(support.resolve("Vivaldi/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.VIVALDI]!!.manifestPath)
        assertEquals(support.resolve("Arc/User Data/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.ARC]!!.manifestPath)
        assertEquals(support.resolve("Mozilla/NativeMessagingHosts/$NATIVE_MESSAGING_HOST_NAME.json"), targets[BrowserFamily.FIREFOX]!!.manifestPath)
        assertFalse(targets[BrowserFamily.CHROME]!!.installMarkers.any { it.toString() == "/Applications/Chromium.app" })
        assertTrue(targets[BrowserFamily.FIREFOX]!!.installMarkers.contains(support.resolve("Firefox")))
    }

    @Test
    fun `maps Windows manifest files and per-user registry keys`() {
        val root = Files.createTempDirectory("twofac-paths-")
        val targets = windowsPaths(root).targets().associateBy { it.browser }
        val manifestRoot = root.resolve("local/TwoFac/NativeMessagingHosts")

        assertEquals(manifestRoot.resolve("$NATIVE_MESSAGING_HOST_NAME.chromium.json"), targets[BrowserFamily.CHROME]!!.manifestPath)
        assertEquals(manifestRoot.resolve("$NATIVE_MESSAGING_HOST_NAME.firefox.json"), targets[BrowserFamily.FIREFOX]!!.manifestPath)
        assertEquals("Software\\Google\\Chrome\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", targets[BrowserFamily.CHROME]!!.registryPath)
        assertEquals("Software\\Chromium\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", targets[BrowserFamily.CHROMIUM]!!.registryPath)
        assertEquals("Software\\Microsoft\\Edge\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", targets[BrowserFamily.EDGE]!!.registryPath)
        assertEquals("Software\\BraveSoftware\\Brave-Browser\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", targets[BrowserFamily.BRAVE]!!.registryPath)
        assertEquals("Software\\Mozilla\\NativeMessagingHosts\\$NATIVE_MESSAGING_HOST_NAME", targets[BrowserFamily.FIREFOX]!!.registryPath)
    }

    @Test
    fun `only writes manifests for detected browsers without wildcard origin`() {
        val home = Files.createTempDirectory("twofac-register-")
        val helper = packagedHelper(home.resolve("app/bin"))
        Files.createDirectories(home.resolve(".config/google-chrome"))
        Files.createDirectories(home.resolve(".mozilla/firefox"))
        val registrar = registrar(linuxPaths(home), helper)

        val result = registrar.synchronize(true)

        assertTrue(result.isSuccessful)
        assertEquals(setOf(BrowserFamily.CHROME, BrowserFamily.FIREFOX), result.registeredBrowsers)
        val chrome = linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath
        val firefox = linuxPaths(home).targets().first { it.browser == BrowserFamily.FIREFOX }.manifestPath
        assertTrue(Files.exists(chrome))
        assertTrue(Files.exists(firefox))
        assertTrue(chrome.readText().contains("chrome-extension://$CHROME_RELEASE_EXTENSION_ID/"))
        assertFalse(chrome.readText().contains("*"))
        assertTrue(firefox.readText().contains("\"allowed_extensions\":[\"$FIREFOX_RELEASE_EXTENSION_ID\"]"))
        assertFalse(Files.exists(linuxPaths(home).targets().first { it.browser == BrowserFamily.VIVALDI }.manifestPath.parent))
    }

    @Test
    fun `manifest and directory are private and replacement leaves no temporary file`() {
        if (isWindows()) return
        val home = Files.createTempDirectory("twofac-private-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        val registrar = registrar(linuxPaths(home), packagedHelper(home.resolve("app/bin")))

        registrar.synchronize(true)
        val target = linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath
        registrar.synchronize(true)

        assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(target))
        assertEquals(
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
            Files.getPosixFilePermissions(target.parent),
        )
        assertEquals(1, Files.list(target.parent).use { stream -> stream.toList().size })
    }

    @Test
    fun `missing helper cleans stale registration even when requested enabled`() {
        val home = Files.createTempDirectory("twofac-missing-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        val helper = packagedHelper(home.resolve("app/bin"))
        assertTrue(registrar(linuxPaths(home), helper).synchronize(true).isSuccessful)
        val target = linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath
        assertTrue(Files.exists(target))
        Files.delete(helper)

        val result = registrar(linuxPaths(home), helper, appPath = helper.resolveSibling("TwoFac")).synchronize(true)

        assertFalse(Files.exists(target))
        assertTrue(result.failures.any { it.contains("helper is unavailable") })
    }

    @Test
    fun `startup synchronization updates a moved package path`() {
        val home = Files.createTempDirectory("twofac-moved-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        val oldHelper = packagedHelper(home.resolve("old/TwoFac/bin"))
        val newHelper = packagedHelper(home.resolve("new/TwoFac/bin"))
        registrar(linuxPaths(home), oldHelper).synchronize(true)
        val target = linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath
        assertEquals(oldHelper.toString(), manifestValue(target, "path"))

        registrar(linuxPaths(home), newHelper).synchronize(true)

        assertEquals(newHelper.toString(), manifestValue(target, "path"))
    }

    @Test
    fun `debug helper and extension ID are accepted only for Java development launch`() {
        val home = Files.createTempDirectory("twofac-debug-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        val debugHelper = executableHelper(home.resolve("development/twofac-native-host"))
        val debugId = "abcdefghijklmnopabcdefghijklmnop"
        val debugProperties = mapOf(
            "jpackage.app-path" to null,
            "twofac.nativeHost.debugPath" to debugHelper.toString(),
            "twofac.nativeHost.debugExtensionId" to debugId,
        )
        val debug = DesktopNativeMessagingManifestRegistrar(
            paths = linuxPaths(home),
            properties = debugProperties,
            processCommand = home.resolve("jdk/bin/java"),
            logger = {},
        ).synchronize(true)
        assertTrue(debug.isSuccessful)
        val target = linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath
        assertTrue(target.readText().contains(debugId))

        val packagedDirectory = home.resolve("packaged/bin")
        val packagedHelper = packagedHelper(packagedDirectory)
        DesktopNativeMessagingManifestRegistrar(
            paths = linuxPaths(home),
            properties = debugProperties + ("jpackage.app-path" to packagedDirectory.resolve("TwoFac").toString()),
            processCommand = home.resolve("jdk/bin/java"),
            logger = {},
        ).synchronize(true)
        assertEquals(packagedHelper.toString(), manifestValue(target, "path"))
        assertTrue(target.readText().contains(CHROME_RELEASE_EXTENSION_ID))
        assertFalse(target.readText().contains(debugId))
    }

    @Test
    fun `blank or partial debug runs do not overwrite packaged manifests`() {
        val home = Files.createTempDirectory("twofac-debug-blank-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        val packagedHelper = packagedHelper(home.resolve("packaged/bin"))
        registrar(linuxPaths(home), packagedHelper).synchronize(true)
        val target = linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath
        val packagedManifest = target.readText()

        listOf(
            mapOf("twofac.nativeHost.debugPath" to null, "twofac.nativeHost.debugExtensionId" to null),
            mapOf("twofac.nativeHost.debugPath" to home.resolve("dev/twofac-native-host").toString(), "twofac.nativeHost.debugExtensionId" to null),
        ).forEach { debugProperties ->
            val result = DesktopNativeMessagingManifestRegistrar(
                paths = linuxPaths(home),
                properties = debugProperties,
                processCommand = home.resolve("jdk/bin/java"),
                logger = {},
            ).synchronize(true)

            assertFalse(result.isSuccessful)
            assertEquals(packagedManifest, target.readText())
            debugRegistrar(linuxPaths(home), debugProperties, home.resolve("jdk/bin/java"))
                .synchronize(false)
            assertEquals(packagedManifest, target.readText())
        }
    }

    @Test
    fun `kexe helper name is debug-only`() {
        val home = Files.createTempDirectory("twofac-kexe-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        val kexe = executableHelper(home.resolve("development/twofac-native-host.kexe"))

        validateHelper(kexe, allowKexe = true)
        assertFailsWith<IllegalStateException> { validateHelper(kexe) }
        val result = debugRegistrar(
            linuxPaths(home),
            mapOf(
                "twofac.nativeHost.debugPath" to kexe.toString(),
                "twofac.nativeHost.debugExtensionId" to "abcdefghijklmnopabcdefghijklmnop",
            ),
            home.resolve("jdk/bin/java"),
        ).synchronize(true)
        assertTrue(result.isSuccessful)
        assertEquals(
            kexe.toString(),
            manifestValue(
                linuxPaths(home).targets().first { it.browser == BrowserFamily.CHROME }.manifestPath,
                "path",
            ),
        )
    }

    @Test
    fun `existing browser shared manifest directory is not chmoded or removed`() {
        if (isWindows()) return
        val home = Files.createTempDirectory("twofac-shared-dir-")
        val shared = home.resolve(".config/google-chrome/NativeMessagingHosts")
        Files.createDirectories(shared)
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"))
        val helper = packagedHelper(home.resolve("app/bin"))
        val registrar = registrar(linuxPaths(home), helper)

        registrar.synchronize(true)
        assertEquals(PosixFilePermissions.fromString("rwxr-xr-x"), Files.getPosixFilePermissions(shared))
        registrar.synchronize(false)

        assertTrue(Files.isDirectory(shared))
        assertEquals(PosixFilePermissions.fromString("rwxr-xr-x"), Files.getPosixFilePermissions(shared))
    }

    @Test
    fun `group or world writable existing manifest directory is rejected without chmod`() {
        if (isWindows()) return
        val home = Files.createTempDirectory("twofac-unsafe-dir-")
        val shared = home.resolve(".config/google-chrome/NativeMessagingHosts")
        Files.createDirectories(shared)
        val unsafe = PosixFilePermissions.fromString("rwxrwx---")
        Files.setPosixFilePermissions(shared, unsafe)

        val result = registrar(linuxPaths(home), packagedHelper(home.resolve("app/bin"))).synchronize(true)

        assertFalse(result.isSuccessful)
        assertTrue(result.failures.any { it.contains("writable by another user") })
        assertFalse(Files.exists(shared.resolve("$NATIVE_MESSAGING_HOST_NAME.json")))
        assertEquals(unsafe, Files.getPosixFilePermissions(shared))
    }

    @Test
    fun `registration fault for one browser does not block another`() {
        val home = Files.createTempDirectory("twofac-fault-")
        Files.createDirectories(home.resolve(".config/google-chrome"))
        Files.writeString(home.resolve(".config/google-chrome/NativeMessagingHosts"), "blocking file")
        Files.createDirectories(home.resolve(".mozilla/firefox"))
        val result = registrar(linuxPaths(home), packagedHelper(home.resolve("app/bin"))).synchronize(true)

        assertEquals(setOf(BrowserFamily.FIREFOX), result.registeredBrowsers)
        assertTrue(result.failures.any { it.startsWith("register chrome failed") })
        assertTrue(Files.exists(linuxPaths(home).targets().first { it.browser == BrowserFamily.FIREFOX }.manifestPath))
    }

    @Test
    fun `unsafe and symlink helpers are rejected`() {
        if (isWindows()) return
        val home = Files.createTempDirectory("twofac-helper-")
        val helper = executableHelper(home.resolve("app/twofac-native-host"))
        Files.setPosixFilePermissions(helper, setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OTHERS_WRITE))
        assertFailsWith<IllegalStateException> { validateHelper(helper) }

        val link = home.resolve("linked/twofac-native-host")
        Files.createDirectories(link.parent)
        Files.createSymbolicLink(link, helper)
        assertFailsWith<IllegalStateException> { validateHelper(link) }
    }

    @Test
    fun `Windows registration uses HKCU and cleans registry even without helper`() {
        val root = Files.createTempDirectory("twofac-windows-")
        val paths = windowsPaths(root)
        val helper = packagedHelper(root.resolve("app/bin"), windows = true)
        Files.createDirectories(root.resolve("local/Google/Chrome"))
        val registry = RecordingRegistry()
        val registrar = DesktopNativeMessagingManifestRegistrar(
            paths = paths,
            registry = registry,
            properties = mapOf("jpackage.app-path" to helper.resolveSibling("TwoFac.exe").toString()),
            processCommand = helper.resolveSibling("TwoFac.exe"),
            logger = {},
        )

        assertTrue(registrar.synchronize(true).isSuccessful)
        assertEquals(1, registry.values.size)
        assertTrue(registry.values.keys.single().startsWith("Software\\Google\\Chrome\\NativeMessagingHosts\\"))
        Files.delete(helper)
        registrar.synchronize(true)

        assertTrue(registry.values.isEmpty())
        assertTrue(registry.removed.count { it.startsWith("Software\\") } >= paths.targets().size)
        assertFalse(Files.exists(paths.targets().first { it.browser == BrowserFamily.CHROME }.manifestPath))
    }

    private fun debugRegistrar(
        paths: NativeMessagingPlatformPaths,
        properties: Map<String, String?>,
        processCommand: Path,
    ) = DesktopNativeMessagingManifestRegistrar(
        paths = paths,
        properties = properties,
        processCommand = processCommand,
        logger = {},
    )

    private fun registrar(paths: NativeMessagingPlatformPaths, helper: Path, appPath: Path = helper.resolveSibling(if (paths.platform == DesktopPlatform.WINDOWS) "TwoFac.exe" else "TwoFac")) =
        DesktopNativeMessagingManifestRegistrar(
            paths = paths,
            registry = RecordingRegistry(),
            properties = mapOf("jpackage.app-path" to appPath.toString()),
            processCommand = appPath,
            logger = {},
        )

    private fun linuxPaths(home: Path) = NativeMessagingPlatformPaths(
        platform = DesktopPlatform.LINUX,
        home = home,
        localAppData = home.resolve("local"),
        programFiles = emptyList(),
        pathDirectories = listOf(home.resolve("bin")),
    )

    private fun macPaths(home: Path) = NativeMessagingPlatformPaths(
        platform = DesktopPlatform.MACOS,
        home = home,
        localAppData = home.resolve("local"),
        programFiles = emptyList(),
        pathDirectories = emptyList(),
    )

    private fun windowsPaths(root: Path) = NativeMessagingPlatformPaths(
        platform = DesktopPlatform.WINDOWS,
        home = root.resolve("home"),
        localAppData = root.resolve("local"),
        programFiles = listOf(root.resolve("Program Files")),
        pathDirectories = emptyList(),
    )

    private fun packagedHelper(directory: Path, windows: Boolean = false): Path {
        Files.createDirectories(directory)
        val launcher = directory.resolve(if (windows) "TwoFac.exe" else "TwoFac")
        Files.writeString(launcher, "launcher")
        return executableHelper(directory.resolve(if (windows) "twofac-native-host.exe" else "twofac-native-host"))
    }

    private fun executableHelper(path: Path): Path {
        Files.createDirectories(path.parent)
        Files.writeString(path, "helper")
        if (path.fileSystem.supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
        }
        return path
    }
}

private fun manifestValue(path: Path, key: String): String =
    Json.parseToJsonElement(path.readText()).jsonObject.getValue(key).jsonPrimitive.content

private fun isWindows(): Boolean = System.getProperty("os.name").lowercase().contains("windows")

private class RecordingRegistry : NativeMessagingWindowsRegistry {
    val values = mutableMapOf<String, String>()
    val removed = mutableListOf<String>()

    override fun setDefaultValue(key: String, value: String) {
        values[key] = value
    }

    override fun removeKey(key: String) {
        values.remove(key)
        removed += key
    }
}
