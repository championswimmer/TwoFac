package tech.arnav.twofac.host

internal actual fun expectedSocketPath(): String? =
    "${NativeHostPaths.dataDirectory().trimEnd('/')}/run/twofac/hub.sock"
