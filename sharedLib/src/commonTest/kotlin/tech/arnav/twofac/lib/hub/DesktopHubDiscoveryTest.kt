package tech.arnav.twofac.lib.hub

import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DesktopHubDiscoveryTest {
    private val descriptor = DesktopHubDescriptor(
        desktopVersion = "1.2.3",
        executablePath = "/Applications/TwoFac.app",
        endpoint = "/tmp/twofac-hub.sock",
        pid = 1234,
        updatedAtEpochMillis = 1_700_000_000_000,
    )

    @Test
    fun descriptorRoundTrips() {
        assertEquals(descriptor, DesktopHubDescriptorCodec.decode(DesktopHubDescriptorCodec.encode(descriptor)))
    }

    @Test
    fun detectionStatesAreDeterministic() {
        assertEquals(
            DesktopHubDetectionState.DESKTOP_RUNNING,
            DesktopHubDiscovery.detect(descriptor, true, true, true, true),
        )
        assertEquals(
            DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING,
            DesktopHubDiscovery.detect(descriptor, true, false, true, false),
        )
        assertEquals(
            DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING,
            DesktopHubDiscovery.detect(descriptor, true, true, false, true),
        )
        assertEquals(
            DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING,
            DesktopHubDiscovery.detect(null, true, false, false, false),
        )
        assertEquals(
            DesktopHubDetectionState.DESKTOP_NOT_INSTALLED,
            DesktopHubDiscovery.detect(null, false, false, false, false),
        )
    }

    @Test
    fun invalidDescriptorCannotBeReportedRunning() {
        val incompatible = descriptor.copy(protocolVersion = "2.0")

        assertEquals(
            DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING,
            DesktopHubDiscovery.detect(incompatible, true, true, true, true),
        )
        assertFailsWith<HubProtocolException> {
            DesktopHubDescriptorCodec.encode(incompatible)
        }
    }

    @Test
    fun descriptorCodecRejectsUnknownFieldsAndSchemaVersions() {
        val unknownField = """{"schemaVersion":1,"protocolVersion":"1.0","desktopVersion":"1","executablePath":"x","endpoint":"y","pid":1,"updatedAtEpochMillis":2,"extra":true}"""

        assertFailsWith<SerializationException> {
            DesktopHubDescriptorCodec.decode(unknownField.encodeToByteArray())
        }
        assertFailsWith<HubProtocolException> {
            DesktopHubDescriptorCodec.encode(descriptor.copy(schemaVersion = 2))
        }
    }
}
