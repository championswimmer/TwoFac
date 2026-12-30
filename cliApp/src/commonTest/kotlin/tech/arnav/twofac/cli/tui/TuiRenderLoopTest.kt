package tech.arnav.twofac.cli.tui

import tech.arnav.twofac.lib.otp.OtpCodes
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TuiRenderLoopTest {
    @Test
    fun continuousKeysStillDrainVaultLockEvents() {
        var keyCount = 0
        var vaultLocked = false
        var state = TuiAppState(
            home = HomeScreenState(
                accounts = listOf(TuiOtpEntry("1", "account", "issuer", OtpCodes("123456"), 30))
            )
        )

        repeat(5) { index ->
            state = processTuiIteration(
                state = state,
                event = "key",
                nowEpochSeconds = 100L + index,
                onKey = { _, current ->
                    keyCount++
                    if (keyCount == 3) vaultLocked = true
                    current
                },
                onTick = { current ->
                    if (vaultLocked) current.copy(
                        isVaultUnlocked = false,
                        home = HomeScreenState(),
                    ) else current
                },
            )
        }

        assertFalse(state.isVaultUnlocked)
        assertTrue(state.home.accounts.isEmpty())
        assertTrue(keyCount == 5)
    }
}
