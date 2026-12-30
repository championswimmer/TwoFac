package tech.arnav.twofac.settings

import io.github.xxfast.kstore.Codec
import io.github.xxfast.kstore.storeOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.decodeFromString
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.storage.MemoryStorage
import tech.arnav.twofac.session.VaultUnlockCoordinator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun `corrupt policy metadata fails closed without changing other preferences`() {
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
        assertEquals(PasswordReauthenticationInterval.TWO_DAYS, preferences.passwordReauthenticationPolicy.interval)
        assertNull(preferences.passwordReauthenticationPolicy.lastSuccessfulManualVerificationAtEpochSeconds)
    }

    @Test
    fun `corrupt timestamp rejects policy metadata and requires manual verification`() {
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

        assertEquals(
            PasswordReauthenticationInterval.TWO_DAYS,
            preferences.passwordReauthenticationPolicy.interval,
        )
        assertNull(
            preferences.passwordReauthenticationPolicy.lastSuccessfulManualVerificationAtEpochSeconds,
        )
    }

    @Test
    fun `present null policy value fails closed`() {
        assertPolicyValueFailsClosed("null")
    }

    @Test
    fun `present primitive policy value fails closed`() {
        assertPolicyValueFailsClosed("\"corrupt\"")
    }

    @Test
    fun `enabled metadata without manual verification remains manual-gated`() {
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

        assertEquals(
            PasswordReauthenticationInterval.TWO_DAYS,
            preferences.passwordReauthenticationPolicy.interval,
        )
        assertNull(
            preferences.passwordReauthenticationPolicy.lastSuccessfulManualVerificationAtEpochSeconds,
        )
    }

    private fun assertPolicyValueFailsClosed(value: String) {
        val preferences = json.decodeFromString<AppPreferences>(
            """
            {
              "showUpcomingCode": false,
              "passwordReauthenticationPolicy": $value
            }
            """.trimIndent(),
        )

        assertFalse(preferences.showUpcomingCode)
        assertEquals(
            PasswordReauthenticationInterval.TWO_DAYS,
            preferences.passwordReauthenticationPolicy.interval,
        )
        assertNull(
            preferences.passwordReauthenticationPolicy
                .lastSuccessfulManualVerificationAtEpochSeconds,
        )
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

        assertEquals(
            PasswordReauthenticationInterval.TWO_DAYS,
            preferences.passwordReauthenticationPolicy.interval,
        )
        assertNull(
            preferences.passwordReauthenticationPolicy.lastSuccessfulManualVerificationAtEpochSeconds,
        )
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

    @Test
    fun `reauthentication provider loads and persists preference metadata`() = runTest {
        val codec = AppPreferencesMemoryCodec()
        val initialPolicy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.SEVEN_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1234,
        )
        val repository = StoreBackedAppPreferencesRepository(
            storeOf(
                codec = codec,
                default = AppPreferences(passwordReauthenticationPolicy = initialPolicy),
            ),
        )
        val provider = AppPreferencesPasswordReauthenticationPolicyProvider(repository)

        assertFalse(provider.isReady)
        provider.initialize()
        assertTrue(provider.isReady)
        assertEquals(initialPolicy, provider.load())

        val updated = initialPolicy.copy(maxObservedAtEpochSeconds = 5678)
        provider.save(updated)
        provider.flush()

        assertEquals(updated, repository.load().passwordReauthenticationPolicy)
    }

    @Test
    fun `provider ignores initial repository snapshot and observes later updates`() = runTest {
        val persistedPolicy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.SEVEN_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 1234,
        )
        val repository = AppPreferencesOrderingRepository(
            persistedPolicy = persistedPolicy,
            initialSnapshotPolicy = PasswordReauthenticationPolicy(),
        )
        val provider = AppPreferencesPasswordReauthenticationPolicyProvider(repository)

        repository.initialSnapshotDelivered.await()
        assertFalse(provider.isReady)

        provider.initialize()
        assertEquals(persistedPolicy, provider.load())

        repeat(20) { revision ->
            val savedPolicy = persistedPolicy.copy(maxObservedAtEpochSeconds = revision.toLong())
            provider.save(savedPolicy)
            provider.flush()
            assertEquals(savedPolicy, provider.load())
            assertEquals(savedPolicy, repository.load().passwordReauthenticationPolicy)
        }

        val externalPolicy = persistedPolicy.copy(maxObservedAtEpochSeconds = 9001)
        repository.emitExternalUpdate(externalPolicy)
        assertEquals(externalPolicy, provider.load())
    }

    @Test
    fun `flush failure can be retried without reinitialization`() = runTest {
        val repository = AppPreferencesOrderingRepository(
            persistedPolicy = PasswordReauthenticationPolicy(),
            initialSnapshotPolicy = PasswordReauthenticationPolicy(),
            failNextPolicyWrite = true,
        )
        val provider = AppPreferencesPasswordReauthenticationPolicyProvider(repository)
        provider.initialize()
        val savedPolicy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.TWO_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 2468,
        )
        provider.save(savedPolicy)

        assertFailsWith<IllegalStateException> { provider.flush() }
        assertEquals(savedPolicy, provider.load())

        provider.flush()
        assertEquals(savedPolicy, repository.load().passwordReauthenticationPolicy)
        provider.initialize()
        assertEquals(savedPolicy, provider.load())
    }

    @Test
    fun `delayed initial repository snapshot cannot overwrite saved policy`() = runTest {
        val releaseInitialSnapshot = CompletableDeferred<Unit>()
        val persistedPolicy = PasswordReauthenticationPolicy(
            interval = PasswordReauthenticationInterval.FIFTEEN_DAYS,
            lastSuccessfulManualVerificationAtEpochSeconds = 4321,
        )
        val repository = AppPreferencesOrderingRepository(
            persistedPolicy = persistedPolicy,
            initialSnapshotPolicy = PasswordReauthenticationPolicy(),
            releaseInitialSnapshot = releaseInitialSnapshot,
        )
        val provider = AppPreferencesPasswordReauthenticationPolicyProvider(repository)

        provider.initialize()
        val savedPolicy = persistedPolicy.copy(maxObservedAtEpochSeconds = 9999)
        provider.save(savedPolicy)
        provider.flush()

        releaseInitialSnapshot.complete(Unit)
        repository.initialSnapshotDelivered.await()

        assertEquals(savedPolicy, provider.load())
        assertEquals(savedPolicy, repository.load().passwordReauthenticationPolicy)
    }

    @Test
    fun `coordinator initialization uses persisted policy before allowing access`() = runTest {
        val codec = AppPreferencesMemoryCodec()
        val repository = StoreBackedAppPreferencesRepository(
            storeOf(
                codec = codec,
                default = AppPreferences(
                    passwordReauthenticationPolicy = PasswordReauthenticationPolicy(
                        interval = PasswordReauthenticationInterval.TWO_DAYS,
                        lastSuccessfulManualVerificationAtEpochSeconds = 1,
                    ),
                ),
            ),
        )
        val provider = AppPreferencesPasswordReauthenticationPolicyProvider(repository)
        val lib = TwoFacLib.initialise(MemoryStorage(), "passkey")
        val coordinator = VaultUnlockCoordinator(
            lib,
            provider,
            PasswordReauthenticationEvaluator(object : PasswordReauthenticationClock {
                override fun nowEpochSeconds(): Long = 200_000
            }),
        )

        assertFalse(coordinator.state.value.isAccessAllowed)
        assertTrue(coordinator.initialize().requiresManualVerification)
        assertFalse(lib.isUnlocked())
    }
}

