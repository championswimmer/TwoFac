package tech.arnav.twofac.host

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubError
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubMessageType
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubPairClientParams
import tech.arnav.twofac.lib.hub.HubProtocol
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse

internal const val HOST_LAUNCH_METHOD = "hub.launchDesktop"

internal sealed interface BrowserEnvelope {
    data class Hub(val request: HubRequest) : BrowserEnvelope
    data class Launch(val request: HostLaunchRequest) : BrowserEnvelope
}

@Serializable
internal data class HostLaunchRequest(
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val id: String,
    val type: HubMessageType = HubMessageType.REQUEST,
    val method: String,
    val params: JsonElement? = null,
    val clientId: String? = null,
    val clientType: HubClientType? = null,
    val sessionToken: String? = null,
)

internal object HostMessageCodec {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun decodeBrowserRequest(bytes: ByteArray): BrowserEnvelope {
        if (bytes.isEmpty() || bytes.size > HubProtocol.MAX_MESSAGE_SIZE_BYTES) {
            throw IllegalArgumentException("Invalid browser frame size")
        }
        val root = json.parseToJsonElement(bytes.decodeToString()).jsonObject
        val method = root["method"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("Missing browser request method")
        if (method == HOST_LAUNCH_METHOD) {
            val request = json.decodeFromString(HostLaunchRequest.serializer(), bytes.decodeToString())
            validateLaunch(request)
            return BrowserEnvelope.Launch(
                request.copy(clientType = request.clientType ?: HubClientType.CHROME_EXTENSION),
            )
        }

        val request = HubProtocolCodec.decodeRequest(bytes)
        validateBrowserClient(request)
        return BrowserEnvelope.Hub(request.copy(
            clientType = normalizedClientType(request),
        ))
    }

    fun encodeHubRequest(request: HubRequest): ByteArray = HubProtocolCodec.encodeRequest(request)

    fun encodeResponse(response: HubResponse): ByteArray = HubProtocolCodec.encodeResponse(response)

    fun encodeLaunchResponse(
        id: String,
        state: DesktopHubDetectionState,
        canLaunchDesktop: Boolean,
    ): ByteArray {
        val response = JsonObject(
            linkedMapOf(
                "protocolVersion" to JsonPrimitive(HubProtocol.CURRENT_VERSION),
                "id" to JsonPrimitive(id),
                "type" to JsonPrimitive("response"),
                "method" to JsonPrimitive(HOST_LAUNCH_METHOD),
                "result" to availabilityResult(state, canLaunchDesktop),
            ),
        )
        return json.encodeToString(JsonObject.serializer(), response).encodeToByteArray()
    }

    fun encodeOfflineResponse(
        request: HubRequest,
        state: DesktopHubDetectionState,
        canLaunchDesktop: Boolean,
    ): ByteArray {
        require(request.method == HubMethod.PING || request.method == HubMethod.GET_STATUS) {
            "Offline response is only valid for ping and status"
        }
        return encodeResponse(
            HubResponse(
                id = request.id,
                method = request.method,
                result = availabilityResult(state, canLaunchDesktop),
            ),
        )
    }

    fun encodeUnavailable(request: HubRequest): ByteArray = encodeResponse(
        HubResponse(
            id = request.id,
            method = request.method,
            error = HubError(
                code = HubErrorCode.NOT_FOUND,
                message = "Desktop Hub is not available",
                retryable = true,
            ),
        ),
    )

    fun normalizeRelay(payload: ByteArray): ByteArray = when (HubProtocolCodec.decodeType(payload)) {
        HubMessageType.RESPONSE -> HubProtocolCodec.encodeResponse(HubProtocolCodec.decodeResponse(payload))
        HubMessageType.EVENT -> HubProtocolCodec.encodeEvent(HubProtocolCodec.decodeEvent(payload))
        HubMessageType.REQUEST -> throw IllegalArgumentException("Desktop Hub sent a request envelope")
    }

    private fun availabilityResult(
        state: DesktopHubDetectionState,
        canLaunchDesktop: Boolean,
    ): JsonObject = JsonObject(
        linkedMapOf(
            "state" to JsonPrimitive(state.name),
            "canLaunchDesktop" to JsonPrimitive(canLaunchDesktop),
        ),
    )

    private fun validateLaunch(request: HostLaunchRequest) {
        if (request.method != HOST_LAUNCH_METHOD ||
            request.type != HubMessageType.REQUEST ||
            request.id.isBlank() ||
            request.params != null ||
            request.clientType == HubClientType.CLI ||
            request.clientType == HubClientType.OTHER ||
            !HubProtocol.isCompatible(request.protocolVersion)
        ) {
            throw IllegalArgumentException("Invalid host launch request")
        }
    }

    private fun validateBrowserClient(request: HubRequest) {
        if (request.clientType == HubClientType.CLI || request.clientType == HubClientType.OTHER) {
            throw IllegalArgumentException("Browser ports cannot use CLI or OTHER client types")
        }
        if (request.method == HubMethod.PAIR_CLIENT) {
            val params = HubProtocolCodec.decodePayload(
                requireNotNull(request.params) { "Pairing params are required" },
                HubPairClientParams.serializer(),
            )
            if (params.clientType != HubClientType.CHROME_EXTENSION &&
                params.clientType != HubClientType.FIREFOX_EXTENSION
            ) {
                throw IllegalArgumentException("Browser pairing requires an extension client type")
            }
            if (request.clientType != null && request.clientType != params.clientType) {
                throw IllegalArgumentException("Pairing client types do not match")
            }
            if (params.clientType == HubClientType.FIREFOX_EXTENSION && request.clientType == null) {
                throw IllegalArgumentException("Firefox pairing must explicitly identify Firefox")
            }
        }
    }

    private fun normalizedClientType(request: HubRequest): HubClientType? =
        if (request.method == HubMethod.PAIR_CLIENT && request.clientType == null) {
            HubProtocolCodec.decodePayload(
                requireNotNull(request.params),
                HubPairClientParams.serializer(),
            ).clientType
        } else {
            request.clientType ?: HubClientType.CHROME_EXTENSION
        }
}
