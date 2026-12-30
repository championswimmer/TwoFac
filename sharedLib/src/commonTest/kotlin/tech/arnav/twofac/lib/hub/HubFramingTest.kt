package tech.arnav.twofac.lib.hub

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HubFramingTest {
    @Test
    fun encodesLittleEndianLengthAndPayload() {
        val payload = byteArrayOf(1, 2, 3)

        assertContentEquals(byteArrayOf(3, 0, 0, 0, 1, 2, 3), HubFrameCodec.encode(payload))
    }

    @Test
    fun decodesFragmentedHeadersAndPayloads() {
        val first = HubFrameCodec.encode("first".encodeToByteArray())
        val second = HubFrameCodec.encode("second".encodeToByteArray())
        val combined = first + second
        val decoder = HubFrameDecoder()

        assertEquals(emptyList(), decoder.append(combined.copyOfRange(0, 2)))
        assertEquals(2, decoder.pendingByteCount())
        assertEquals(0, decoder.append(combined.copyOfRange(2, 6)).size)
        val decoded = decoder.append(combined.copyOfRange(6, combined.size))

        assertEquals(listOf("first", "second"), decoded.map(ByteArray::decodeToString))
        assertEquals(0, decoder.pendingByteCount())
    }

    @Test
    fun oneReadCanContainSeveralFrames() {
        val decoder = HubFrameDecoder()

        val decoded = decoder.append(
            HubFrameCodec.encode("one".encodeToByteArray()) +
                HubFrameCodec.encode("two".encodeToByteArray()),
        )

        assertEquals(listOf("one", "two"), decoded.map(ByteArray::decodeToString))
    }

    @Test
    fun rejectsZeroLengthAndOversizedFrames() {
        val decoder = HubFrameDecoder()
        assertFailsWith<HubProtocolException> {
            HubFrameCodec.encode(ByteArray(0))
        }
        assertFailsWith<HubProtocolException> {
            HubFrameCodec.encode(ByteArray(HubProtocol.MAX_MESSAGE_SIZE_BYTES + 1))
        }
        assertFailsWith<HubProtocolException> {
            decoder.append(byteArrayOf(0, 0, 0, 0))
        }
        assertEquals(0, decoder.pendingByteCount())
        assertFailsWith<HubProtocolException> {
            decoder.append(
                byteArrayOf(1, 0, 16, 0),
            )
        }
        assertEquals(0, decoder.pendingByteCount())
    }

    @Test
    fun resetDropsIncompleteFrame() {
        val decoder = HubFrameDecoder()
        decoder.append(byteArrayOf(5, 0))

        decoder.reset()

        assertEquals(0, decoder.pendingByteCount())
    }
}
