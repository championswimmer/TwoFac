package tech.arnav.twofac

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import tech.arnav.twofac.di.desktopBackupModule
import tech.arnav.twofac.di.desktopHubModule
import tech.arnav.twofac.di.desktopOnboardingModule
import tech.arnav.twofac.di.desktopQrModule
import tech.arnav.twofac.di.desktopSessionModule
import tech.arnav.twofac.di.desktopSettingsModule
import tech.arnav.twofac.hub.DesktopHubClientAuthorizer
import tech.arnav.twofac.hub.DesktopHubPaths
import tech.arnav.twofac.hub.DesktopHubServer
import tech.arnav.twofac.hub.DesktopHubSingleInstance
import tech.arnav.twofac.hub.DesktopHubUiEvents
import tech.arnav.twofac.hub.DesktopPairingApprovalDialog
import tech.arnav.twofac.hub.DesktopPairingApprovalRequest
import tech.arnav.twofac.hub.HubAlreadyRunningException
import tech.arnav.twofac.session.VaultLifecycleController
import tech.arnav.twofac.session.VaultUnlockCoordinator
import tech.arnav.twofac.settings.DesktopSettingsManager
import tech.arnav.twofac.tray.LinuxNativeTray
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.desktop_tray_open
import twofac.composeapp.generated.resources.desktop_tray_popup_title
import twofac.composeapp.generated.resources.desktop_tray_quick_view
import twofac.composeapp.generated.resources.desktop_tray_quit
import twofac.composeapp.generated.resources.desktop_tray_tooltip
import twofac.composeapp.generated.resources.desktop_window_title
import twofac.composeapp.generated.resources.tray_lock_color
import twofac.composeapp.generated.resources.tray_lock_monochrome_light
import twofac.composeapp.generated.resources.twofac_icon

private val osName = System.getProperty("os.name").lowercase()
private val isMac = osName.contains("mac")
private val isLinux = osName.contains("linux") || osName.contains("nix")

