package tech.arnav.twofac.host

import tech.arnav.twofac.lib.hub.DesktopHubDescriptor

/** A blocking, raw byte stream connection to the desktop Hub. */
internal interface HostConnection {
    /** Returns the next raw chunk, or null at EOF. */
    fun read(): ByteArray?

    /** Writes the complete byte sequence, returning false if it cannot be fully written. */
    fun write(bytes: ByteArray): Boolean

    /** Safe to call while [read] is blocked. */
    fun close()
}

internal expect object HostPlatform {
    /** Reads the next raw native-messaging chunk from stdin, or null at EOF. */
    fun readStdin(): ByteArray?

    /** Writes the complete byte sequence to browser stdout. */
    fun writeStdout(bytes: ByteArray): Boolean

    /** Reads a descriptor document, or null when unavailable. */
    fun readDescriptor(path: String): ByteArray?

    fun connect(descriptor: DesktopHubDescriptor): HostConnection?

    fun desktopPath(): String?

    /** Same trusted sibling lookup, but for an installed CLI executable. */
    fun cliDesktopPath(): String?

    fun launchDesktop(path: String): Boolean

    fun launchCliDesktop(path: String): Boolean
}
