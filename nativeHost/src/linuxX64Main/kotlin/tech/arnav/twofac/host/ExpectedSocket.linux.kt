package tech.arnav.twofac.host

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

@OptIn(ExperimentalForeignApi::class)
internal actual fun expectedSocketPath(): String? {
    val base = getenv("XDG_RUNTIME_DIR")?.toKString()?.takeIf(String::isNotBlank)
        ?: NativeHostPaths.dataDirectory().trimEnd('/') + "/run"
    return "${base.trimEnd('/')}/twofac/hub.sock"
}
