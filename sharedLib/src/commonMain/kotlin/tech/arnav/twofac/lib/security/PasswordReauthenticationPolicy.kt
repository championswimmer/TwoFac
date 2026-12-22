package tech.arnav.twofac.lib.security

import kotlinx.serialization.Serializable
import tech.arnav.twofac.lib.PublicApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@PublicApi
enum class PasswordReauthenticationInterval(
    val days: Int,
) {
    OFF(0),
    TWO_DAYS(2),
    SEVEN_DAYS(7),
    FIFTEEN_DAYS(15),
    THIRTY_DAYS(30),
    NINETY_DAYS(90),
}

@PublicApi
enum class VaultUnlockSource {
    MANUAL_PASSWORD,
    SECURE_DEVICE,
    CACHED_SESSION,
}

/**
 * Non-secret, device-local metadata for the periodic password policy.
 *
 * This model intentionally contains no passkey, decrypted account data, or platform
 * credential. [maxObservedAtEpochSeconds] must be retained so a clock rollback cannot
 * make an expired policy appear fresh. [rollbackRecoveryAtEpochSeconds] records the
 * time of the highest observation that triggered rollback recovery. A persisted
 * recovery marker remains active until a successful manual password verification.
 */
@PublicApi
@Serializable
data class PasswordReauthenticationPolicy(
    val interval: PasswordReauthenticationInterval = PasswordReauthenticationInterval.OFF,
    val lastSuccessfulManualVerificationAtEpochSeconds: Long? = null,
    val maxObservedAtEpochSeconds: Long? = null,
    val rollbackRecoveryAtEpochSeconds: Long? = null,
)

@PublicApi
enum class PasswordReauthenticationReason {
    DISABLED,
    NO_MANUAL_VERIFICATION,
    NOT_DUE,
    EXPIRED,
    CLOCK_ROLLBACK,
}

@PublicApi
data class PasswordReauthenticationEvaluation(
    val requiresManualVerification: Boolean,
    val reason: PasswordReauthenticationReason,
    val deadlineAtEpochSeconds: Long?,
    val updatedPolicy: PasswordReauthenticationPolicy,
)

@PublicApi
fun interface PasswordReauthenticationClock {
    fun nowEpochSeconds(): Long
}

@PublicApi
object SystemPasswordReauthenticationClock : PasswordReauthenticationClock {
    @OptIn(ExperimentalTime::class)
    override fun nowEpochSeconds(): Long = Clock.System.now().epochSeconds
}

/**
 * Evaluates the periodic password policy without reading or persisting vault secrets.
 *
 * Expiry is inclusive: a policy is expired as soon as the current time is greater
 * than or equal to its deadline. Policy evaluation observes every supplied time and
 * returns an [PasswordReauthenticationEvaluation.updatedPolicy] that callers should
 * persist before acting on the decision.
 */
@PublicApi
class PasswordReauthenticationEvaluator(
    private val clock: PasswordReauthenticationClock = SystemPasswordReauthenticationClock,
) {
    fun evaluate(policy: PasswordReauthenticationPolicy): PasswordReauthenticationEvaluation =
        evaluate(policy, clock.nowEpochSeconds())

    /**
     * Records a successful unlock attempt. Only a manual password verification resets
     * the interval; secure-device and cached-session unlocks only observe the clock.
     */
    fun recordSuccessfulUnlock(
        policy: PasswordReauthenticationPolicy,
        source: VaultUnlockSource,
    ): PasswordReauthenticationPolicy =
        recordSuccessfulUnlock(policy, source, clock.nowEpochSeconds())

    companion object {
        fun evaluate(
            policy: PasswordReauthenticationPolicy,
            nowEpochSeconds: Long,
        ): PasswordReauthenticationEvaluation {
            val recoveryAt = maxObservedTimestamp(policy)
            val observedPolicy = policy.copy(
                maxObservedAtEpochSeconds = maxOf(
                    recoveryAt ?: nowEpochSeconds,
                    nowEpochSeconds,
                ),
                rollbackRecoveryAtEpochSeconds = policy.rollbackRecoveryAtEpochSeconds
                    ?: recoveryAt?.takeIf { nowEpochSeconds < it },
            )
            val deadline = deadlineAt(policy)
            val rolledBack = observedPolicy.rollbackRecoveryAtEpochSeconds != null

            if (policy.interval == PasswordReauthenticationInterval.OFF) {
                return PasswordReauthenticationEvaluation(
                    requiresManualVerification = false,
                    reason = PasswordReauthenticationReason.DISABLED,
                    deadlineAtEpochSeconds = null,
                    updatedPolicy = observedPolicy,
                )
            }
            if (rolledBack) {
                return PasswordReauthenticationEvaluation(
                    requiresManualVerification = true,
                    reason = PasswordReauthenticationReason.CLOCK_ROLLBACK,
                    deadlineAtEpochSeconds = deadline,
                    updatedPolicy = observedPolicy,
                )
            }
            if (deadline == null) {
                return PasswordReauthenticationEvaluation(
                    requiresManualVerification = true,
                    reason = PasswordReauthenticationReason.NO_MANUAL_VERIFICATION,
                    deadlineAtEpochSeconds = null,
                    updatedPolicy = observedPolicy,
                )
            }
            val expired = nowEpochSeconds >= deadline
            return PasswordReauthenticationEvaluation(
                requiresManualVerification = expired,
                reason = if (expired) {
                    PasswordReauthenticationReason.EXPIRED
                } else {
                    PasswordReauthenticationReason.NOT_DUE
                },
                deadlineAtEpochSeconds = deadline,
                updatedPolicy = observedPolicy,
            )
        }

        fun recordSuccessfulUnlock(
            policy: PasswordReauthenticationPolicy,
            source: VaultUnlockSource,
            nowEpochSeconds: Long,
        ): PasswordReauthenticationPolicy {
            val observed = evaluate(policy, nowEpochSeconds).updatedPolicy
            return if (source == VaultUnlockSource.MANUAL_PASSWORD) {
                observed.copy(
                    lastSuccessfulManualVerificationAtEpochSeconds = nowEpochSeconds,
                    maxObservedAtEpochSeconds = nowEpochSeconds,
                    rollbackRecoveryAtEpochSeconds = null,
                )
            } else {
                observed
            }
        }

        private fun deadlineAt(policy: PasswordReauthenticationPolicy): Long? {
            val interval = policy.interval
            val lastVerification =
                policy.lastSuccessfulManualVerificationAtEpochSeconds ?: return null
            if (interval == PasswordReauthenticationInterval.OFF) return null

            val intervalSeconds = interval.days.toLong() * SECONDS_PER_DAY
            return if (lastVerification > Long.MAX_VALUE - intervalSeconds) {
                Long.MAX_VALUE
            } else {
                lastVerification + intervalSeconds
            }
        }

        private fun maxObservedTimestamp(policy: PasswordReauthenticationPolicy): Long? =
            listOfNotNull(
                policy.lastSuccessfulManualVerificationAtEpochSeconds,
                policy.maxObservedAtEpochSeconds,
                policy.rollbackRecoveryAtEpochSeconds,
            ).maxOrNull()

        private const val SECONDS_PER_DAY = 24L * 60L * 60L
    }
}
