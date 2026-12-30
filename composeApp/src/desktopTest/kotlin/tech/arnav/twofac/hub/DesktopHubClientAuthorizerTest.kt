package tech.arnav.twofac.hub

import io.github.xxfast.kstore.Codec
import io.github.xxfast.kstore.storeOf
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubPairClientParams
import tech.arnav.twofac.lib.hub.HubPairingStatus
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.settings.DesktopSettings
import tech.arnav.twofac.settings.DesktopSettingsManager
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DesktopHubClientAuthorizerTest {
    @Test
    fun `unknown clients fail closed and cannot pair while integration is disabled`() = runTest {
        val fixture = fixture()
        val request = request("browser-1")

        val decision = fixture.authorizer.authorize(request)
        assertEquals(HubErrorCode.PAIRING_REQUIRED, assertIs<DesktopHubAuthorizationDecision.Denied>(decision).code)

        val failure = assertFailsWith<DesktopHubClientAuthorizationException> {
            fixture.authorizer.pair(request.copy(method = HubMethod.PAIR_CLIENT), browserParams())
        }
        assertEquals(HubErrorCode.UNAUTHORIZED_CLIENT, failure.code)
        assertTrue(fixture.codec.value.pairedClients.isEmpty())
    }

    @Test
    fun `same-user CLI access is allowed only by the CLI integration toggle`() = runTest {
        val fixture = fixture(cliEnabled = true)
        val cliRequest = request("cli-1").copy(clientType = HubClientType.CLI)

        val cliDecision = assertIs<DesktopHubAuthorizationDecision.Authorized>(
            fixture.authorizer.authorize(cliRequest),
        )
        assertEquals(HubPairingStatus.NOT_APPLICABLE, cliDecision.pairingStatus)
        assertTrue(fixture.codec.value.pairedClients.isEmpty())

        val browserRequest = cliRequest.copy(clientType = HubClientType.CHROME_EXTENSION)
        val browserDecision = fixture.authorizer.authorize(browserRequest)
        assertEquals(
            HubErrorCode.PAIRING_REQUIRED,
            assertIs<DesktopHubAuthorizationDecision.Denied>(browserDecision).code,
        )

        fixture.manager.setCliIntegrationEnabled(false)
        val disabledDecision = fixture.authorizer.authorize(cliRequest)
        assertEquals(
            HubErrorCode.PAIRING_REQUIRED,
            assertIs<DesktopHubAuthorizationDecision.Denied>(disabledDecision).code,
        )
    }

    @Test
    fun `explicitly approved pairing persists only a salted token hash`() = runTest {
        val fixture = fixture(browserEnabled = true)
        val pair = async {
            fixture.authorizer.pair(
                request("browser-1", HubMethod.PAIR_CLIENT),
                browserParams(),
            )
        }
        val approval = fixture.authorizer.pairingRequests.first()
        assertEquals("Browser One", approval.displayName)
        assertTrue(approval.verificationCode.length == 6)
        approval.allow()
        val result = pair.await()

        val record = fixture.codec.value.pairedClients.single()
        assertEquals(result.clientId, record.clientId)
        assertNotEquals(result.sessionToken, record.tokenHash)
        assertFalse(record.tokenHash.contains(result.sessionToken))
        assertTrue(record.tokenHash.contains(':'))

        val protectedRequest = request("browser-1").copy(sessionToken = result.sessionToken)
        val pairedDecision = assertIs<DesktopHubAuthorizationDecision.Authorized>(
            fixture.authorizer.authorize(protectedRequest),
        )
        assertEquals(HubPairingStatus.PAIRED, pairedDecision.pairingStatus)
        val spoofedType = fixture.authorizer.authorize(
            protectedRequest.copy(clientType = HubClientType.CLI),
        )
        assertEquals(
            HubErrorCode.UNAUTHORIZED_CLIENT,
            assertIs<DesktopHubAuthorizationDecision.Denied>(spoofedType).code,
        )
        val wrongToken = protectedRequest.copy(sessionToken = "not-the-token")
        val denied = fixture.authorizer.authorize(wrongToken)
        assertEquals(HubErrorCode.UNAUTHORIZED_CLIENT, assertIs<DesktopHubAuthorizationDecision.Denied>(denied).code)
    }

    @Test
    fun `denied pairing is never persisted`() = runTest {
        val fixture = fixture(browserEnabled = true)
        supervisorScope {
            val pair = async {
                fixture.authorizer.pair(request("browser-1", HubMethod.PAIR_CLIENT), browserParams())
            }
            fixture.authorizer.pairingRequests.first().deny()

            val failure = assertFailsWith<DesktopHubClientAuthorizationException> { pair.await() }
            assertEquals(HubErrorCode.PAIRING_REQUIRED, failure.code)
            assertTrue(fixture.codec.value.pairedClients.isEmpty())
        }
    }

    @Test
    fun `revocation and integration toggles invalidate existing tokens`() = runTest {
        val fixture = fixture(browserEnabled = true)
        val pair = async {
            fixture.authorizer.pair(request("browser-1", HubMethod.PAIR_CLIENT), browserParams())
        }
        fixture.authorizer.pairingRequests.first().allow()
        val token = pair.await().sessionToken
        val protectedRequest = request("browser-1").copy(sessionToken = token)

        fixture.manager.setBrowserIntegrationEnabled(false)
        val disabled = fixture.authorizer.authorize(protectedRequest)
        assertEquals(HubErrorCode.UNAUTHORIZED_CLIENT, assertIs<DesktopHubAuthorizationDecision.Denied>(disabled).code)

        fixture.manager.setBrowserIntegrationEnabled(true)
        assertIs<DesktopHubAuthorizationDecision.Authorized>(fixture.authorizer.authorize(protectedRequest))
        fixture.manager.revokeClient("browser-1")
        val revoked = fixture.authorizer.authorize(protectedRequest)
        assertEquals(HubErrorCode.UNAUTHORIZED_CLIENT, assertIs<DesktopHubAuthorizationDecision.Denied>(revoked).code)
    }

    @Test
    fun `manual unlock attempts are limited after repeated failures`() = runTest {
        val fixture = fixture(cliEnabled = true)
        val request = request("cli-1", HubMethod.UNLOCK_MANUAL)

        repeat(5) {
            fixture.authorizer.enforceManualUnlockRateLimit(request)
            fixture.authorizer.recordManualUnlockFailure(request)
        }
        val failure = assertFailsWith<DesktopHubClientAuthorizationException> {
            fixture.authorizer.enforceManualUnlockRateLimit(request)
        }
        assertEquals(HubErrorCode.HUB_LOCKED, failure.code)
        assertTrue(failure.retryable)
    }

    private fun fixture(
        cliEnabled: Boolean = false,
        browserEnabled: Boolean = false,
    ): Fixture {
        val codec = MemoryDesktopSettingsCodec(
            DesktopSettings(
                cliIntegrationEnabled = cliEnabled,
                browserIntegrationEnabled = browserEnabled,
            ),
        )
        val manager = DesktopSettingsManager(storeOf(codec = codec, default = DesktopSettings()))
        return Fixture(
            codec = codec,
            manager = manager,
            authorizer = DesktopHubClientAuthorizer(
                settingsManager = manager,
                uiEvents = DesktopHubUiEvents(),
                nowEpochMillis = { 1_700_000_000_000 },
                random = SecureRandom(),
                approvalTimeoutMillis = 5_000,
            ),
        )
    }

    private fun request(clientId: String, method: HubMethod = HubMethod.LIST_ACCOUNTS) = HubRequest(
        id = "request-1",
        method = method,
        clientId = clientId,
    )

    private fun browserParams() = HubPairClientParams(
        clientType = HubClientType.CHROME_EXTENSION,
        displayName = "Browser One",
    )

    private data class Fixture(
        val codec: MemoryDesktopSettingsCodec,
        val manager: DesktopSettingsManager,
        val authorizer: DesktopHubClientAuthorizer,
    )
}

private class MemoryDesktopSettingsCodec(
    initial: DesktopSettings,
) : Codec<DesktopSettings> {
    var value: DesktopSettings = initial

    override suspend fun encode(value: DesktopSettings?) {
        this.value = value ?: this.value
    }

    override suspend fun decode(): DesktopSettings = value
}
