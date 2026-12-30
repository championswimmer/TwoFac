package tech.arnav.twofac.lib.hub

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import tech.arnav.twofac.lib.PublicApi

@PublicApi
object HubProtocolCodec {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun encodeRequest(request: HubRequest): ByteArray {
        validateRequest(request)
        return encode(json.encodeToString(HubRequest.serializer(), request))
    }

    fun decodeRequest(bytes: ByteArray): HubRequest {
        val request = json.decodeFromString(HubRequest.serializer(), decode(bytes))
        validateRequest(request)
        return request
    }

    fun encodeResponse(response: HubResponse): ByteArray {
        validateResponse(response)
        return encode(json.encodeToString(HubResponse.serializer(), response))
    }

    fun decodeResponse(bytes: ByteArray): HubResponse {
        val response = json.decodeFromString(HubResponse.serializer(), decode(bytes))
        validateResponse(response)
        return response
    }

    fun encodeEvent(event: HubEvent): ByteArray {
        validateEvent(event)
        return encode(json.encodeToString(HubEvent.serializer(), event))
    }

    fun decodeEvent(bytes: ByteArray): HubEvent {
        val event = json.decodeFromString(HubEvent.serializer(), decode(bytes))
        validateEvent(event)
        return event
    }

    /** Determine the envelope kind without accepting request-, response-, or event-specific unknown fields. */
    fun decodeType(bytes: ByteArray): HubMessageType {
        val root = json.parseToJsonElement(decode(bytes)).jsonObject
        val type = root["type"] ?: throw HubProtocolException("Missing hub message type")
        return json.decodeFromJsonElement(HubMessageType.serializer(), type)
    }

    fun <T> encodePayload(value: T, serializer: KSerializer<T>): JsonElement =
        json.encodeToJsonElement(serializer, value)

    fun <T> decodePayload(element: JsonElement, serializer: KSerializer<T>): T =
        json.decodeFromJsonElement(serializer, element)

    private fun validateRequest(request: HubRequest) {
        validateHeader(request.protocolVersion, request.id, request.type, HubMessageType.REQUEST)
        requireValidMethod(request.method, request = true)
    }

    private fun validateResponse(response: HubResponse) {
        validateHeader(response.protocolVersion, response.id, response.type, HubMessageType.RESPONSE)
        requireValidMethod(response.method, request = true)
        if ((response.result == null) == (response.error == null)) {
            throw HubProtocolException("Hub responses require exactly one of result or error")
        }
        if (response.error != null && response.error.message.isBlank()) {
            throw HubProtocolException("Hub error messages must not be blank")
        }
    }

    private fun validateEvent(event: HubEvent) {
        validateHeader(event.protocolVersion, event.id, event.type, HubMessageType.EVENT)
        requireValidMethod(event.method, request = false)
    }

    private fun validateHeader(
        protocolVersion: String,
        id: String,
        actualType: HubMessageType,
        expectedType: HubMessageType,
    ) {
        if (actualType != expectedType) {
            throw HubProtocolException("Expected $expectedType hub message, received $actualType")
        }
        if (id.isBlank()) {
            throw HubProtocolException("Hub message ids must not be blank")
        }
        if (!HubProtocol.isCompatible(protocolVersion)) {
            throw HubProtocolException("Unsupported hub protocol version: $protocolVersion")
        }
    }

    private fun requireValidMethod(method: HubMethod, request: Boolean) {
        val isEvent = method == HubMethod.VAULT_LOCKED ||
            method == HubMethod.VAULT_UNLOCKED ||
            method == HubMethod.ACCOUNTS_CHANGED ||
            method == HubMethod.HUB_SHUTTING_DOWN
        if (isEvent == request) {
            val expected = if (request) "request or response" else "event"
            throw HubProtocolException("Hub method $method is not valid for a $expected message")
        }
    }

    private fun encode(value: String): ByteArray {
        val bytes = value.encodeToByteArray()
        if (bytes.size > HubProtocol.MAX_MESSAGE_SIZE_BYTES) {
            throw HubProtocolException("Hub message exceeds ${HubProtocol.MAX_MESSAGE_SIZE_BYTES} bytes")
        }
        return bytes
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) {
            throw HubProtocolException("Hub message must not be empty")
        }
        if (bytes.size > HubProtocol.MAX_MESSAGE_SIZE_BYTES) {
            throw HubProtocolException("Hub message exceeds ${HubProtocol.MAX_MESSAGE_SIZE_BYTES} bytes")
        }
        return bytes.decodeToString()
    }
}
