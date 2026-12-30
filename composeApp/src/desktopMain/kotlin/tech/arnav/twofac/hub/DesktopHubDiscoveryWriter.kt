package tech.arnav.twofac.hub

import tech.arnav.twofac.lib.hub.DesktopHubDescriptor
import tech.arnav.twofac.lib.hub.DesktopHubDescriptorCodec
import tech.arnav.twofac.lib.hub.HubProtocol
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

internal class DesktopHubDiscoveryWriter(
    private val directory: Path,
    private val endpoint: String,
    private val desktopVersion: String,
) {
    private val descriptorPath = directory.resolve("desktop-hub.json")
    private val temporaryPath = directory.resolve("desktop-hub.json.tmp")
    private val pid = ProcessHandle.current().pid()

    fun write() {
        Files.createDirectories(directory)
        val executablePath = ProcessHandle.current().info().command()
            .orElse(System.getProperty("java.home"))
        val descriptor = DesktopHubDescriptor(
            protocolVersion = HubProtocol.CURRENT_VERSION,
            desktopVersion = desktopVersion,
            executablePath = executablePath,
            endpoint = endpoint,
            pid = pid,
            updatedAtEpochMillis = System.currentTimeMillis(),
        )
        try {
            Files.write(temporaryPath, DesktopHubDescriptorCodec.encode(descriptor))
            restrictDescriptorPermissions(temporaryPath)
            Files.move(
                temporaryPath,
                descriptorPath,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            restrictDescriptorPermissions(descriptorPath)
        } finally {
            Files.deleteIfExists(temporaryPath)
        }
    }

    fun clearIfOwned() {
        if (!Files.exists(descriptorPath)) return
        val isOwned = try {
            DesktopHubDescriptorCodec.decode(Files.readAllBytes(descriptorPath)).pid == pid
        } catch (_: Throwable) {
            false
        }
        if (isOwned) Files.deleteIfExists(descriptorPath)
    }

    private fun restrictDescriptorPermissions(path: Path) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        } catch (_: UnsupportedOperationException) {
            // Windows AppData inheritance provides the per-user boundary.
        }
    }
}