fun main(args: Array<String>) = runBlocking {
    val backgroundRequested = "--background" in args
    val endpoint = DesktopHubPaths.forCurrentOs()
    if (DesktopHubSingleInstance.requestFocus(endpoint)) return@runBlocking

    // macOS tray images are template images; the system dims them for inactive displays.
    System.setProperty("apple.awt.enableTemplateImages", "true")

    val koinApp = initKoin {
        modules(
            desktopBackupModule,
            desktopQrModule,
            desktopSettingsModule,
            desktopOnboardingModule,
            desktopSessionModule,
            desktopHubModule,
        )
    }
    val settingsManager = koinApp.koin.get<DesktopSettingsManager>()
    settingsManager.synchronizeBrowserIntegrationRegistration()
    val vaultLifecycle = VaultLifecycleController(koinApp.koin.get<VaultUnlockCoordinator>())
    vaultLifecycle.onApplicationStart()
    val hubServer = koinApp.koin.get<DesktopHubServer>()
    try {
        hubServer.start()
    } catch (_: HubAlreadyRunningException) {
        // Cover a race between the preflight handoff and binding the endpoint.
        if (DesktopHubSingleInstance.requestFocus(endpoint)) {
            koinApp.close()
            return@runBlocking
        }
        throw IllegalStateException("TwoFac Desktop Hub is already running")
    }
    val hubUiEvents = koinApp.koin.get<DesktopHubUiEvents>()
    val hubClientAuthorizer = koinApp.koin.get<DesktopHubClientAuthorizer>()
    val initialTrayEnabled = try {
        settingsManager.isTrayIconEnabled()
    } catch (e: Exception) {
        println("Failed to fetch initial tray icon setting: ${e.message}")
        false
    }

    try {
        application {
            val isTrayEnabled by settingsManager.isTrayIconEnabledFlow.collectAsState(initial = initialTrayEnabled)
            var isMainWindowOpen by remember {
                mutableStateOf(!backgroundRequested || !initialTrayEnabled)
            }
            var isTrayPopupVisible by remember { mutableStateOf(false) }
            var mainWindow by remember { mutableStateOf<java.awt.Window?>(null) }
            var pairingRequests by remember { mutableStateOf(emptyList<DesktopPairingApprovalRequest>()) }

            LaunchedEffect(hubClientAuthorizer) {
                hubClientAuthorizer.pairingRequests.collect { request ->
                    pairingRequests = pairingRequests + request
                }
            }

            LaunchedEffect(hubUiEvents) {
                hubUiEvents.focus.collect {
                    isTrayPopupVisible = false
                    isMainWindowOpen = true
                    mainWindow?.let { window ->
                        window.toFront()
                        window.requestFocus()
                    }
                }
            }

            val windowTitle = stringResource(Res.string.desktop_window_title)
            val trayTooltip = stringResource(Res.string.desktop_tray_tooltip)
            val trayOpenText = stringResource(Res.string.desktop_tray_open)
            val trayQuickViewText = stringResource(Res.string.desktop_tray_quick_view)
            val trayQuitText = stringResource(Res.string.desktop_tray_quit)
            val trayPopupTitle = stringResource(Res.string.desktop_tray_popup_title)

            val trayWindowState = rememberWindowState(width = 360.dp, height = 500.dp)

            pairingRequests.firstOrNull()?.let { request ->
                DesktopPairingApprovalDialog(request) {
                    pairingRequests = pairingRequests.filterNot { it === request }
                }
            }

            if (isMainWindowOpen) {
                Window(
                    onCloseRequest = {
                        isMainWindowOpen = false
                        if (!isTrayEnabled) exitApplication()
                    },
                    title = windowTitle,
                    icon = painterResource(Res.drawable.twofac_icon),
                ) {
                    val window = this.window
                    DisposableEffect(window) {
                        mainWindow = window
                        val listener = object : java.awt.event.WindowFocusListener {
                            override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                                vaultLifecycle.onApplicationForeground()
                            }

                            override fun windowLostFocus(e: java.awt.event.WindowEvent?) = Unit
                        }
                        window.addWindowFocusListener(listener)
                        onDispose {
                            window.removeWindowFocusListener(listener)
                            if (mainWindow === window) mainWindow = null
                        }
                    }
                    App(onQuit = { exitApplication() })
                }
            } else if (!isTrayEnabled && !backgroundRequested) {
                exitApplication()
            }

            if (isTrayEnabled) {
                if (isLinux) {
                    DisposableEffect(Unit) {
                        LinuxNativeTray.show(
                            lightIconPath = "tray_lock_linux_light.png",
                            darkIconPath = "tray_lock_linux_dark.png",
                            tooltip = trayTooltip,
                            quickViewLabel = trayQuickViewText,
                            openLabel = trayOpenText,
                            quitLabel = trayQuitText,
                            onQuickView = {
                                if (!isTrayPopupVisible) {
                                    vaultLifecycle.onVaultReopened()
                                    trayWindowState.position = TrayPositionCalculator.calculatePopupPosition(trayWindowState.size)
                                }
                                isTrayPopupVisible = !isTrayPopupVisible
                            },
                            onOpen = {
                                vaultLifecycle.onVaultReopened()
                                isMainWindowOpen = true
                            },
                            onQuit = ::exitApplication,
                        )
                        onDispose { LinuxNativeTray.shutdown() }
                    }
                } else {
                    val trayIconPainter = when {
                        isMac -> painterResource(Res.drawable.tray_lock_monochrome_light)
                        else -> painterResource(Res.drawable.tray_lock_color)
                    }
                    Tray(
                        icon = trayIconPainter,
                        tooltip = trayTooltip,
                        onAction = {
                            if (!isTrayPopupVisible) {
                                vaultLifecycle.onVaultReopened()
                                trayWindowState.position = TrayPositionCalculator.calculatePopupPosition(trayWindowState.size)
                            }
                            isTrayPopupVisible = !isTrayPopupVisible
                        },
                        menu = {
                            Item(
                                text = trayOpenText,
                                onClick = {
                                    vaultLifecycle.onVaultReopened()
                                    isMainWindowOpen = true
                                    isTrayPopupVisible = false
                                },
                            )
                            Item(text = trayQuitText, onClick = ::exitApplication)
                        },
                    )
                }

                Window(
                    onCloseRequest = { isTrayPopupVisible = false },
                    state = trayWindowState,
                    visible = isTrayPopupVisible,
                    undecorated = true,
                    transparent = true,
                    resizable = false,
                    alwaysOnTop = true,
                    title = trayPopupTitle,
                ) {
                    val window = this.window
                    DisposableEffect(window) {
                        val listener = object : java.awt.event.WindowFocusListener {
                            override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                                vaultLifecycle.onApplicationForeground()
                            }

                            override fun windowLostFocus(e: java.awt.event.WindowEvent?) {
                                isTrayPopupVisible = false
                            }
                        }
                        window.addWindowFocusListener(listener)
                        onDispose { window.removeWindowFocusListener(listener) }
                    }
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background,
                        shadowElevation = 8.dp,
                    ) {
                        App(onQuit = { exitApplication() })
                    }
                }
            }
        }
    } finally {
        hubServer.close()
        koinApp.close()
    }
}
