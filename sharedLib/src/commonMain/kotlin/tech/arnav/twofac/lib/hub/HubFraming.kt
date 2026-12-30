package tech.arnav.twofac.lib.hub

import tech.arnav.twofac.lib.PublicApi

/** Native-messaging-style little-endian length-prefixed frame codec. */
@PublicApi
object HubFrameCodec {
    const val HEADER_SIZE_BYTES = 4

    fun encode(payload: ByteArray): ByteArray {
        validateLength(payload.size.toLong())
        return ByteArray(HEADER_SIZE_BYTES + payload.size).also { framed ->
            val length = payload.size
            framed[0] = (length and 0xff).toByte()
            framed[1] = ((length ushr 8) and 0xff).toByte()
            framed[2] = ((length ushr 16) and 0xff).toByte()
            framed[3] = ((length ushr 24) and 0xff).toByte()
            payload.copyInto(framed, destinationOffset = HEADER_SIZE_BYTES)
        }
    }

    internal fun validateLength(length: Long) {
        if (length <= 0L) {
            throw HubProtocolException("Hub frames require a non-empty payload")
        }
        if (length > HubProtocol.MAX_MESSAGE_SIZE_BYTES) {
            throw HubProtocolException("Hub frame payload exceeds ${HubProtocol.MAX_MESSAGE_SIZE_BYTES} bytes")
        }
    }
}

/**
 * Incremental frame decoder. Input chunks may split headers or payloads and may contain multiple frames.
 * A rejected length leaves the decoder reset so a caller can terminate or restart the connection safely.
 */
@PublicApi
class HubFrameDecoder {
    private var pending = ByteArray(0)

    fun append(chunk: ByteArray): List<ByteArray> {
        if (chunk.isNotEmpty()) {
            val combined = ByteArray(pending.size + chunk.size)
            pending.copyInto(combined)
            chunk.copyInto(combined, destinationOffset = pending.size)
            pending = combined
        }

        val frames = mutableListOf<ByteArray>()
        while (pending.size >= HubFrameCodec.HEADER_SIZE_BYTES) {
            val payloadLength = readLength(pending)
            try {
                HubFrameCodec.validateLength(payloadLength)
            } catch (exception: HubProtocolException) {
                pending = ByteArray(0)
                throw exception
            }

            val frameLength = HubFrameCodec.HEADER_SIZE_BYTES.toLong() + payloadLength
            if (pending.size.toLong() < frameLength) break

            frames += pending.copyOfRange(HubFrameCodec.HEADER_SIZE_BYTES, frameLength.toInt())
            pending = pending.copyOfRange(frameLength.toInt(), pending.size)
        }
        return frames
    }

    fun pendingByteCount(): Int = pending.size

    fun reset() {
        pending = ByteArray(0)
    }

    private fun readLength(bytes: ByteArray): Long {
        return (bytes[0].toLong() and 0xffL) or
            ((bytes[1].toLong() and 0xffL) shl 8) or
            ((bytes[2].toLong() and 0xffL) shl 16) or
            ((bytes[3].toLong() and 0xffL) shl 24)
    }
}
