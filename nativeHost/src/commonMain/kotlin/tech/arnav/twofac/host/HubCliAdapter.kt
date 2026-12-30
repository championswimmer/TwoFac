package tech.arnav.twofac.host

import tech.arnav.twofac.lib.hub.DesktopHubDescriptor

/**
 * Minimal native-platform surface consumed by the CLI.
 * Browser stdio framing and native-messaging protocol entry points remain private.
 */
interface HubCliConnection : AutoCloseable {
    fun read(): ByteArray?
    fun write(bytes: ByteArray): Boolean
    override fun close()
}

/** Trust-checked Desktop Hub adapter shared with the native messaging host. */
object HubCliPlatformAdapter {
    fun descriptorPath(): String = NativeHostPaths.descriptorPath()

    fun readDescriptor(path: String = descriptorPath()): ByteArray? =
        HostPlatform.readDescriptor(path)

    fun connect(descriptor: DesktopHubDescriptor): HubCliConnection? =
        HostPlatform.connect(descriptor)?.let(::HubCliConnectionAdapter)

    fun desktopPath(): String? = HostPlatform.cliDesktopPath()

    fun launchDesktop(path: String): Boolean = HostPlatform.launchCliDesktop(path)
}

private class HubCliConnectionAdapter(private val delegate: HostConnection) : HubCliConnection {
    override fun read(): ByteArray? = delegate.read()
    override fun write(bytes: ByteArray): Boolean = delegate.write(bytes)
    override fun close() = delegate.close()
}