private class AppPreferencesOrderingRepository(
    persistedPolicy: PasswordReauthenticationPolicy,
    private val initialSnapshotPolicy: PasswordReauthenticationPolicy,
    private val releaseInitialSnapshot: CompletableDeferred<Unit>? = null,
    private var failNextPolicyWrite: Boolean = false,
) : AppPreferencesRepository {
    private var preferences = AppPreferences(passwordReauthenticationPolicy = persistedPolicy)
    private val externalUpdates = Channel<AppPreferencesUpdate>(Channel.UNLIMITED)
    val initialSnapshotDelivered = CompletableDeferred<Unit>()

    override val preferencesFlow = flow {
        releaseInitialSnapshot?.await()
        emit(preferences.copy(passwordReauthenticationPolicy = initialSnapshotPolicy))
        initialSnapshotDelivered.complete(Unit)
        for (update in externalUpdates) {
            preferences = preferences.copy(passwordReauthenticationPolicy = update.policy)
            emit(preferences)
            update.delivered.complete(Unit)
        }
    }

    override suspend fun load(): AppPreferences = preferences

    override suspend fun setShowUpcomingCode(enabled: Boolean) {
        preferences = preferences.copy(showUpcomingCode = enabled)
    }

    override suspend fun setPasswordReauthenticationPolicy(policy: PasswordReauthenticationPolicy) {
        if (failNextPolicyWrite) {
            failNextPolicyWrite = false
            error("simulated persistence failure")
        }
        preferences = preferences.copy(passwordReauthenticationPolicy = policy)
    }

    suspend fun emitExternalUpdate(policy: PasswordReauthenticationPolicy) {
        val update = AppPreferencesUpdate(policy)
        externalUpdates.send(update)
        update.delivered.await()
    }

    private data class AppPreferencesUpdate(
        val policy: PasswordReauthenticationPolicy,
        val delivered: CompletableDeferred<Unit> = CompletableDeferred(),
    )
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
