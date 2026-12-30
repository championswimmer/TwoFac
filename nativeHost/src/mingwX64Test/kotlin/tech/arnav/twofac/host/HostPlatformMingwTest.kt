package tech.arnav.twofac.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostPlatformMingwTest {
    @Test
    fun resolvesDesktopDescriptorUnderRoamingAppData() {
        val path = assertNotNull(platformDescriptorPath())
        assertTrue(path.isNotBlank())
        assertTrue(
            path.endsWith("\\tech.arnav\\TwoFac\\desktop-hub.json", ignoreCase = true),
            path,
        )
    }

    @Test
    fun formatsSidFromWindowsBinaryRepresentation() {
        val sid = byteArrayOf(
            1, 5,
            0, 0, 0, 0, 0, 5,
            0x15, 0, 0, 0,
            0xe8.toByte(), 0x03, 0, 0,
            0xd0.toByte(), 0x07, 0, 0,
            0xb8.toByte(), 0x0b, 0, 0,
            0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(),
        )

        assertEquals("S-1-5-21-1000-2000-3000-4294967295", sidToString(sid))
    }

    @Test
    fun rejectsMalformedSids() {
        assertNull(sidToString(byteArrayOf(1, 1, 0, 0, 0, 0, 0, 5)))
        assertNull(sidToString(byteArrayOf(2, 0, 0, 0, 0, 0, 0, 5)))
        assertNull(sidToString(byteArrayOf(1, 16, 0, 0, 0, 0, 0, 5)))
    }

    @Test
    fun requiresLocalPipeForCurrentSid() {
        val sid = "S-1-5-21-1000-2000-3000-1001"
        assertTrue(isExpectedPipeEndpoint("\\\\.\\pipe\\tech.arnav.twofac.hub.$sid", sid))
        assertTrue(isExpectedPipeEndpoint("\\\\.\\PIPE\\TECH.ARNAV.TWOFAC.HUB.$sid", sid))
        assertFalse(isExpectedPipeEndpoint("\\\\other-host\\pipe\\tech.arnav.twofac.hub.$sid", sid))
        assertFalse(isExpectedPipeEndpoint("\\\\.\\pipe\\tech.arnav.twofac.hub.$sid.extra", sid))
        assertFalse(isExpectedPipeEndpoint("\\\\.\\pipe\\tech.arnav.twofac.hub.S-1-5-18", sid))
    }

    @Test
    fun derivesOnlyTheFixedSiblingDesktopExecutable() {
        assertEquals(
            "C:\\Program Files\\TwoFac\\TwoFac.exe",
            desktopSiblingPath("C:\\Program Files\\TwoFac\\twofac-native-host.exe"),
        )
        assertEquals(
            "C:\\Program Files\\TwoFac\\TwoFac.exe",
            desktopSiblingPath("C:\\Program Files\\TwoFac\\TWOFAC-NATIVE-HOST.EXE"),
        )
        assertNull(desktopSiblingPath("C:\\Program Files\\TwoFac\\twofac.exe"))
        assertNull(desktopSiblingPath("twofac-native-host.exe"))
    }
}
