package tech.arnav.twofac.lib.hub

import kotlin.test.Test
import kotlin.test.assertFalse

class HubResponseSafetyTest {
    @Test
    fun standardReadPayloadsExposeOnlyGeneratedCodesAndDisplayMetadata() {
        val account = HubDisplayAccount(
            accountId = "account-1",
            accountLabel = "Personal",
            nextCodeAt = 1_700_000_030_000,
            issuer = "Example",
        )
        val list = HubProtocolCodec.encodePayload(
            HubAccountsListResult(listOf(account)),
            HubAccountsListResult.serializer(),
        ).toString()
        val otps = HubProtocolCodec.encodePayload(
            HubOtpResult(account, HubOtpCodes("123456", "654321"), 1_700_000_030_000),
            HubOtpResult.serializer(),
        ).toString()
        val serialized = list + otps

        forbiddenResponseFields.forEach { field ->
            assertFalse(serialized.contains(field, ignoreCase = true), "Read payload exposed $field")
        }
    }

    private val forbiddenResponseFields = listOf(
        "otpAuthUri",
        "encryptedURI",
        "encryptedSecret",
        "salt",
        "secret",
        "password",
        "passkey",
        "sessionToken",
    )
}
