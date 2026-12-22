package tech.arnav.twofac.lib.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PasswordReauthenticationEvaluatorTest {
    @Test
    fun everySupportedIntervalUsesInclusiveDayBoundary() {
        val lastVerification = 1_000L
        val intervals = listOf(
            PasswordReauthenticationInterval.OFF to 0,
            PasswordReauthenticationInterval.TWO_DAYS to 2,
            PasswordReauthenticationInterval.SEVEN_DAYS to 7,
            PasswordReauthenticationInterval.FIFTEEN_DAYS to 15,
            PasswordReauthenticationInterval.THIRTY_DAYS to 30,
            PasswordReauthenticationInterval.NINETY_DAYS to 90,
        )

        assertEquals(
            PasswordReauthenticationInterval.entries,
            intervals.map { it.first },
        )
        intervals.forEach { (interval, days) ->
            assertEquals(days, interval.days)
            val policy = PasswordReauthenticationPolicy(
                interval = interval,
                lastSuccessfulManualVerificationAtEpochSeconds = lastVerification,
            )
            val deadline = lastVerification + days * SECONDS_PER_DAY

            if (interval == PasswordReauthenticationInterval.OFF) {
                val result = PasswordReauthenticationEvaluator.evaluate(policy, Long.MAX_VALUE)
                assertFalse(result.requiresManualVerification)
                assertEquals(PasswordReauthenticationReason.DISABLED, result.reason)
                assertNull(result.deadlineAtEpochSeconds)
            } else {
                val before = PasswordReauthenticationEvaluator.evaluate(policy, deadline - 1)
                assertFalse(before.requiresManualVerification, "$interval should not expire early")
                assertEquals(PasswordReauthenticationReason.NOT_DUE, before.reason)
                assertEquals(deadline, before.deadlineAtEpochSeconds)

                val exact = PasswordReauthenticationEvaluator.evaluate(policy, deadline)
                assertTrue(exact.requiresManualVerification, "$interval should expire at its deadline")
                assertEquals(PasswordReauthenticationReason.EXPIRED, exact.reason)

                val after = PasswordReauthenticationEvaluator.evaluate(policy, deadline + 1)
                assertTrue(after.requiresManualVerification, "$interval should remain expired")
                assertEquals(PasswordReauthenticationReason.EXPIRED, after.reason)
            }
        }
    }

    @Test
    fun enabledPolicyWithoutManualVerificationFailsSafe() {
        val result = PasswordReauthenticationEvaluator.evaluate(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
            ),
            nowEpochSeconds = 10,
        )

        assertTrue(result.requiresManualVerification)
        assertEquals(PasswordReauthenticationReason.NO_MANUAL_VERIFICATION, result.reason)
    }

    @Test
    fun onlyManualPasswordSuccessResetsDeadline() {
        val clock = FakeClock(now = 5 * SECONDS_PER_DAY)
        val evaluator = PasswordReauthenticationEvaluator(clock)
        val original = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.TWO_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 0,
        )

        val secure = evaluator.recordSuccessfulUnlock(
            original,
            VaultUnlockSource.SECURE_DEVICE,
        )
        val cached = evaluator.recordSuccessfulUnlock(
            original,
            VaultUnlockSource.CACHED_SESSION,
        )

        assertEquals(0, secure.lastSuccessfulManualVerificationAtEpochSeconds)
        assertEquals(0, cached.lastSuccessfulManualVerificationAtEpochSeconds)
        assertTrue(evaluator.evaluate(secure).requiresManualVerification)
        assertTrue(evaluator.evaluate(cached).requiresManualVerification)

        val manual = evaluator.recordSuccessfulUnlock(
            original,
            VaultUnlockSource.MANUAL_PASSWORD,
        )
        assertEquals(clock.now, manual.lastSuccessfulManualVerificationAtEpochSeconds)
        assertFalse(evaluator.evaluate(manual).requiresManualVerification)
        assertEquals(
            clock.now + 2 * SECONDS_PER_DAY,
            evaluator.evaluate(manual).deadlineAtEpochSeconds,
        )
    }

    @Test
    fun futureMaxObservedRequiresManualRecoveryAndPersistsAcrossCatchingUp() {
        val policy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.SEVEN_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 0,
            maxObservedAtEpochSeconds = 20,
        )

        val rolledBack = PasswordReauthenticationEvaluator.evaluate(policy, 10)
        assertTrue(rolledBack.requiresManualVerification)
        assertEquals(PasswordReauthenticationReason.CLOCK_ROLLBACK, rolledBack.reason)
        assertEquals(20, rolledBack.updatedPolicy.maxObservedAtEpochSeconds)
        assertEquals(20, rolledBack.updatedPolicy.rollbackRecoveryAtEpochSeconds)

        val manualDuringRollback = PasswordReauthenticationEvaluator.recordSuccessfulUnlock(
            rolledBack.updatedPolicy,
            VaultUnlockSource.MANUAL_PASSWORD,
            nowEpochSeconds = 10,
        )
        assertEquals(10, manualDuringRollback.lastSuccessfulManualVerificationAtEpochSeconds)
        assertEquals(10, manualDuringRollback.maxObservedAtEpochSeconds)
        assertNull(manualDuringRollback.rollbackRecoveryAtEpochSeconds)
        assertFalse(
            PasswordReauthenticationEvaluator.evaluate(manualDuringRollback, 10)
                .requiresManualVerification,
        )

        val recovered = PasswordReauthenticationEvaluator.evaluate(
            manualDuringRollback,
            nowEpochSeconds = 20,
        )
        assertFalse(recovered.requiresManualVerification)
        assertEquals(PasswordReauthenticationReason.NOT_DUE, recovered.reason)
        assertNull(recovered.updatedPolicy.rollbackRecoveryAtEpochSeconds)
    }

    @Test
    fun observedRollbackRemainsActiveForSecureUnlockUntilManualRecovery() {
        val rolledBack = PasswordReauthenticationEvaluator.evaluate(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 0,
                maxObservedAtEpochSeconds = 20,
            ),
            nowEpochSeconds = 10,
        ).updatedPolicy

        val caughtUpWithoutManual = PasswordReauthenticationEvaluator.evaluate(
            rolledBack,
            nowEpochSeconds = 20,
        )
        assertTrue(caughtUpWithoutManual.requiresManualVerification)
        assertEquals(
            PasswordReauthenticationReason.CLOCK_ROLLBACK,
            caughtUpWithoutManual.reason,
        )
        assertEquals(
            rolledBack,
            PasswordReauthenticationEvaluator.recordSuccessfulUnlock(
                rolledBack,
                VaultUnlockSource.SECURE_DEVICE,
                nowEpochSeconds = 10,
            ),
        )
    }

    @Test
    fun futureManualVerificationIsAlsoTreatedAsRollback() {
        val result = PasswordReauthenticationEvaluator.evaluate(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.THIRTY_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 100,
            ),
            nowEpochSeconds = 50,
        )

        assertTrue(result.requiresManualVerification)
        assertEquals(PasswordReauthenticationReason.CLOCK_ROLLBACK, result.reason)
        assertEquals(100, result.updatedPolicy.rollbackRecoveryAtEpochSeconds)
    }

    private class FakeClock(var now: Long) : PasswordReauthenticationClock {
        override fun nowEpochSeconds(): Long = now
    }

    private companion object {
        const val SECONDS_PER_DAY = 24L * 60L * 60L
    }
}
