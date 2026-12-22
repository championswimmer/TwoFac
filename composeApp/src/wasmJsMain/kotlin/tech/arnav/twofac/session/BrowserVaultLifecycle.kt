@file:OptIn(ExperimentalWasmJsInterop::class)

package tech.arnav.twofac.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal interface BrowserLifecycleEventSource {
    fun takeEvent(): String?
}

internal class BrowserVaultLifecycle(
    private val coordinator: VaultLifecycleController,
    private val eventSource: BrowserLifecycleEventSource = NativeBrowserLifecycleEventSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    fun start() {
        scope.launch {
            coordinator.onApplicationStart()
            while (true) {
                while (true) {
                    val event = eventSource.takeEvent() ?: break
                    process(event)
                }
                delay(EVENT_POLL_MILLIS)
            }
        }
    }

    internal fun process(event: String): VaultUnlockGateState = when (event) {
        "FOREGROUND", "RESTORED", "POPUP_REOPENED" -> coordinator.onApplicationForeground()
        "HIDDEN", "PAGEHIDE" -> coordinator.onPageHidden()
        else -> coordinator.onApplicationForeground()
    }

    private companion object {
        const val EVENT_POLL_MILLIS = 100L
    }
}

private object NativeBrowserLifecycleEventSource : BrowserLifecycleEventSource {
    init {
        BrowserLifecycleInterop.install()
    }

    override fun takeEvent(): String? = BrowserLifecycleInterop.takeEvent()
}

@JsModule("./lifecycle.mjs")
private external object BrowserLifecycleInterop {
    fun install()
    fun takeEvent(): String?
}
