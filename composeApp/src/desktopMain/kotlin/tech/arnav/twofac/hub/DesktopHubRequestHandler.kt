package tech.arnav.twofac.hub

import tech.arnav.twofac.lib.hub.HubRequest
import tech.arnav.twofac.lib.hub.HubResponse

fun interface DesktopHubRequestHandler {
    suspend fun handle(request: HubRequest): HubResponse
}
