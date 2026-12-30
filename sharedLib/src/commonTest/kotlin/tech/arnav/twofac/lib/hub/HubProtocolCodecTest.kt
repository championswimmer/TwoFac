package tech.arnav.twofac.lib.hub

import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HubProtocolCodecTest {
    @Test
    fun requestRoundTripsWithTypedParams() {
        val request = HubRequest(
            id = "request-1",
            method = HubMethod.GET_OTPS,
            params = HubProtocolCodec.encodePayload(
                HubGetOtpsParams("account-1"),
                HubGetOtpsParams.serializer(),
            ),
            clientId = "client-1",
            clientType = HubClientType.CLI,
            sessionToken = "session-token",
        )

        val bytes = HubProtocolCodec.encodeRequest(request)
        val decoded = HubProtocolCodec.decodeRequest(bytes)

        assertEquals(HubMessageType.REQUEST, HubProtocolCodec.decodeType(bytes))
        assertEquals(request, decoded)
        assertEquals(
            HubGetOtpsParams("account-1"),
            HubProtocolCodec.decodePayload(decoded.params!!, HubGetOtpsParams.serializer()),
        )
        assertEquals("request", bytes.decodeToString().let { JsonTypeProbe.typeOf(it) })
    }

    @Test
    fun wireNamesMatchTheDesktopHubContract() {
        val request = HubProtocolCodec.encodeRequest(
            HubRequest(id = "manual", method = HubMethod.UNLOCK_MANUAL),
        ).decodeToString()
        val response = HubProtocolCodec.encodeResponse(
            HubResponse(
                id = "failure",
                method = HubMethod.UNLOCK_MANUAL,
                error = HubError(HubErrorCode.MANUAL_REAUTH_REQUIRED, "Password required"),
            ),
        ).decodeToString()
        val event = HubProtocolCodec.encodeEvent(
            HubEvent(id = "shutdown", method = HubMethod.HUB_SHUTTING_DOWN),
        ).decodeToString()

        assertTrue(request.contains("\"method\":\"vault.unlockManual\""))
        assertTrue(response.contains("\"code\":\"MANUAL_REAUTH_REQUIRED\""))
        assertTrue(event.contains("\"method\":\"hub.shuttingDown\""))
    }

    @Test
    fun responseAndEventRoundTrip() {
        val status = HubStatusResult(
            desktopVersion = "1.2.3",
            vaultState = HubVaultState.UNLOCKED,
            secureUnlockAvailable = true,
            pairingStatus = HubPairingStatus.PAIRED,
        )
        val response = HubResponse(
            id = "request-2",
            method = HubMethod.GET_STATUS,
            result = HubProtocolCodec.encodePayload(status, HubStatusResult.serializer()),
        )
        val event = HubEvent(
            id = "event-1",
            method = HubMethod.VAULT_LOCKED,
            params = HubProtocolCodec.encodePayload(
                HubVaultStateChangedEvent(HubVaultState.LOCKED),
                HubVaultStateChangedEvent.serializer(),
            ),
        )

        assertEquals(response, HubProtocolCodec.decodeResponse(HubProtocolCodec.encodeResponse(response)))
        assertEquals(event, HubProtocolCodec.decodeEvent(HubProtocolCodec.encodeEvent(event)))
        assertFailsWith<HubProtocolException> {
            HubProtocolCodec.encodeResponse(HubResponse(id = "x", method = HubMethod.PING))
        }
    }

    @Test
    fun errorsRequireAResultXorError() {
        val response = HubResponse(
            id = "request-3",
            method = HubMethod.GET_OTPS,
            error = HubError(HubErrorCode.HUB_LOCKED, "Unlock the vault first"),
        )

        assertEquals(response, HubProtocolCodec.decodeResponse(HubProtocolCodec.encodeResponse(response)))
        assertFailsWith<HubProtocolException> {
            HubProtocolCodec.encodeResponse(
                response.copy(result = HubProtocolCodec.encodePayload("OTP", String.serializer())),
            )
        }
    }

    @Test
    fun protocolMinorIsCompatibleButUnknownMajorIsRejected() {
        assertTrue(HubProtocol.isCompatible("1.42"))
        assertFalse(HubProtocol.isCompatible("2.0"))
        assertFalse(HubProtocol.isCompatible("not-a-version"))

        assertFailsWith<HubProtocolException> {
            HubProtocolCodec.encodeRequest(
                HubRequest(
                    protocolVersion = "2.0",
                    id = "request-4",
                    method = HubMethod.PING,
                ),
            )
        }
    }

    @Test
    fun rejectsUnknownFieldsAndWrongEnvelopeKind() {
        val requestWithUnknownField = """{"protocolVersion":"1.0","id":"x","type":"request","method":"hub.ping","unexpected":true}"""
        val eventDecodedAsRequest = HubProtocolCodec.encodeEvent(
            HubEvent(id = "event", method = HubMethod.ACCOUNTS_CHANGED),
        )

        assertFailsWith<SerializationException> {
            HubProtocolCodec.decodeRequest(requestWithUnknownField.encodeToByteArray())
        }
        assertFailsWith<HubProtocolException> {
            HubProtocolCodec.decodeRequest(eventDecodedAsRequest)
        }
    }

    @Test
    fun enforcesOneMegabyteLimit() {
        assertFailsWith<HubProtocolException> {
            HubProtocolCodec.decodeRequest(ByteArray(HubProtocol.MAX_MESSAGE_SIZE_BYTES + 1))
        }
    }
}

private object JsonTypeProbe {
    fun typeOf(json: String): String = json.substringAfter("\"type\":\"").substringBefore('"')
}
