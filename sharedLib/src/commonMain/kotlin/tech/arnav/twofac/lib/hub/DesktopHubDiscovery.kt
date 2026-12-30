package tech.arnav.twofac.lib.hub

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tech.arnav.twofac.lib.PublicApi

/** The discovery document stored as `desktop-hub.json` in the user's TwoFac AppData directory. */
@PublicApi
@Serializable
data class DesktopHubDescriptor(
    val schemaVersion: Int = HubProtocol.DISCOVERY_SCHEMA_VERSION,
    val protocolVersion: String = HubProtocol.CURRENT_VERSION,
    val desktopVersion: String,
    val executablePath: String,
    val endpoint: String,
    val pid: Long,
    val updatedAtEpochMillis: Long,
)

@PublicApi
@Serializable
enum class DesktopHubDetectionState {
    DESKTOP_RUNNING,
    DESKTOP_INSTALLED_NOT_RUNNING,
    DESKTOP_NOT_INSTALLED,
}

@PublicApi
object DesktopHubDescriptorCodec {
    private const val MAX_DESCRIPTOR_SIZE_BYTES = 64 * 1024

    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun encode(descriptor: DesktopHubDescriptor): ByteArray {
        DesktopHubDiscovery.validate(descriptor)
        return json.encodeToString(DesktopHubDescriptor.serializer(), descriptor)
            .encodeToByteArray()
            .also(::validateSize)
    }

    fun decode(bytes: ByteArray): DesktopHubDescriptor {
        validateSize(bytes)
        val descriptor = json.decodeFromString(DesktopHubDescriptor.serializer(), bytes.decodeToString())
        DesktopHubDiscovery.validate(descriptor)
        return descriptor
    }

    private fun validateSize(bytes: ByteArray) {
        if (bytes.isEmpty()) throw HubProtocolException("Desktop Hub descriptor must not be empty")
        if (bytes.size > MAX_DESCRIPTOR_SIZE_BYTES) {
            throw HubProtocolException("Desktop Hub descriptor exceeds $MAX_DESCRIPTOR_SIZE_BYTES bytes")
        }
    }
}

/** Pure detection policy; platform code supplies installation, reachability, PID, and ping evidence. */
@PublicApi
object DesktopHubDiscovery {
    fun validate(descriptor: DesktopHubDescriptor) {
        if (descriptor.schemaVersion != HubProtocol.DISCOVERY_SCHEMA_VERSION) {
            throw HubProtocolException("Unsupported Desktop Hub descriptor schema: ${descriptor.schemaVersion}")
        }
        if (!HubProtocol.isCompatible(descriptor.protocolVersion)) {
            throw HubProtocolException("Unsupported Desktop Hub protocol version: ${descriptor.protocolVersion}")
        }
        if (descriptor.desktopVersion.isBlank() ||
            descriptor.executablePath.isBlank() ||
            descriptor.endpoint.isBlank()
        ) {
            throw HubProtocolException("Desktop Hub descriptor text fields must not be blank")
        }
        if (descriptor.pid <= 0) throw HubProtocolException("Desktop Hub descriptor PID must be positive")
        if (descriptor.updatedAtEpochMillis < 0) {
            throw HubProtocolException("Desktop Hub descriptor timestamp must not be negative")
        }
    }

    fun detect(
        descriptor: DesktopHubDescriptor?,
        installationPresent: Boolean,
        endpointReachable: Boolean,
        descriptorPidRunning: Boolean,
        pingSucceeded: Boolean,
    ): DesktopHubDetectionState {
        if (descriptor != null && isValid(descriptor) &&
            endpointReachable && descriptorPidRunning && pingSucceeded
        ) {
            return DesktopHubDetectionState.DESKTOP_RUNNING
        }
        if (installationPresent || descriptor != null) {
            return DesktopHubDetectionState.DESKTOP_INSTALLED_NOT_RUNNING
        }
        return DesktopHubDetectionState.DESKTOP_NOT_INSTALLED
    }

    private fun isValid(descriptor: DesktopHubDescriptor): Boolean = try {
        validate(descriptor)
        true
    } catch (_: HubProtocolException) {
        false
    }
}
