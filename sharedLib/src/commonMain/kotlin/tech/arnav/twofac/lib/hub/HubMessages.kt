package tech.arnav.twofac.lib.hub

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import tech.arnav.twofac.lib.PublicApi
import tech.arnav.twofac.lib.theme.AccountColorTag

/** A versioned request envelope. Session credentials are accepted only on requests. */
@PublicApi
@Serializable
data class HubRequest(
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val id: String,
    val type: HubMessageType = HubMessageType.REQUEST,
    val method: HubMethod,
    val params: JsonElement? = null,
    val clientId: String? = null,
    val clientType: HubClientType? = null,
    val sessionToken: String? = null,
)

/** A response envelope. Exactly one of [result] and [error] must be present. */
@PublicApi
@Serializable
data class HubResponse(
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val id: String,
    val type: HubMessageType = HubMessageType.RESPONSE,
    val method: HubMethod,
    val result: JsonElement? = null,
    val error: HubError? = null,
    val clientId: String? = null,
)

/** A server-initiated event. Events use the same framing and protocol version as requests. */
@PublicApi
@Serializable
data class HubEvent(
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val id: String,
    val type: HubMessageType = HubMessageType.EVENT,
    val method: HubMethod,
    val params: JsonElement? = null,
    val clientId: String? = null,
)

@PublicApi
@Serializable
data class HubError(
    val code: HubErrorCode,
    val message: String,
    val retryable: Boolean = false,
    val details: JsonObject? = null,
)

/** Safe account metadata. It intentionally excludes URI, salt, and encrypted-secret fields. */
@PublicApi
@Serializable
data class HubDisplayAccount(
    val accountId: String,
    val accountLabel: String,
    val nextCodeAt: Long,
    val issuer: String? = null,
    val color: AccountColorTag? = null,
)

@PublicApi
@Serializable
data class HubOtpCodes(
    val currentOTP: String,
    val nextOTP: String? = null,
)

@PublicApi
@Serializable
data class HubPingResult(
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val desktopVersion: String,
)

@PublicApi
@Serializable
data class HubStatusResult(
    val desktopVersion: String,
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val vaultState: HubVaultState,
    val secureUnlockAvailable: Boolean,
    val pairingStatus: HubPairingStatus,
)

@PublicApi
@Serializable
data class HubAccountsListResult(
    val accounts: List<HubDisplayAccount>,
)

@PublicApi
@Serializable
data class HubGetOtpsParams(
    val accountId: String,
)

@PublicApi
@Serializable
data class HubOtpResult(
    val account: HubDisplayAccount,
    val codes: HubOtpCodes,
    val nextCodeAt: Long,
)

@PublicApi
@Serializable
data class HubPairClientParams(
    val clientType: HubClientType,
    val displayName: String,
)

@PublicApi
@Serializable
data class HubPairClientResult(
    val clientId: String,
    val sessionToken: String,
)

@PublicApi
@Serializable
data class HubUnlockManualParams(
    val password: String,
)

/** Sensitive request data consumed by the authority-side add operation; never a response model. */
@PublicApi
@Serializable
data class HubAddAccountParams(
    val otpAuthUri: String,
    val accountLabel: String? = null,
    val color: AccountColorTag? = null,
)

@PublicApi
@Serializable
data class HubAddAccountsBatchParams(
    val accounts: List<HubAddAccountParams>,
)

@PublicApi
@Serializable
data class HubUpdateAccountColorParams(
    val accountId: String,
    val color: AccountColorTag?,
)

@PublicApi
@Serializable
data class HubDeleteAccountParams(
    val accountId: String,
)

@PublicApi
@Serializable
data class HubMutationResult(
    val changed: Boolean,
    val accountId: String? = null,
    val accountIds: List<String> = emptyList(),
)

@PublicApi
@Serializable
data class HubSubscribeParams(
    val events: List<HubMethod>,
)

@PublicApi
@Serializable
data class HubAccountsChangedEvent(
    val accountIds: List<String> = emptyList(),
)

@PublicApi
@Serializable
data class HubVaultStateChangedEvent(
    val state: HubVaultState,
)
