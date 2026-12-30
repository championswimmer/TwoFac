@file:OptIn(ExperimentalWasmJsInterop::class)

package tech.arnav.twofac.hub

import kotlinx.coroutines.await
import kotlin.js.Promise

/**
 * Browser-extension native messaging transport. This class intentionally does not retain request
 * payloads, Hub responses, OTPs, or vault credentials in Kotlin; the extension background owns the
 * single native port and its pairing credentials.
 */
internal class NativeBridge {
    val supported: Boolean
        get() = NativeBridgeInterop.isSupported()

    fun start(onEvent: (String) -> Unit) {
        NativeBridgeInterop.start(onEvent)
    }

    suspend fun request(json: String): String = runCatching {
        NativeBridgeInterop.request(json).await<NativeBridgeStringResult>().value ?: "DISCONNECTED"
    }.getOrElse { "DISCONNECTED" }

    suspend fun preference(key: String): String? = runCatching {
        NativeBridgeInterop.preference(key).await<NativeBridgeStringResult>().value
    }.getOrNull()

    suspend fun setPreference(key: String, value: String) {
        val result = NativeBridgeInterop.setPreference(key, value).await<NativeBridgeMutationResult>()
        check(result.success) { "Extension preference update failed" }
    }

    fun disconnect() {
        NativeBridgeInterop.disconnect()
    }
}

private external interface NativeBridgeStringResult : JsAny {
    val value: String?
}

private external interface NativeBridgeMutationResult : JsAny {
    val success: Boolean
}

@JsModule("./native-bridge.mjs")
private external object NativeBridgeInterop {
    fun isSupported(): Boolean
    fun start(onEvent: (String) -> Unit)
    fun request(json: String): Promise<NativeBridgeStringResult>
    fun preference(key: String): Promise<NativeBridgeStringResult>
    fun setPreference(key: String, value: String): Promise<NativeBridgeMutationResult>
    fun disconnect()
}
