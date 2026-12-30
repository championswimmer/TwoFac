package tech.arnav.twofac.settings

import io.github.xxfast.kstore.Codec
import io.github.xxfast.kstore.storeOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.hub.HubClientType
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
            cliIntegrationEnabled = true,
            browserIntegrationEnabled = true,
            pairedClients = listOf(
                PairedClientRecord(
                    clientId = "browser-client",
                    clientType = HubClientType.CHROME_EXTENSION,
                    displayName = "Browser",
                    tokenHash = "salt:hash",
                    pairedAtEpochMillis = 100,
                    lastSeenEpochMillis = 200,
                ),
            ),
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
        assertFalse(settings.cliIntegrationEnabled)
        assertFalse(settings.browserIntegrationEnabled)
        assertTrue(settings.pairedClients.isEmpty())
        assertEquals(PasswordReauthenticationPolicy(), settings.passwordReauthenticationPolicy)
    }

    @Test
    fun `malformed desktop settings store fails closed and blocks coordinator`() = runTest {
        val manager = DesktopSettingsManager(
            storeOf(
                codec = MalformedDesktopSettingsCodec(),
                default = DesktopSettings(),
            ),
        )

        assertFailClosed(manager)
    }

    @Test
    fun `desktop settings read failure fails closed and blocks coordinator`() = runTest {
        val manager = DesktopSettingsManager(
            storeOf(
                codec = FailingDesktopSettingsCodec(),
                default = DesktopSettings(),
            ),
        )

        assertFailClosed(manager)
    }

    @Test
    fun `unavailable desktop settings store fails closed`() = runTest {
        assertFailClosed(DesktopSettingsManager(store = null))
    }

    private suspend fun assertFailClosed(manager: DesktopSettingsManager) {
        val preferences = manager.loadAppPreferences()
        assertEquals(
            PasswordReauthenticationInterval.TWO_DAYS,
            preferences.passwordReauthenticationPolicy.interval,
        )
        assertNull(
            preferences.passwordReauthenticationPolicy
                .lastSuccessfulManualVerificationAtEpochSeconds,
        )

        val library = TwoFacLib.initialise(MemoryStorage(), passKey = "password")
        val coordinator = VaultUnlockCoordinator(
            library,
            InMemoryPasswordReauthenticationPolicyProvider(
                preferences.passwordReauthenticationPolicy,
            ),
            PasswordReauthenticationEvaluator(
                PasswordReauthenticationClock { 100L },
            ),
        )
        val state = coordinator.initialize()

        assertTrue(state.requiresManualVerification)
        assertFalse(library.isUnlocked())
    }
}

private class MalformedDesktopSettingsCodec : Codec<DesktopSettings> {
    override suspend fun encode(value: DesktopSettings?) = Unit

    override suspend fun decode(): DesktopSettings? =
        Json.decodeFromString<DesktopSettings>("{\"trayIconEnabled\":")
}

private class FailingDesktopSettingsCodec : Codec<DesktopSettings> {
    override suspend fun encode(value: DesktopSettings?) = Unit

    override suspend fun decode(): DesktopSettings? =
        throw SerializationException("desktop settings read failed")
}
