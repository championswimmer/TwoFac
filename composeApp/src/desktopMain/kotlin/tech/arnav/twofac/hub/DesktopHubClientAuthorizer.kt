package tech.arnav.twofac.hub

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubErrorCode
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubPairClientParams
import tech.arnav.twofac.lib.hub.HubPairClientResult
import tech.arnav.twofac.lib.hub.HubPairingStatus
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.settings.DesktopSettingsManager
import tech.arnav.twofac.settings.PairedClientRecord
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

internal sealed interface DesktopHubAuthorizationDecision {
    data class Authorized(val pairingStatus: HubPairingStatus) : DesktopHubAuthorizationDecision
    data class Denied(
        val code: HubErrorCode,
        val message: String,
        val retryable: Boolean = false,
    ) : DesktopHubAuthorizationDecision
}

/** A user-visible request that blocks pairing until an explicit Desktop decision is made. */
class DesktopPairingApprovalRequest internal constructor(
    val clientId: String,
    val clientType: HubClientType,
    val displayName: String,
    val verificationCode: String,
) {
    private val decision = CompletableDeferred<Boolean>()
    private val finished = CompletableDeferred<Unit>()

    fun allow() {
        decision.complete(true)
    }

    fun deny() {
        decision.complete(false)
    }

    internal suspend fun awaitResult(timeoutMillis: Long): Boolean =
        withTimeoutOrNull(timeoutMillis) { decision.await() } ?: false

    internal suspend fun awaitFinished() {
        finished.await()
    }

    internal fun markFinished() {
        finished.complete(Unit)
    }
}

