package com.nuvio.app

import com.nuvio.app.features.autosync.AutoSyncPreferencesDesktop
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.SwingWindow
import androidx.compose.ui.configureSwingGlobalsForCompose
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.deeplink.handleAppUrl
import com.nuvio.app.core.diagnostics.SentryInitializer
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.ProvideDesktopWindowInsets
import com.nuvio.app.core.ui.platformTouchScroll
import com.nuvio.app.features.discordrpc.DiscordPresenceManager
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.plugins.configureDesktopQuickJsLibrary
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerControlsState
import com.nuvio.app.features.player.desktop.DesktopAppFullscreenController
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.DesktopPlayerPictureInPicture
import com.nuvio.app.features.player.desktop.DesktopWindowGeometry
import com.nuvio.app.features.player.desktop.DesktopWindowModeStorage
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.nuvio.app.features.player.desktop.NativePlayerController
import com.nuvio.app.features.player.desktop.applyNativeDesktopWindowChrome
import com.nuvio.app.features.player.desktop.toggleDesktopAppFullscreen
import kotlinx.coroutines.delay
import com.nuvio.app.features.player.desktop.configureMacosWindowBeforePeer
import com.nuvio.app.features.player.desktop.installDesktopAppFullscreenShortcuts
import com.nuvio.app.features.player.desktop.macosTitleBarDoubleClick
import com.nuvio.app.features.player.desktop.MacosAppMenuBar
import com.nuvio.app.features.player.desktop.preloadNativePlayerBridgeAsync
import com.nuvio.app.features.player.desktop.registerDesktopAppFullscreenToggle
import com.nuvio.app.features.player.desktop.trackMaximizedBoundsForCurrentScreen
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.AppIconRepository
import com.nuvio.app.features.settings.applyDesktopRendererPreference
import com.nuvio.app.features.settings.transparentPreviewResource
import java.awt.Desktop
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import java.awt.Color as AwtColor
import javax.swing.JComponent

private val NuvioDesktopNativeBackground = AwtColor(0x0D, 0x0D, 0x0D)
private const val MacosDarkAquaAppearance = "NSAppearanceNameDarkAqua"

