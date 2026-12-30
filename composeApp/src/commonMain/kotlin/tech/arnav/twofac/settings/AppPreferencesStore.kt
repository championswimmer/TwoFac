package tech.arnav.twofac.settings

import io.github.xxfast.kstore.KStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.session.PasswordReauthenticationPolicyProvider
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val APP_PREFERENCES_STORAGE_KEY = "twofac_app_preferences"
const val APP_PREFERENCES_STORAGE_FILE = "app_preferences.json"

@Serializable
data class AppPreferences(
    val showUpcomingCode: Boolean = true,
    @Serializable(with = SafePasswordReauthenticationPolicySerializer::class)
    val passwordReauthenticationPolicy: PasswordReauthenticationPolicy = PasswordReauthenticationPolicy(),
)

interface AppPreferencesRepository {
    val preferencesFlow: Flow<AppPreferences>

    suspend fun load(): AppPreferences

    suspend fun setShowUpcomingCode(enabled: Boolean)

    suspend fun setPasswordReauthenticationPolicy(policy: PasswordReauthenticationPolicy)
}

expect fun createPlatformAppPreferencesRepository(): AppPreferencesRepository

internal fun ensureAppPreferencesFileExists(filePath: Path) {
    if (SystemFileSystem.exists(filePath)) return
    SystemFileSystem.sink(filePath).buffered().use { sink ->
        sink.write("""{"showUpcomingCode":true}""".encodeToByteArray())
        sink.flush()
    }
}

class StoreBackedAppPreferencesRepository(
    private val store: KStore<AppPreferences>,
) : AppPreferencesRepository {
    override val preferencesFlow: Flow<AppPreferences> = store.updates.map { it ?: AppPreferences() }

    override suspend fun load(): AppPreferences {
        return store.get() ?: AppPreferences()
    }

    override suspend fun setShowUpcomingCode(enabled: Boolean) {
        val current = load()
        if (current.showUpcomingCode == enabled) return
        store.set(current.copy(showUpcomingCode = enabled))
    }

    override suspend fun setPasswordReauthenticationPolicy(policy: PasswordReauthenticationPolicy) {
        val current = load()
        if (current.passwordReauthenticationPolicy == policy) return
        store.set(current.copy(passwordReauthenticationPolicy = policy))
    }
}

class AppPreferencesPasswordReauthenticationPolicyProvider(
    private val repository: AppPreferencesRepository,
) : PasswordReauthenticationPolicyProvider {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile
    private var policy = PasswordReauthenticationPolicy()
    @Volatile
    private var ready = false
    @Volatile
    private var pendingPolicyPersistence: CompletableDeferred<Unit>? = null
    private val policyWrites = Channel<PolicyWrite>(Channel.UNLIMITED)
    private val stateMutex = Mutex()

    override val isReady: Boolean get() = ready

    init {
        scope.launch {
            var isInitialSnapshot = true
            repository.preferencesFlow.collect { preferences ->
                if (isInitialSnapshot) {
                    isInitialSnapshot = false
                    return@collect
                }
                stateMutex.withLock {
                    if (ready) policy = preferences.passwordReauthenticationPolicy
                }
            }
        }
        scope.launch {
            for (write in policyWrites) {
                try {
                    repository.setPasswordReauthenticationPolicy(write.policy)
                    write.completed.complete(Unit)
                } catch (failure: Throwable) {
                    write.completed.completeExceptionally(failure)
                }
            }
        }
    }

    override fun load(): PasswordReauthenticationPolicy = policy

    override fun save(policy: PasswordReauthenticationPolicy) {
        this.policy = policy
        val completed = CompletableDeferred<Unit>()
        pendingPolicyPersistence = completed
        check(policyWrites.trySend(PolicyWrite(policy, completed)).isSuccess)
    }

    override suspend fun initialize() {
        pendingPolicyPersistence?.await()
        stateMutex.withLock {
            policy = repository.load().passwordReauthenticationPolicy
            ready = true
        }
    }

    override suspend fun flush() {
        pendingPolicyPersistence?.await()
        stateMutex.withLock {
            if (!ready) return
            repository.setPasswordReauthenticationPolicy(policy)
        }
    }

    private data class PolicyWrite(
        val policy: PasswordReauthenticationPolicy,
        val completed: CompletableDeferred<Unit>,
    )
}

/**
 * Older releases did not have this property, so absence retains the policy's Off
 * default. A present but damaged value fails closed to a manual-verification gate
 * while unrelated preferences are retained.
 */
internal object SafePasswordReauthenticationPolicySerializer :
    KSerializer<PasswordReauthenticationPolicy> {
    private val policySerializer = PasswordReauthenticationPolicy.serializer()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val descriptor: SerialDescriptor = policySerializer.descriptor

    override fun serialize(encoder: Encoder, value: PasswordReauthenticationPolicy) {
        val jsonEncoder = encoder as? JsonEncoder
        if (jsonEncoder == null) {
            encoder.encodeSerializableValue(policySerializer, value)
        } else {
            jsonEncoder.encodeJsonElement(json.encodeToJsonElement(policySerializer, value))
        }
    }

    override fun deserialize(decoder: Decoder): PasswordReauthenticationPolicy {
        val jsonDecoder = decoder as? JsonDecoder
            ?: return runCatching {
                decoder.decodeSerializableValue(policySerializer)
            }.getOrDefault(PasswordReauthenticationPolicy())
        val metadata = jsonDecoder.decodeJsonElement()
        return decodeSafely(metadata as? JsonObject)
    }

    private fun decodeSafely(metadata: JsonObject?): PasswordReauthenticationPolicy {
        if (metadata == null) return failClosedPolicy()
        return runCatching {
            require(metadata.keys.all { it in POLICY_METADATA_KEYS })
            val interval = PasswordReauthenticationInterval.entries.first {
                it.name == metadata["interval"]?.jsonPrimitive?.contentOrNull
            }
            val lastVerification = decodeEpoch(metadata, "lastSuccessfulManualVerificationAtEpochSeconds")
            val maxObserved = decodeEpoch(metadata, "maxObservedAtEpochSeconds")
            val rollbackRecovery = decodeEpoch(metadata, "rollbackRecoveryAtEpochSeconds")
            require(
                interval == PasswordReauthenticationInterval.OFF || lastVerification != null,
            )
            PasswordReauthenticationPolicy(
                interval = interval,
                lastSuccessfulManualVerificationAtEpochSeconds = lastVerification,
                maxObservedAtEpochSeconds = maxObserved,
                rollbackRecoveryAtEpochSeconds = rollbackRecovery,
            )
        }.getOrElse {
            failClosedPolicy()
        }
    }

    private fun failClosedPolicy() = PasswordReauthenticationPolicy(
        interval = PasswordReauthenticationInterval.TWO_DAYS,
    )

    private fun decodeEpoch(metadata: JsonObject, key: String): Long? {
        val value = metadata[key] ?: return null
        if (value == JsonNull) return null
        val primitive = value as JsonPrimitive
        require(!primitive.isString)
        return primitive.longOrNull?.takeIf { it >= 0L }
            ?: error("Invalid epoch timestamp")
    }

    private val POLICY_METADATA_KEYS = setOf(
        "interval",
        "lastSuccessfulManualVerificationAtEpochSeconds",
        "maxObservedAtEpochSeconds",
        "rollbackRecoveryAtEpochSeconds",
    )
}
