package tech.arnav.twofac.host

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.arnav.twofac.lib.hub.DesktopHubDetectionState
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubPairClientParams
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HostProtocolTest {
    @Test
    fun normalizesMissingBrowserClientAndPreservesCredentials() {
        val original = HubRequest(
            id = "ping-1",
            method = HubMethod.PING,
            clientId = "browser-client",
            sessionToken = "opaque-session-token",
        )

        val envelope = HostMessageCodec.decodeBrowserRequest(HubProtocolCodec.encodeRequest(original))
        val normalized = assertIs<BrowserEnvelope.Hub>(envelope).request

        assertEquals(HubClientType.CHROME_EXTENSION, normalized.clientType)
        assertEquals(original.clientId, normalized.clientId)
        assertEquals(original.sessionToken, normalized.sessionToken)
    }

    @Test
    fun rejectsCliAndOtherInEnvelopeOrPairParams() {
        for (clientType in listOf(HubClientType.CLI, HubClientType.OTHER)) {
            val request = HubRequest(
                id = "blocked",
                method = HubMethod.PING,
                clientType = clientType,
            )
            assertFails { HostMessageCodec.decodeBrowserRequest(HubProtocolCodec.encodeRequest(request)) }

            val pair = HubRequest(
                id = "blocked-pair",
                method = HubMethod.PAIR_CLIENT,
                clientType = HubClientType.CHROME_EXTENSION,
                params = HubProtocolCodec.encodePayload(
                    HubPairClientParams(clientType, "blocked"),
                    HubPairClientParams.serializer(),
                ),
            )
            assertFails { HostMessageCodec.decodeBrowserRequest(HubProtocolCodec.encodeRequest(pair)) }
        }
    }

    @Test
    fun derivesChromePairButRequiresExplicitFirefox() {
        val chromePair = HubRequest(
            id = "chrome-pair",
            method = HubMethod.PAIR_CLIENT,
            params = HubProtocolCodec.encodePayload(
                HubPairClientParams(HubClientType.CHROME_EXTENSION, "Chrome"),
                HubPairClientParams.serializer(),
            ),
        )
        assertEquals(
            HubClientType.CHROME_EXTENSION,
            assertIs<BrowserEnvelope.Hub>(HostMessageCodec.decodeBrowserRequest(HubProtocolCodec.encodeRequest(chromePair)))
                .request.clientType,
        )

        val firefoxPair = chromePair.copy(
            id = "firefox-pair",
            params = HubProtocolCodec.encodePayload(
                HubPairClientParams(HubClientType.FIREFOX_EXTENSION, "Firefox"),
                HubPairClientParams.serializer(),
            ),
        )
        assertFails { HostMessageCodec.decodeBrowserRequest(HubProtocolCodec.encodeRequest(firefoxPair)) }
        assertEquals(
            HubClientType.FIREFOX_EXTENSION,
            assertIs<BrowserEnvelope.Hub>(
                HostMessageCodec.decodeBrowserRequest(
                    HubProtocolCodec.encodeRequest(firefoxPair.copy(clientType = HubClientType.FIREFOX_EXTENSION)),
                ),
            ).request.clientType,
        )
    }

    @Test
    fun launchUsesHostMethodWithoutSharedEnumAndSameBrowserFields() {
        val launch = """{
            "protocolVersion":"1.0",
            "id":"launch-1",
            "type":"request",
            "method":"hub.launchDesktop",
            "clientId":"browser-client",
            "clientType":"CHROME_EXTENSION",
            "sessionToken":"opaque-session-token"
        }""".trimIndent().encodeToByteArray()

        val envelope = assertIs<BrowserEnvelope.Launch>(HostMessageCodec.decodeBrowserRequest(launch)).request
        assertEquals("browser-client", envelope.clientId)
        assertEquals(HubClientType.CHROME_EXTENSION, envelope.clientType)
        assertEquals("opaque-session-token", envelope.sessionToken)

        val invalid = launch.decodeToString().replace("CHROME_EXTENSION", "CLI").encodeToByteArray()
        assertFails { HostMessageCodec.decodeBrowserRequest(invalid) }
    }

    @Test
    fun launchRejectsUnknownFieldsAndParams() {
        val request = """{"protocolVersion":"1.0","id":"x","type":"request","method":"hub.launchDesktop","unexpected":true}"""
        assertFails { HostMessageCodec.decodeBrowserRequest(request.encodeToByteArray()) }

        val withParams = """{"protocolVersion":"1.0","id":"x","type":"request","method":"hub.launchDesktop","params":{}}"""
        assertFails { HostMessageCodec.decodeBrowserRequest(withParams.encodeToByteArray()) }
    }

    @Test
    fun offlineResultContainsOnlyAvailabilityFields() {
        val request = HubRequest(id = "offline", method = HubMethod.GET_STATUS)
        val response = HubProtocolCodec.decodeResponse(
            HostMessageCodec.encodeOfflineResponse(
                request,
                DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING,
                canLaunchDesktop = true,
            ),
        )
        val result = response.result?.jsonObject ?: error("Missing result")

        assertEquals(setOf("state", "canLaunchDesktop"), result.keys)
        assertEquals("DESKTOP_INSTALLED_NOT_RUNNING", result["state"]?.jsonPrimitive?.content)
        assertEquals("true", result["canLaunchDesktop"]?.jsonPrimitive?.content)
    }

    @Test
    fun browserCodecRejectsOversizeAndMalformedFrames() {
        assertFails { HostMessageCodec.decodeBrowserRequest(ByteArray(2)) }
        assertFails { HostMessageCodec.decodeBrowserRequest(ByteArray(1_048_577)) }
        assertFails { HostMessageCodec.decodeBrowserRequest("{broken".encodeToByteArray()) }
    }
}