@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    // On Linux, initialize GTK BEFORE AWT/Compose/Skia to prevent GdkDisplayManager
    // type registration conflict (Skiko partially loads GDK without full GTK init).
    if (System.getProperty("os.name", "").lowercase().contains("linux")) {
        runCatching { NativePlayerBridge.initGtkEarly() }
    }
    applyDesktopRendererPreference()
    SentryInitializer.start()
    configureDesktopQuickJsLibrary()
    configureDesktopChrome()
    configureLinuxSwingGlobalsBeforeAwt()
    installDesktopOpenUriHandler()
    handleDesktopLaunchArgs(args)
    preloadNativePlayerBridgeAsync()
    // Load cached profile data synchronously so the profile color is available
    // on the very first Compose frame (matching Android's SharedPreferences behavior).
    ProfileRepository.loadCachedProfiles()
    AppIconRepository.ensureLoaded()
    AutoSyncPreferencesDesktop.initialize()
    DiscordPresenceManager.start()

    application {
        val appIconState by AppIconRepository.state.collectAsState()
        val smokePlayerUrl = (
            System.getProperty("nuvio.desktop.smokePlayerUrl")
                ?: System.getenv("NUVIO_DESKTOP_SMOKE_PLAYER_URL")
            )
            ?.takeIf { it.isNotBlank() }
        val wasFullscreenOnLastExit = remember { DesktopWindowModeStorage.loadWasFullscreen() }
        val wasMaximizedOnLastExit = remember { DesktopWindowModeStorage.loadWasMaximized() }
        val savedGeometry = remember { DesktopWindowModeStorage.loadWindowedGeometry() }
        val restoresMaximizedWindowPlacement = DesktopHostOs.current != DesktopHostOs.MACOS
        val initialPlacement = when {
            wasFullscreenOnLastExit && DesktopHostOs.current != DesktopHostOs.WINDOWS -> {
                WindowPlacement.Fullscreen
            }
            wasMaximizedOnLastExit == false && savedGeometry != null -> {
                WindowPlacement.Floating
            }
            restoresMaximizedWindowPlacement -> {
                WindowPlacement.Maximized
            }
            else -> WindowPlacement.Floating
        }
        val isStartingMaximizedOrFullscreen =
            initialPlacement == WindowPlacement.Maximized || initialPlacement == WindowPlacement.Fullscreen
        val maxScreenBounds = remember {
            runCatching {
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            }.getOrNull()
        }
        val initialWidth = when {
            isStartingMaximizedOrFullscreen && maxScreenBounds != null -> maxScreenBounds.width.dp
            savedGeometry != null -> savedGeometry.width.dp
            else -> 1280.dp
        }
        val initialHeight = when {
            isStartingMaximizedOrFullscreen && maxScreenBounds != null -> maxScreenBounds.height.dp
            savedGeometry != null -> savedGeometry.height.dp
            else -> 820.dp
        }
        val windowState = rememberWindowState(
            width = initialWidth,
            height = initialHeight,
            position = savedGeometry?.let { WindowPosition.Absolute(x = it.x.dp, y = it.y.dp) }
                ?: WindowPosition.PlatformDefault,
            // Windows fullscreen is emulated natively (see DesktopAppFullscreenController)
            // rather than driven by WindowPlacement, so it's restored separately below.
            placement = initialPlacement,
        )
        val fullscreenController = remember { DesktopAppFullscreenController() }
        val closeApplication = {
            P2pStreamingEngine.shutdown()
            DiscordPresenceManager.shutdown()
            SentryInitializer.close()
            exitApplication()
        }

        SwingWindow(
            onCloseRequest = closeApplication,
            title = if (smokePlayerUrl == null) {
                if (DesktopHostOs.current == DesktopHostOs.WINDOWS) "Nuvio Ultra" else "Nuvio"
            } else {
                "Nuvio Ultra Player Smoke"
            },
            state = windowState,
            icon = painterResource(appIconState.selected.transparentPreviewResource),
            init = ::configureMacosWindowBeforePeer,
        ) {
            MacosAppMenuBar(
                onCloseRequest = closeApplication,
                onMinimizeRequest = { windowState.isMinimized = true },
            )
            SideEffect {
                window.background = NuvioDesktopNativeBackground
                window.rootPane.background = NuvioDesktopNativeBackground
                window.contentPane.background = NuvioDesktopNativeBackground
                (window.contentPane as? JComponent)?.isOpaque = true
            }
            LaunchedEffect(window, appIconState.selected) {
                val backgroundSuffix = "-transparent"
                val iconPath = "icons/app-icon-${appIconState.selected.key}$backgroundSuffix.png"
                runCatching {
                    Thread.currentThread().contextClassLoader.getResourceAsStream(iconPath)?.use { stream ->
                        ImageIO.read(stream)
                    }
                }.getOrNull()?.let { image ->
                    window.iconImages = buildCrispWindowIcons(image)
                }
            }

            LaunchedEffect(window) {
                applyNativeDesktopWindowChrome(window)
                installLinuxExtendedMouseButtons()
                installWindowsTouchScroll()
                // Windows fullscreen is emulated natively and isn't reflected by
                // WindowPlacement, so it must be re-applied once the window peer exists.
                fullscreenController.applyRestoredFullscreenState(window, windowState, wasFullscreenOnLastExit)
            }
            LaunchedEffect(windowState) {
                // Covers OS-driven placement changes too (e.g. the native macOS
                // green-button fullscreen toggle), not just our own shortcuts.
                if (DesktopHostOs.current != DesktopHostOs.WINDOWS) {
                    snapshotFlow { windowState.placement }
                        .collect { placement ->
                            DesktopWindowModeStorage.saveWasFullscreen(placement == WindowPlacement.Fullscreen)
                        }
                }
            }
            LaunchedEffect(windowState) {
                // Only persist geometry while windowed: fullscreen/native-Windows-fullscreen
                // coordinates aren't a meaningful "windowed position" to restore later.
                snapshotFlow { Triple(windowState.placement, windowState.position, windowState.size) }
                    .collect { (placement, position, size) ->
                        val isFullscreen = fullscreenController.isFullscreen(window, windowState)
                        if (!isFullscreen && restoresMaximizedWindowPlacement) {
                            DesktopWindowModeStorage.saveWasMaximized(placement == WindowPlacement.Maximized)
                        }
                        val isWindowed = placement == WindowPlacement.Floating && !isFullscreen && !windowState.isMinimized
                        if (isWindowed && position.isSpecified) {
                            DesktopWindowModeStorage.saveWindowedGeometry(
                                DesktopWindowGeometry(
                                    x = position.x.value,
                                    y = position.y.value,
                                    width = size.width.value,
                                    height = size.height.value,
                                ),
                            )
                        }
                    }
            }
            DisposableEffect(window, windowState) {
                val unregisterFullscreenToggle = registerDesktopAppFullscreenToggle(
                    handler = { targetWindow ->
                        if (targetWindow == null || targetWindow === window) {
                            fullscreenController.toggle(window, windowState)
                            DesktopWindowModeStorage.saveWasFullscreen(
                                fullscreenController.isFullscreen(window, windowState),
                            )
                        }
                    },
                    isFullscreen = { targetWindow ->
                        (targetWindow == null || targetWindow === window) &&
                            fullscreenController.isFullscreen(window, windowState)
                    },
                )
                val uninstallFullscreenShortcuts = installDesktopAppFullscreenShortcuts(window)
                val untrackMaximizedBounds = window.trackMaximizedBoundsForCurrentScreen()
                onDispose {
                    fullscreenController.dispose(window)
                    uninstallFullscreenShortcuts()
                    untrackMaximizedBounds()
                    unregisterFullscreenToggle()
                }
            }

            if (smokePlayerUrl == null) {
                ClickableHandCursor(window)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .platformTouchScroll()
                        .macosTitleBarDoubleClick(window = window, windowState = windowState),
                ) {
                    ProvideDesktopWindowInsets(
                        isFullscreen = windowState.placement == WindowPlacement.Fullscreen,
                    ) {
                        MiddleClickAutoscroll { App() }
                    }
                }
            } else {
                // The player surface reads LocalNuvioPlatformDensity, which only
                // NuvioTheme provides — the bare smoke harness must supply it too.
                NuvioTheme {
                    val smokeControllerRef = remember { java.util.concurrent.atomic.AtomicReference<NativePlayerController?>(null) }
                    val smokeDiag = System.getenv("NUVIO_ANIME_SMOKE_DIAGNOSTICS") == "1"
                    val smokeSeconds = System.getenv("NUVIO_ANIME_SMOKE_SECONDS")?.toIntOrNull()
                    val smokePipTest = System.getenv("NUVIO_ANIME_SMOKE_PIP_TEST") == "1"
                    val smokeFullscreenTest = System.getenv("NUVIO_ANIME_SMOKE_FULLSCREEN_TEST") == "1"
                    val smokeSlotCycle = System.getenv("NUVIO_ANIME_SMOKE_SLOT_CYCLE")?.split(",")?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
                    val smokeShowHud = System.getenv("NUVIO_ANIME_SMOKE_SHOW_HUD") == "1"
                    val smokeShowControls = System.getenv("NUVIO_ANIME_SMOKE_SHOW_CONTROLS") == "1"
                    LaunchedEffect(smokePlayerUrl, smokeDiag, smokeSeconds) {
                        if (!smokeDiag && smokeSeconds == null) return@LaunchedEffect
                        val startMs = System.currentTimeMillis()
                        val totalMs = ((smokeSeconds ?: 8).coerceIn(3, 60)) * 1000L
                        var pipEntered = false
                        var pipExited = false
                        var fsEntered = false
                        var fsExited = false
                        var hudShown = false
                        var nextCycleIdx = 0
                        while (System.currentTimeMillis() - startMs < totalMs) {
                            delay(1000L)
                            val elapsed = (System.currentTimeMillis() - startMs) / 1000L
                            val ctrl = smokeControllerRef.get()
                            if (ctrl != null) {
                                if (smokeShowHud && !hudShown && elapsed >= 1L) {
                                    hudShown = true
                                    ctrl.setAnimeJaNaiStatsHudVisible(true)
                                }
                                if (smokeSlotCycle.isNotEmpty() && nextCycleIdx < smokeSlotCycle.size && elapsed >= 2L + nextCycleIdx * 2L) {
                                    val targetSlot = smokeSlotCycle[nextCycleIdx++]
                                    ctrl.switchAnimeJaNaiSlot(targetSlot, false)
                                    println("[SMOKE t=${elapsed}s] switched slot -> $targetSlot")
                                }
                                if (smokeFullscreenTest && !fsEntered && elapsed >= 2L) {
                                    fsEntered = true
                                    javax.swing.SwingUtilities.invokeLater { toggleDesktopAppFullscreen(window) }
                                    println("[SMOKE t=${elapsed}s] toggled borderless fullscreen ON")
                                }
                                if (smokeFullscreenTest && fsEntered && !fsExited && elapsed >= 4L) {
                                    fsExited = true
                                    javax.swing.SwingUtilities.invokeLater { toggleDesktopAppFullscreen(window) }
                                    println("[SMOKE t=${elapsed}s] toggled borderless fullscreen OFF")
                                }
                                if (smokePipTest && !pipEntered && elapsed >= 3L) {
                                    pipEntered = true
                                    DesktopPlayerPictureInPicture.toggle()
                                    println("[SMOKE t=${elapsed}s] entered PiP")
                                }
                                if (smokePipTest && pipEntered && !pipExited && elapsed >= 6L) {
                                    pipExited = true
                                    DesktopPlayerPictureInPicture.clear()
                                    println("[SMOKE t=${elapsed}s] exited PiP")
                                }
                                if (smokeDiag) {
                                    val props = listOf(
                                        "current-vo", "gpu-api", "hwdec-current",
                                        "video-params/w", "video-params/h", "video-params/gamma",
                                        "video-out-params/w", "video-out-params/h", "video-out-params/pixelformat",
                                        "video-target-params/gamma", "video-target-params/primaries",
                                        "estimated-vf-fps", "display-fps", "frame-drop-count", "vo-delayed-frame-count",
                                        "sub-ass-override", "glsl-shaders", "vf",
                                    ).joinToString(" | ") { k -> "$k=${ctrl.queryMpvStringProperty(k)}" }
                                    println("[SMOKE t=${elapsed}s pip=${DesktopPlayerPictureInPicture.isEnabled}] $props")
                                }
                            }
                        }
                        if (smokeSeconds != null) {
                            closeApplication()
                        }
                    }
                    PlatformPlayerSurface(
                        sourceUrl = smokePlayerUrl,
                        modifier = Modifier.fillMaxSize(),
                        playerControlsState = PlayerControlsState(
                            title = "Nuvio Ultra Verification",
                            showVideoSettings = true,
                            controlsVisible = smokeShowControls,
                        ),
                        onControllerReady = { wrapped ->
                            // Unwrap AutoSync wrapper if needed via DesktopPlayerPictureInPicture or direct type check.
                            if (wrapped is NativePlayerController) {
                                smokeControllerRef.set(wrapped)
                            } else {
                                runCatching {
                                    val field = wrapped.javaClass.getDeclaredField("base")
                                    field.isAccessible = true
                                    (field.get(wrapped) as? NativePlayerController)?.let(smokeControllerRef::set)
                                }
                            }
                        },
                        onSnapshot = {},
                        onError = { err -> if (err != null) println("[SMOKE ERROR] $err") },
                    )
                }
            }
        }
    }
}

