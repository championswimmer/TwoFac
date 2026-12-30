package tech.arnav.twofac.settings

import io.github.xxfast.kstore.Codec
import io.github.xxfast.kstore.storeOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import tech.arnav.twofac.hub.BrowserIntegrationManifestRegistrar
import tech.arnav.twofac.hub.NativeMessagingRegistrationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DesktopSettingsBrowserRegistrationTest {
    @Test
    fun `browser toggle synchronizes registration after persisting lifecycle state`() = runTest {
        val registrar = RecordingManifestRegistrar()
        val manager = manager(initialEnabled = false, registrar = registrar)

        manager.setBrowserIntegrationEnabled(true)
        manager.setBrowserIntegrationEnabled(false)

        assertEquals(listOf(true, false), registrar.enabledValues)
        assertFalse(manager.loadDesktopSettings().browserIntegrationEnabled)
        assertEquals(2, registrar.callsAfterStoreWrite)
    }

    @Test
    fun `startup restores enabled and disabled manifests from stored preference`() = runTest {
        val enabledRegistrar = RecordingManifestRegistrar()
        manager(initialEnabled = true, registrar = enabledRegistrar)
            .synchronizeBrowserIntegrationRegistration()
        val disabledRegistrar = RecordingManifestRegistrar()
        manager(initialEnabled = false, registrar = disabledRegistrar)
            .synchronizeBrowserIntegrationRegistration()

        assertEquals(listOf(true), enabledRegistrar.enabledValues)
        assertEquals(listOf(false), disabledRegistrar.enabledValues)
    }

    @Test
    fun `queued startup synchronization rereads latest setting under registration mutex`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val registrar = GatedManifestRegistrar(entered, release)
        val codec = MemoryDesktopSettingsCodec(DesktopSettings(browserIntegrationEnabled = true))
        val manager = DesktopSettingsManager(
            store = storeOf(codec = codec, default = DesktopSettings()),
            browserManifestRegistrar = registrar,
        )

        val initialSync = launch(start = CoroutineStart.UNDISPATCHED) {
            manager.synchronizeBrowserIntegrationRegistration()
        }
        entered.await()
        val queuedStartup = launch { manager.synchronizeBrowserIntegrationRegistration() }
        yield()
        val disable = launch { manager.setBrowserIntegrationEnabled(false) }
        while (codec.current?.browserIntegrationEnabled != false) yield()
        release.countDown()
        initialSync.join()
        queuedStartup.join()
        disable.join()

        assertEquals(listOf(true, false, false), registrar.enabledValues)
    }

    @Test
    fun `startup store read failure performs safe disabled cleanup instead of crashing`() = runTest {
        val registrar = RecordingManifestRegistrar()
        val manager = DesktopSettingsManager(
            store = storeOf(codec = FailingRegistrationSettingsCodec(), default = DesktopSettings()),
            browserManifestRegistrar = registrar,
        )

        manager.synchronizeBrowserIntegrationRegistration()

        assertEquals(listOf(false), registrar.enabledValues)
    }

    @Test
    fun `registration fault does not fail or roll back the browser setting`() = runTest {
        val registrar = RecordingManifestRegistrar(failure = IllegalStateException("registry unavailable"))
        val manager = manager(initialEnabled = false, registrar = registrar)

        manager.setBrowserIntegrationEnabled(true)

        assertTrue(manager.loadDesktopSettings().browserIntegrationEnabled)
        assertEquals(listOf(true), registrar.enabledValues)
    }

    private fun manager(
        initialEnabled: Boolean,
        registrar: RecordingManifestRegistrar,
    ): DesktopSettingsManager {
        val codec = MemoryDesktopSettingsCodec(DesktopSettings(browserIntegrationEnabled = initialEnabled))
        return DesktopSettingsManager(
            store = storeOf(codec = codec, default = DesktopSettings()),
            browserManifestRegistrar = registrar.onEachCall {
                assertEquals(it, codec.current?.browserIntegrationEnabled)
            },
        )
    }
}

private class MemoryDesktopSettingsCodec(initial: DesktopSettings) : Codec<DesktopSettings> {
    @Volatile var current: DesktopSettings? = initial

    override suspend fun encode(value: DesktopSettings?) {
        current = value
    }

    override suspend fun decode(): DesktopSettings? = current
}

private class FailingRegistrationSettingsCodec : Codec<DesktopSettings> {
    override suspend fun encode(value: DesktopSettings?) = Unit

    override suspend fun decode(): DesktopSettings? = throw IllegalStateException("settings unavailable")
}

private class GatedManifestRegistrar(
    private val entered: CompletableDeferred<Unit>,
    private val release: CountDownLatch,
) : BrowserIntegrationManifestRegistrar {
    val enabledValues = mutableListOf<Boolean>()

    override fun synchronize(enabled: Boolean): NativeMessagingRegistrationResult {
        enabledValues += enabled
        entered.complete(Unit)
        check(release.await(5, TimeUnit.SECONDS)) { "timed out waiting to release registrar" }
        return NativeMessagingRegistrationResult()
    }
}

private class RecordingManifestRegistrar(
    private val failure: Throwable? = null,
) : BrowserIntegrationManifestRegistrar {
    val enabledValues = mutableListOf<Boolean>()
    var callsAfterStoreWrite = 0
    private var assertion: ((Boolean) -> Unit)? = null

    override fun synchronize(enabled: Boolean): NativeMessagingRegistrationResult {
        assertion?.invoke(enabled)
        enabledValues += enabled
        callsAfterStoreWrite += 1
        failure?.let { throw it }
        return NativeMessagingRegistrationResult()
    }

    fun onEachCall(assertion: (Boolean) -> Unit) = apply {
        this.assertion = assertion
    }
}
