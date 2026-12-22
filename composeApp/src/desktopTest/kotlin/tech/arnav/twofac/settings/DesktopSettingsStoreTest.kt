package tech.arnav.twofac.settings

import kotlinx.serialization.json.Json
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopSettingsStoreTest {
    @Test
    fun `desktop settings round trip policy alongside existing preferences`() {
        val policy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.NINETY_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1_800_000_000,
            maxObservedAtEpochSeconds = 1_800_000_100,
        )
        val settings = DesktopSettings(
            trayIconEnabled = true,
            showUpcomingCode = false,
            passwordReauthenticationPolicy = policy,
        )

        val decoded = Json.decodeFromString<DesktopSettings>(
            Json.encodeToString(settings),
        )

        assertEquals(settings, decoded)
    }

    @Test
    fun `legacy desktop settings default policy to off`() {
        val settings = Json.decodeFromString<DesktopSettings>(
            """{"trayIconEnabled":true,"showUpcomingCode":false}""",
        )

        assertEquals(true, settings.trayIconEnabled)
        assertEquals(false, settings.showUpcomingCode)
        assertEquals(PasswordReauthenticationPolicy(), settings.passwordReauthenticationPolicy)
    }
}