private fun configureDesktopChrome() {
    if (System.getProperty("os.name").contains("mac", ignoreCase = true)) {
        System.setProperty("apple.awt.application.appearance", MacosDarkAquaAppearance)
        // AWT only installs a window's JMenuBar in the macOS screen menu bar when this is set
        // before AWT starts; otherwise it would be drawn inside our full-window-content window.
        System.setProperty("apple.laf.useScreenMenuBar", "true")
    }
}

// application {} applies Compose's Swing globals, which on Linux include Skiko's
// display-scale detection (it sets sun.java2d.uiScale). AWT reads that property
// once, when its graphics environment starts, and installDesktopOpenUriHandler()
// starts it before application {} runs, which left the UI at 1x on HiDPI Linux
// desktops (#514). Apply the globals before anything touches AWT.
@OptIn(ExperimentalComposeUiApi::class)
private fun configureLinuxSwingGlobalsBeforeAwt() {
    if (DesktopHostOs.current != DesktopHostOs.LINUX) return
    if (System.getProperty("compose.application.configure.swing.globals") != "true") return
    // Skiko's detection overwrites sun.java2d.uiScale, so keep an explicitly
    // set scale (the documented #514 workaround) working by skipping it.
    configureSwingGlobalsForCompose(
        useAutoDpiOnLinux = System.getProperty("sun.java2d.uiScale") == null &&
            System.getProperty("skiko.linux.autodpi", "true") == "true",
    )
}

