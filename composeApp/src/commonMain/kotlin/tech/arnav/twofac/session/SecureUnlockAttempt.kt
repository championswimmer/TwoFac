package tech.arnav.twofac.session

import tech.arnav.twofac.lib.security.VaultUnlockSource

enum class SecureUnlockOutcome {
    SUCCESS,
    MANUAL_VERIFICATION_REQUIRED,
    CANCELLED,
    UNAVAILABLE,
    FAILED,
}

data class SecureUnlockAttempt(
    val outcome: SecureUnlockOutcome,
    val passkey: String? = null,
    val detail: String? = null,
    val source: VaultUnlockSource? = null,
)