class DesktopHubClientAuthorizer internal constructor(
    private val settingsManager: DesktopSettingsManager,
    private val uiEvents: DesktopHubUiEvents,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val approvalTimeoutMillis: Long = 90_000,
) {
    private val pairingRequestsFlow = MutableSharedFlow<DesktopPairingApprovalRequest>(
        extraBufferCapacity = 8,
    )
    val pairingRequests: SharedFlow<DesktopPairingApprovalRequest> =
        pairingRequestsFlow.asSharedFlow()

    private val limiter = AttemptLimiter(nowEpochMillis)
    private val pendingPairings = mutableSetOf<String>()
    private val pendingPairingsMutex = Mutex()
    private val recentlySeen = mutableMapOf<String, Long>()

    internal suspend fun authorize(request: HubRequest): DesktopHubAuthorizationDecision {
        if (request.method == HubMethod.PING || request.method == HubMethod.PAIR_CLIENT) {
            return DesktopHubAuthorizationDecision.Authorized(HubPairingStatus.NOT_APPLICABLE)
        }
        val clientId = request.clientId?.takeIf { it.isNotBlank() }
            ?: return pairingRequired("A client identifier is required")
        val settings = settingsManager.loadDesktopSettings()
        val client = settings.pairedClients.firstOrNull { it.clientId == clientId }
        if (client == null) {
            if (clientId in settings.revokedClientIds) {
                return denied("This client was revoked")
            }
            if (request.clientType == HubClientType.CLI && settings.cliIntegrationEnabled) {
                return DesktopHubAuthorizationDecision.Authorized(HubPairingStatus.NOT_APPLICABLE)
            }
            return pairingRequired("Pair this client before accessing the Desktop Hub")
        }
        if (request.clientType != null && request.clientType != client.clientType) {
            return denied("Client type does not match the paired client")
        }
        val token = request.sessionToken?.takeIf { it.isNotBlank() }
            ?: return denied("Client authentication token is missing")
        if (!integrationEnabled(settings.cliIntegrationEnabled, settings.browserIntegrationEnabled, client.clientType)) {
            return denied("This client integration is disabled")
        }
        if (!ClientTokenCodec.matches(token, client.tokenHash)) {
            return denied("Client authentication token is invalid")
        }
        val now = nowEpochMillis()
        val shouldMarkSeen = synchronized(recentlySeen) {
            val previous = recentlySeen[clientId] ?: 0L
            if (now - previous >= LAST_SEEN_WRITE_INTERVAL_MILLIS) {
                recentlySeen[clientId] = now
                true
            } else {
                false
            }
        }
        if (shouldMarkSeen) settingsManager.markClientSeen(clientId, now)
        return DesktopHubAuthorizationDecision.Authorized(HubPairingStatus.PAIRED)
    }

    internal suspend fun pair(request: HubRequest, params: HubPairClientParams): HubPairClientResult {
        val clientId = request.clientId?.trim().orEmpty()
        requireValidClientId(clientId)
        requireValidDisplayName(params.displayName)
        if (request.clientType != null && request.clientType != params.clientType) {
            throw DesktopHubClientAuthorizationException(
                HubErrorCode.INVALID_PARAMS,
                "Pairing client type does not match the request client type",
            )
        }
        val settings = settingsManager.loadDesktopSettings()
        if (!integrationEnabled(settings.cliIntegrationEnabled, settings.browserIntegrationEnabled, params.clientType)) {
            throw DesktopHubClientAuthorizationException(
                HubErrorCode.UNAUTHORIZED_CLIENT,
                "Enable this client integration in Desktop Settings before pairing",
            )
        }
        if (!limiter.tryAcquire(clientId)) {
            throw DesktopHubClientAuthorizationException(
                HubErrorCode.PAIRING_REQUIRED,
                "Too many pairing attempts; wait before trying again",
                retryable = true,
            )
        }
        pendingPairingsMutex.withLock {
            if (!pendingPairings.add(clientId)) {
                throw DesktopHubClientAuthorizationException(
                    HubErrorCode.PAIRING_REQUIRED,
                    "A pairing request for this client is already pending",
                    retryable = true,
                )
            }
        }
        val approval = DesktopPairingApprovalRequest(
            clientId = clientId,
            clientType = params.clientType,
            displayName = params.displayName.trim(),
            verificationCode = createVerificationCode(),
        )
        try {
            uiEvents.requestFocus()
            if (!pairingRequestsFlow.tryEmit(approval)) {
                throw DesktopHubClientAuthorizationException(
                    HubErrorCode.PAIRING_REQUIRED,
                    "Desktop is busy with pairing requests; try again shortly",
                    retryable = true,
                )
            }
            if (!approval.awaitResult(approvalTimeoutMillis)) {
                throw DesktopHubClientAuthorizationException(
                    HubErrorCode.PAIRING_REQUIRED,
                    "Pairing was denied or timed out",
                    retryable = true,
                )
            }
            val token = ClientTokenCodec.issue(random)
            val now = nowEpochMillis()
            settingsManager.savePairedClient(
                PairedClientRecord(
                    clientId = clientId,
                    clientType = params.clientType,
                    displayName = params.displayName.trim(),
                    tokenHash = ClientTokenCodec.hash(token, random),
                    pairedAtEpochMillis = now,
                    lastSeenEpochMillis = now,
                ),
            )
            return HubPairClientResult(clientId = clientId, sessionToken = token)
        } finally {
            approval.markFinished()
            pendingPairingsMutex.withLock { pendingPairings.remove(clientId) }
        }
    }

    internal fun enforceManualUnlockRateLimit(request: HubRequest) {
        val clientId = request.clientId?.takeIf { it.isNotBlank() } ?: "unknown"
        if (!limiter.tryAcquireManualUnlock(clientId)) {
            throw DesktopHubClientAuthorizationException(
                HubErrorCode.HUB_LOCKED,
                "Too many unlock attempts; wait before trying again",
                retryable = true,
            )
        }
    }

    internal fun recordManualUnlockFailure(request: HubRequest) {
        limiter.recordManualUnlockFailure(request.clientId ?: "unknown")
    }

    private fun createVerificationCode(): String = buildString(6) {
        repeat(6) {
            append(VERIFICATION_ALPHABET[random.nextInt(VERIFICATION_ALPHABET.length)])
        }
    }

    private fun integrationEnabled(
        cliEnabled: Boolean,
        browserEnabled: Boolean,
        type: HubClientType,
    ): Boolean = when (type) {
        HubClientType.CLI -> cliEnabled
        HubClientType.CHROME_EXTENSION,
        HubClientType.FIREFOX_EXTENSION,
        HubClientType.OTHER,
        -> browserEnabled
    }

    private fun requireValidClientId(clientId: String) {
        if (clientId.length !in 1..128 || clientId.any { it.isWhitespace() || it.isISOControl() }) {
            throw DesktopHubClientAuthorizationException(
                HubErrorCode.INVALID_PARAMS,
                "Client identifier is invalid",
            )
        }
    }

    private fun requireValidDisplayName(displayName: String) {
        if (displayName.trim().length !in 1..80 || displayName.any(Char::isISOControl)) {
            throw DesktopHubClientAuthorizationException(
                HubErrorCode.INVALID_PARAMS,
                "Client display name is invalid",
            )
        }
    }

    private fun pairingRequired(message: String) = DesktopHubAuthorizationDecision.Denied(
        HubErrorCode.PAIRING_REQUIRED,
        message,
        retryable = true,
    )

    private fun denied(message: String) = DesktopHubAuthorizationDecision.Denied(
        HubErrorCode.UNAUTHORIZED_CLIENT,
        message,
    )

    private companion object {
        const val LAST_SEEN_WRITE_INTERVAL_MILLIS = 30_000L
        const val VERIFICATION_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}

internal class DesktopHubClientAuthorizationException(
    val code: HubErrorCode,
    message: String,
    val retryable: Boolean = false,
) : IllegalStateException(message)

internal object ClientTokenCodec {
    fun issue(random: SecureRandom): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return base64(bytes)
    }

    fun hash(token: String, random: SecureRandom = SecureRandom()): String {
        val salt = ByteArray(16)
        random.nextBytes(salt)
        return "${base64(salt)}:${base64(digest(salt, token))}"
    }

    fun matches(token: String, encoded: String): Boolean {
        val parts = encoded.split(':', limit = 2)
        if (parts.size != 2) return false
        return try {
            val salt = Base64.getUrlDecoder().decode(parts[0])
            val expected = Base64.getUrlDecoder().decode(parts[1])
            MessageDigest.isEqual(digest(salt, token), expected)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun digest(salt: ByteArray, token: String): ByteArray =
        MessageDigest.getInstance("SHA-256").apply {
            update(salt)
            update(token.toByteArray(Charsets.UTF_8))
        }.digest()

    private fun base64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

private class AttemptLimiter(
    private val now: () -> Long,
) {
    private data class Bucket(val attempts: ArrayDeque<Long> = ArrayDeque())

    private val pairing = mutableMapOf<String, Bucket>()
    private val unlockFailures = mutableMapOf<String, Bucket>()

    fun tryAcquire(key: String): Boolean = synchronized(this) {
        allowAndRecord(pairing.getOrPut(key, ::Bucket), PAIRING_LIMIT)
    }

    fun tryAcquireManualUnlock(key: String): Boolean = synchronized(this) {
        prune(unlockFailures.getOrPut(key, ::Bucket)) < MANUAL_UNLOCK_LIMIT
    }

    fun recordManualUnlockFailure(key: String) = synchronized(this) {
        val bucket = unlockFailures.getOrPut(key, ::Bucket)
        bucket.attempts.addLast(now())
        prune(bucket)
    }

    private fun allowAndRecord(bucket: Bucket, limit: Int): Boolean {
        if (prune(bucket) >= limit) return false
        bucket.attempts.addLast(now())
        return true
    }

    private fun prune(bucket: Bucket): Int {
        val cutoff = now() - WINDOW_MILLIS
        while (bucket.attempts.firstOrNull()?.let { it < cutoff } == true) {
            bucket.attempts.removeFirst()
        }
        return bucket.attempts.size
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
        const val PAIRING_LIMIT = 5
        const val MANUAL_UNLOCK_LIMIT = 5
    }
}