private fun installDesktopOpenUriHandler() {
    if (!Desktop.isDesktopSupported()) return
    val desktop = runCatching { Desktop.getDesktop() }.getOrNull() ?: return
    if (!desktop.isSupported(Desktop.Action.APP_OPEN_URI)) return

    runCatching {
        desktop.setOpenURIHandler { event ->
            event.uri
                ?.toString()
                ?.trim()
                ?.takeIf(::isDesktopAppUrl)
                ?.let(::handleAppUrl)
        }
    }
}

private fun handleDesktopLaunchArgs(args: Array<String>) {
    args.asSequence()
        .map(String::trim)
        .filter(::isDesktopAppUrl)
        .forEach(::handleAppUrl)
}

private fun isDesktopAppUrl(value: String): Boolean =
    value.startsWith("nuvio://", ignoreCase = true) ||
        value.startsWith("stremio://", ignoreCase = true)

private fun buildCrispWindowIcons(source: BufferedImage): List<BufferedImage> {
    val sizes = intArrayOf(16, 20, 24, 32, 48, 64, 128, 256)
    return sizes.map { target ->
        if (source.width == target && source.height == target) {
            source
        } else {
            var current = source
            var w = source.width
            var h = source.height
            while (w / 2 >= target && h / 2 >= target) {
                w = maxOf(target, w / 2)
                h = maxOf(target, h / 2)
                val step = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
                step.createGraphics().apply {
                    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                    setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    drawImage(current, 0, 0, w, h, null)
                    dispose()
                }
                current = step
            }
            if (w == target && h == target) {
                current
            } else {
                BufferedImage(target, target, BufferedImage.TYPE_INT_ARGB).also { scaled ->
                    scaled.createGraphics().apply {
                        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                        setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                        drawImage(current, 0, 0, target, target, null)
                        dispose()
                    }
                }
            }
        }
    }
}
