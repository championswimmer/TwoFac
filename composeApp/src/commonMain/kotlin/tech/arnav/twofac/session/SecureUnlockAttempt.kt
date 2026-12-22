package tech.arnav.twofac.session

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
)
