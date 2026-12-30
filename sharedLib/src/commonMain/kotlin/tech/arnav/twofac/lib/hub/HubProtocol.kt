package tech.arnav.twofac.lib.hub

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import tech.arnav.twofac.lib.PublicApi

@PublicApi
object HubProtocol {
    const val CURRENT_VERSION = "1.0"
    const val CURRENT_MAJOR = 1
    const val MAX_MESSAGE_SIZE_BYTES = 1_048_576
    const val DISCOVERY_SCHEMA_VERSION = 1

    fun isCompatible(version: String): Boolean {
        val parts = version.split('.', limit = 3)
        return parts.size == 2 &&
            parts[0].toIntOrNull() == CURRENT_MAJOR &&
            parts[1].toIntOrNull()?.let { it >= 0 } == true
    }
}

@PublicApi
class HubProtocolException(message: String) : IllegalArgumentException(message)

@PublicApi
@Serializable
enum class HubMessageType {
    @SerialName("request")
    REQUEST,

    @SerialName("response")
    RESPONSE,

    @SerialName("event")
    EVENT,
}

@PublicApi
@Serializable
enum class HubMethod {
    @SerialName("hub.ping")
    PING,

    @SerialName("hub.getStatus")
    GET_STATUS,

    @SerialName("hub.pairClient")
    PAIR_CLIENT,

    @SerialName("vault.unlockBiometric")
    UNLOCK_BIOMETRIC,

    @SerialName("vault.unlockManual")
    UNLOCK_MANUAL,

    @SerialName("vault.lock")
    LOCK,

    @SerialName("accounts.list")
    LIST_ACCOUNTS,

    @SerialName("accounts.getOtps")
    GET_OTPS,

    @SerialName("accounts.add")
    ADD_ACCOUNT,

    @SerialName("accounts.addBatch")
    ADD_ACCOUNTS_BATCH,

    @SerialName("accounts.updateColor")
    UPDATE_ACCOUNT_COLOR,

    @SerialName("accounts.delete")
    DELETE_ACCOUNT,

    @SerialName("hub.subscribe")
    SUBSCRIBE,

    @SerialName("vault.locked")
    VAULT_LOCKED,

    @SerialName("vault.unlocked")
    VAULT_UNLOCKED,

    @SerialName("accounts.changed")
    ACCOUNTS_CHANGED,

    @SerialName("hub.shuttingDown")
    HUB_SHUTTING_DOWN,
}

@PublicApi
@Serializable
enum class HubErrorCode {
    @SerialName("HUB_LOCKED")
    HUB_LOCKED,

    @SerialName("MANUAL_REAUTH_REQUIRED")
    MANUAL_REAUTH_REQUIRED,

    @SerialName("UNAUTHORIZED_CLIENT")
    UNAUTHORIZED_CLIENT,

    @SerialName("PAIRING_REQUIRED")
    PAIRING_REQUIRED,

    @SerialName("PROTOCOL_MISMATCH")
    PROTOCOL_MISMATCH,

    @SerialName("INVALID_PARAMS")
    INVALID_PARAMS,

    @SerialName("NOT_FOUND")
    NOT_FOUND,

    @SerialName("STORAGE_ERROR")
    STORAGE_ERROR,

    @SerialName("INTERNAL_ERROR")
    INTERNAL_ERROR,
}

@PublicApi
@Serializable
enum class HubVaultState {
    @SerialName("EMPTY")
    EMPTY,

    @SerialName("LOCKED")
    LOCKED,

    @SerialName("UNLOCKED")
    UNLOCKED,

    @SerialName("MANUAL_REAUTH_REQUIRED")
    MANUAL_REAUTH_REQUIRED,
}

@PublicApi
@Serializable
enum class HubClientType {
    @SerialName("CLI")
    CLI,

    @SerialName("CHROME_EXTENSION")
    CHROME_EXTENSION,

    @SerialName("FIREFOX_EXTENSION")
    FIREFOX_EXTENSION,

    @SerialName("OTHER")
    OTHER,
}

@PublicApi
@Serializable
enum class HubPairingStatus {
    @SerialName("paired")
    PAIRED,

    @SerialName("pairing_required")
    PAIRING_REQUIRED,

    @SerialName("not_applicable")
    NOT_APPLICABLE,
}
