package tech.arnav.twofac.onboarding

import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.session.InMemoryPasswordReauthenticationPolicyProvider
import tech.arnav.twofac.session.VaultUnlockCoordinator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class OnboardingReauthenticationTest {
    @Test
    fun expiredPolicyDoesNotExposeAccountCountToOnboarding() = runTest {
        val library = TwoFacLib.initialise(MemoryStorage())
        library.unlock("password")
        library.addAccount(
            "otpauth://totp/Test:user?secret=JBSWY3DPEHPK3PXP&issuer=Test",
        )
        val coordinator = VaultUnlockCoordinator(
            library,
            InMemoryPasswordReauthenticationPolicyProvider(
                PasswordReauthenticationPolicy(
                    interval = PasswordReauthenticationInterval.TWO_DAYS,
                    lastSuccessfulManualVerificationAtEpochSeconds = 1L,
                ),
            ),
            PasswordReauthenticationEvaluator(PasswordReauthenticationClock { 200_000L }),
        )
        val provider = DefaultOnboardingGuideContextProvider(
            twoFacLib = library,
            vaultUnlockCoordinator = coordinator,
            sessionManager = null,
            cameraQRCodeReader = null,
            clipboardQRCodeReader = null,
            backupService = null,
            companionSyncCoordinator = null,
        )

        val context = provider.currentContext()

        assertEquals(0, context.accountCount)
        assertFalse(library.isUnlocked())
    }
}
