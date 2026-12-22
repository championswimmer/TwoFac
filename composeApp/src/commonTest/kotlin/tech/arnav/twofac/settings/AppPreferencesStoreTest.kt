package tech.arnav.twofac.settings

import io.github.xxfast.kstore.Codec
import io.github.xxfast.kstore.storeOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.decodeFromString
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class AppPreferencesStoreTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `absent policy metadata migrates to off`() {
        val preferences = json.decodeFromString<AppPreferences>(
            """{"showUpcomingCode":false}""",
        )

        assertFalse(preferences.showUpcomingCode)
        assertEquals(
            PasswordReauthenticationPolicy(),
            preferences.passwordReauthenticationPolicy,
        )
    }

    @Test
    fun `corrupt policy metadata migrates to off without changing other preferences`() {
        val preferences = json.decodeFromString<AppPreferences>(
            """
            {
              "showUpcomingCode": false,
              "passwordReauthenticationPolicy": {
                "interval": "EVERY_HOUR",
                "lastSuccessfulManualVerificationAtEpochSeconds": 1234
              }
            }
            """.trimIndent(),
        )

        assertFalse(preferences.showUpcomingCode)
        assertEquals(PasswordReauthenticationInterval.OFF, preferences.passwordReauthenticationPolicy.interval)
        assertNull(preferences.passwordReauthenticationPolicy.lastSuccessfulManualVerificationAtEpochSeconds)
    }

    @Test
    fun `corrupt timestamp rejects policy metadata`() {
        val preferences = json.decodeFromString<AppPreferences>(
            """
            {
              "showUpcomingCode": true,
              "passwordReauthenticationPolicy": {
                "interval": "SEVEN_DAYS",
                "lastSuccessfulManualVerificationAtEpochSeconds": "not-a-time"
              }
            }
            """.trimIndent(),
        )

        assertEquals(PasswordReauthenticationPolicy(), preferences.passwordReauthenticationPolicy)
    }

    @Test
    fun `enabled metadata without manual verification migrates to off`() {
        val preferences = json.decodeFromString<AppPreferences>(
            """
            {
              "passwordReauthenticationPolicy": {
                "interval": "SEVEN_DAYS",
                "maxObservedAtEpochSeconds": 1234
              }
            }
            """.trimIndent(),
        )

        assertEquals(PasswordReauthenticationPolicy(), preferences.passwordReauthenticationPolicy)
    }

    @Test
    fun `unsupported metadata fields are rejected rather than retained as secrets`() {
        val preferences = json.decodeFromString<AppPreferences>(
            """
            {
              "passwordReauthenticationPolicy": {
                "interval": "TWO_DAYS",
                "lastSuccessfulManualVerificationAtEpochSeconds": 1234,
                "passkey": "super-secret-passkey"
              }
            }
            """.trimIndent(),
        )

        assertEquals(PasswordReauthenticationPolicy(), preferences.passwordReauthenticationPolicy)
    }

    @Test
    fun `policy metadata round trips through repository codec`() = runTest {
        val codec = AppPreferencesMemoryCodec()
        val repository = StoreBackedAppPreferencesRepository(
            storeOf(codec = codec, default = AppPreferences()),
        )
        val expected = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.FIFTEEN_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1_700_000_000,
            maxObservedAtEpochSeconds = 1_700_000_010,
            rollbackRecoveryAtEpochSeconds = 1_700_000_020,
        )

        repository.setPasswordReauthenticationPolicy(expected)
        repository.setShowUpcomingCode(false)

        val restored = StoreBackedAppPreferencesRepository(
            storeOf(codec = codec, default = AppPreferences()),
        ).load()
        assertFalse(restored.showUpcomingCode)
        assertEquals(expected, restored.passwordReauthenticationPolicy)
    }

    @Test
    fun `serialized metadata contains only non secret policy fields`() {
        val serialized = json.encodeToString(
            AppPreferences(
                passwordReauthenticationPolicy = PasswordReauthenticationPolicy(
                    interval = PasswordReauthenticationInterval.THIRTY_DAYS,
                    lastSuccessfulManualVerificationAtEpochSeconds = 123,
                    maxObservedAtEpochSeconds = 124,
                    rollbackRecoveryAtEpochSeconds = 125,
                ),
            ),
        )
        val metadata = json.parseToJsonElement(serialized).jsonObject
            .getValue("passwordReauthenticationPolicy").jsonObject

        assertEquals(
            setOf(
                "interval",
                "lastSuccessfulManualVerificationAtEpochSeconds",
                "maxObservedAtEpochSeconds",
                "rollbackRecoveryAtEpochSeconds",
            ),
            metadata.keys,
        )
        assertFalse(serialized.contains("super-secret-passkey"))
    }

    @Test
    fun `enabled policy choices are exactly supported intervals`() {
        assertEquals(
            listOf(2, 7, 15, 30, 90),
            PasswordReauthenticationInterval.entries
                .filterNot { it == PasswordReauthenticationInterval.OFF }
                .map { it.days },
        )
    }
}

private class AppPreferencesMemoryCodec : Codec<AppPreferences> {
    private val json = Json
    private var encoded: String? = null

    override suspend fun encode(value: AppPreferences?) {
        encoded = value?.let(json::encodeToString)
    }

    override suspend fun decode(): AppPreferences? {
        return encoded?.let(json::decodeFromString)
    }
}
