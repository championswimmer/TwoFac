package tech.arnav.twofac.host

import tech.arnav.twofac.lib.hub.DesktopHubDescriptor

internal actual object HostPlatform {
    actual fun readStdin(): ByteArray? = null
    actual fun writeStdout(bytes: ByteArray): Boolean = false
    actual fun readDescriptor(path: String): ByteArray? = null
    actual fun connect(descriptor: DesktopHubDescriptor): HostConnection? = null
    actual fun desktopPath(): String? = null
    actual fun launchDesktop(path: String): Boolean = false
}
