package tech.arnav.twofac.hub

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tech.arnav.twofac.lib.hub.HubAccountsChangedEvent
import tech.arnav.twofac.lib.hub.HubClientType
import tech.arnav.twofac.lib.hub.HubEvent
import tech.arnav.twofac.lib.hub.HubFrameCodec
import tech.arnav.twofac.lib.hub.HubFrameDecoder
import tech.arnav.twofac.lib.hub.HubMethod
import tech.arnav.twofac.lib.hub.HubProtocolCodec
import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse
import tech.arnav.twofac.lib.hub.HubSubscribeParams
import tech.arnav.twofac.lib.hub.HubVaultState
import tech.arnav.twofac.lib.hub.HubVaultStateChangedEvent
import tech.arnav.twofac.session.VaultUnlockEvent
import tech.arnav.twofac.settings.DesktopClientAccessInvalidation
import java.io.IOException
import java.nio.channels.ClosedChannelException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DesktopHubServer internal constructor(
    private val transport: HubTransport,
    private val discoveryWriter: DesktopHubDiscoveryWriter,
    private val requestHandler: DesktopHubRequestHandler,
    private val vaultEvents: SharedFlow<VaultUnlockEvent>? = null,
    private val accountEvents: SharedFlow<Unit>? = null,
    private val clientAccessInvalidations: SharedFlow<DesktopClientAccessInvalidation>? = null,
    private val eventAuthorizer: suspend (HubRequest) -> Boolean,
    private val uiEvents: DesktopHubUiEvents = DesktopHubUiEvents(),
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = ConcurrentHashMap.newKeySet<DesktopHubSession>()
    private var acceptJob: Job? = null
    private var started = false

    fun start() {
        check(!started) { "Desktop Hub is already started" }
        transport.prepare()
        started = true
        discoveryWriter.write()
        acceptJob = scope.launch { acceptConnections() }
        clientAccessInvalidations?.let { source ->
            scope.launch {
                source.collect { invalidation ->
                    sessions.toList().filter {
                        (invalidation.clientId != null && it.clientId == invalidation.clientId) ||
                            (invalidation.clientType != null && it.clientType == invalidation.clientType)
                    }.forEach {
                        sessions -= it
                        it.close()
                    }
                }
            }
        }
        accountEvents?.let { source ->
            scope.launch {
                source.collect {
                    broadcast(
                        HubMethod.ACCOUNTS_CHANGED,
                        HubProtocolCodec.encodePayload(
                            HubAccountsChangedEvent(),
                            HubAccountsChangedEvent.serializer(),
                        ),
                    )
                }
            }
        }
        vaultEvents?.let { source ->
            scope.launch {
                source.collect { event ->
                    when (event) {
                        is VaultUnlockEvent.Locked -> broadcast(
                            HubMethod.VAULT_LOCKED,
                            HubProtocolCodec.encodePayload(
                                HubVaultStateChangedEvent(HubVaultState.LOCKED),
                                HubVaultStateChangedEvent.serializer(),
                            ),
                        )
                        is VaultUnlockEvent.Unlocked -> broadcast(
                            HubMethod.VAULT_UNLOCKED,
                            HubProtocolCodec.encodePayload(
                                HubVaultStateChangedEvent(HubVaultState.UNLOCKED),
                                HubVaultStateChangedEvent.serializer(),
                            ),
                        )
                    }
                }
            }
        }
    }

    private suspend fun acceptConnections() {
        while (scopeJobActive()) {
            try {
                val connection = transport.accept()
                val session = DesktopHubSession(connection)
                sessions += session
                scope.launch {
                    try {
                        handleConnection(session)
                    } catch (_: CancellationException) {
                        // Shutdown path.
                    } catch (_: IOException) {
                        // Peers may disappear between frames.
                    } finally {
                        sessions -= session
                        session.close()
                    }
                }
            } catch (_: ClosedChannelException) {
                break
            } catch (_: CancellationException) {
                break
            } catch (_: IOException) {
                if (started) continue
                break
            }
        }
    }

    private suspend fun handleConnection(session: DesktopHubSession) {
        val decoder = HubFrameDecoder()
        while (true) {
            val chunk = session.connection.readChunk() ?: break
            val payloads = try {
                decoder.append(chunk)
            } catch (_: Throwable) {
                return
            }
            for (payload in payloads) {
                val request = try {
                    HubProtocolCodec.decodeRequest(payload)
                } catch (_: Throwable) {
                    return
                }
                if (request.clientId == "desktop-instance" && request.method == HubMethod.PING) {
                    uiEvents.requestFocus()
                }
                val subscribedEvents = if (request.method == HubMethod.SUBSCRIBE) {
                    try {
                        HubProtocolCodec.decodePayload(
                            requireNotNull(request.params),
                            HubSubscribeParams.serializer(),
                        ).events.toSet()
                    } catch (_: Throwable) {
                        emptySet()
                    }
                } else {
                    null
                }
                val response = requestHandler.handle(request)
                if (response.error == null) {
                    if (request.method != HubMethod.PING && request.method != HubMethod.PAIR_CLIENT) {
                        session.clientId = request.clientId
                        session.clientType = request.clientType
                    }
                    if (subscribedEvents != null) {
                        session.subscriptionAuthorizationRequest = request
                        session.subscriptions.clear()
                        session.subscriptions += subscribedEvents
                    }
                }
                session.sendResponse(response)
            }
        }
    }

    private suspend fun broadcast(method: HubMethod, params: kotlinx.serialization.json.JsonElement) {
        val event = HubEvent(
            id = UUID.randomUUID().toString(),
            method = method,
            params = params,
        )
        val bytes = HubFrameCodec.encode(HubProtocolCodec.encodeEvent(event))
        sessions.toList().forEach { session ->
            if (!session.subscriptions.contains(method)) return@forEach
            val authorizationRequest = session.subscriptionAuthorizationRequest
            if (authorizationRequest == null || !eventAuthorizer(authorizationRequest)) {
                sessions -= session
                session.close()
                return@forEach
            }
            try {
                session.send(bytes)
            } catch (_: IOException) {
                sessions -= session
                session.close()
            }
        }
    }

    suspend fun stop() {
        if (!started) return
        started = false
        broadcast(HubMethod.HUB_SHUTTING_DOWN, kotlinx.serialization.json.JsonObject(emptyMap()))
        discoveryWriter.clearIfOwned()
        acceptJob?.cancel()
        transport.close()
        sessions.forEach(DesktopHubSession::close)
        sessions.clear()
        scope.cancel()
    }

    override fun close() {
        runBlocking { stop() }
    }

    private fun scopeJobActive(): Boolean = started
}

private class DesktopHubSession(
    val connection: HubConnection,
) : AutoCloseable {
    val subscriptions = ConcurrentHashMap.newKeySet<HubMethod>()
    @Volatile
    var clientId: String? = null
    @Volatile
    var clientType: HubClientType? = null
    @Volatile
    var subscriptionAuthorizationRequest: HubRequest? = null

    suspend fun sendResponse(response: HubResponse) {
        send(HubFrameCodec.encode(HubProtocolCodec.encodeResponse(response)))
    }

    suspend fun send(bytes: ByteArray) = connection.write(bytes)

    override fun close() = connection.close()
}
