package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.AppPresenceState
import com.nuvio.app.core.ui.LocalNuvioPlatformDensity
import com.nuvio.app.core.ui.PresenceSnapshot
import com.nuvio.app.features.player.desktop.AwtNativeViewResolver
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.DesktopPlayerPictureInPicture
import com.nuvio.app.features.player.desktop.NativePlayerController
import com.nuvio.app.features.player.desktop.NativePlayerHost
import com.nuvio.app.features.player.desktop.animejanai.ANIME_JANAI_CUSTOM_SLOT
import com.nuvio.app.features.player.desktop.animejanai.ANIME_JANAI_MAX_SLOT
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiAiEngine
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiConfigGenerator
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiDetector
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiOledSdrMode
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiRouteDecision
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiRuntimeInstaller
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiRuntimeProbe
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiSessionCoordinator
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiSettingsRepository
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiSettingsState
import com.nuvio.app.features.player.desktop.animejanai.DesktopVideoPipeline
import com.nuvio.app.features.player.desktop.desktopFullscreenChanges
import com.nuvio.app.features.audiosync.createDesktopAudioSyncFallback
import com.nuvio.app.features.autosync.AutoSyncMpvCoordinator
import com.nuvio.app.features.autosync.DesktopAutoSyncMpvPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

@Composable
actual fun PlatformPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    clearKeys: String?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    useYoutubeChunkedPlayback: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    initialPositionMs: Long?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    playbackEngine: com.nuvio.app.features.player.AndroidPlaybackEngine?,
    useNativeController: Boolean,
    playerControlsState: PlayerControlsState,
    onPlayerControlsAction: (PlayerControlsAction) -> Boolean,
    onPlayerControlsEvent: (String, Double) -> Boolean,
    onPlayerControlsScrubChange: (Long) -> Boolean,
    onPlayerControlsScrubFinished: (Long) -> Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
    sourceAvailable: Boolean,
) {
    if (DesktopHostOs.current == DesktopHostOs.MACOS ||
        DesktopHostOs.current == DesktopHostOs.WINDOWS ||
        DesktopHostOs.current == DesktopHostOs.LINUX
    ) {
        NativePlayerSurface(
            sourceUrl = sourceUrl,
            sourceAvailable = sourceAvailable,
            sourceHeaders = sourceHeaders,
            clearKeys = clearKeys,
            externalSubtitles = externalSubtitles,
            modifier = modifier,
            playWhenReady = playWhenReady,
            resizeMode = resizeMode,
            initialPositionMs = initialPositionMs ?: 0L,
            initialPositionRequestKey = initialPositionRequestKey,
            playerControlsState = playerControlsState,
            onPlayerControlsAction = onPlayerControlsAction,
            onPlayerControlsEvent = onPlayerControlsEvent,
            onPlayerControlsScrubChange = onPlayerControlsScrubChange,
            onPlayerControlsScrubFinished = onPlayerControlsScrubFinished,
            onInitialPositionHandled = onInitialPositionHandled,
            onControllerReady = onControllerReady,
            onSnapshot = onSnapshot,
            onError = onError,
        )
        return
    }

    DesktopStubPlayerSurface(
        modifier = modifier,
        initialPositionRequestKey = initialPositionRequestKey,
        onInitialPositionHandled = onInitialPositionHandled,
        onControllerReady = onControllerReady,
        onSnapshot = onSnapshot,
    )
}

@Composable
private fun NativePlayerSurface(
    sourceUrl: String,
    sourceAvailable: Boolean,
    sourceHeaders: Map<String, String>,
    clearKeys: String?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    modifier: Modifier,
    playWhenReady: Boolean,
    resizeMode: PlayerResizeMode,
    initialPositionMs: Long,
    initialPositionRequestKey: String?,
    playerControlsState: PlayerControlsState,
    onPlayerControlsAction: (PlayerControlsAction) -> Boolean,
    onPlayerControlsEvent: (String, Double) -> Boolean,
    onPlayerControlsScrubChange: (Long) -> Boolean,
    onPlayerControlsScrubFinished: (Long) -> Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    val platformDensity = LocalNuvioPlatformDensity.current
    val host = remember { NativePlayerHost() }
    val controller = remember(host) { NativePlayerController(host) }
    val hostFirstPaintComplete = remember { mutableStateOf(false) }
    val hostFirstFullSizePaintComplete = remember { mutableStateOf(false) }
    val playbackHeaders = remember(sourceHeaders) { sanitizePlaybackHeaders(sourceHeaders) }
    val latestExternalSubtitles = rememberUpdatedState(externalSubtitles)
    val autoSyncScope = rememberCoroutineScope()
    val autoSyncCoordinator = remember(sourceUrl, playbackHeaders, autoSyncScope) {
        val subtitleHeaders: (String) -> Map<String, String> = { subtitleUrl ->
            latestExternalSubtitles.value
                .firstOrNull { it.url == subtitleUrl }
                ?.headers
                .orEmpty()
        }
        AutoSyncMpvCoordinator(
            scope = autoSyncScope,
            sourceUrl = sourceUrl,
            sourceHeaders = playbackHeaders,
            getSubtitleHeaders = subtitleHeaders,
            getPreferredLanguage = { PlayerSettingsRepository.uiState.value.preferredSubtitleLanguage },
            platform = DesktopAutoSyncMpvPlatform,
            audioFallbackFactory = {
                createDesktopAudioSyncFallback(
                    scope = autoSyncScope,
                    controller = controller,
                    sourceUrl = sourceUrl,
                    sourceHeaders = playbackHeaders,
                    getSubtitleHeaders = subtitleHeaders,
                )
            },
        )
    }
    DisposableEffect(autoSyncCoordinator) {
        onDispose { autoSyncCoordinator.dispose() }
    }
    val readyController = remember(controller, autoSyncCoordinator) {
        // setSubtitleUri replaces the external subtitles, so the retimed copy takes the original's place.
        autoSyncCoordinator.wrap(controller) { _, path -> controller.setSubtitleUri(path) }
    }
    val latestControlsState = rememberUpdatedState(playerControlsState)
    val latestOnPlayerControlsAction = rememberUpdatedState(onPlayerControlsAction)
    val latestOnPlayerControlsEvent = rememberUpdatedState(onPlayerControlsEvent)
    val latestOnPlayerControlsScrubChange = rememberUpdatedState(onPlayerControlsScrubChange)
    val latestOnPlayerControlsScrubFinished = rememberUpdatedState(onPlayerControlsScrubFinished)
    val latestOnInitialPositionHandled = rememberUpdatedState(onInitialPositionHandled)
    val latestOnError = rememberUpdatedState(onError)
    val playerSettings by PlayerSettingsRepository.uiState.collectAsState()
    val decoderPriority = playerSettings.decoderPriority
    val nvidiaRtxSuperResolutionEnabled = playerSettings.nvidiaRtxSuperResolutionEnabled
    val nvidiaRtxHdrEnabled = playerSettings.nvidiaRtxHdrEnabled

    val desktopAnimeContext = LocalDesktopAnimeContext.current
    val latestDesktopAnimeContext = rememberUpdatedState(desktopAnimeContext)
    val animeSettings by AnimeJaNaiSettingsRepository.state.collectAsState()
    val latestAnimeSettings = rememberUpdatedState(animeSettings)
    val runtimeStatus = remember { mutableStateOf(AnimeJaNaiRuntimeProbe.probe()) }
    val lastAppliedAnimeSettings = remember { mutableStateOf<AnimeJaNaiSettingsState?>(null) }
    val manualPipelineOverride = remember(sourceUrl, playbackHeaders, clearKeys) {
        mutableStateOf<DesktopVideoPipeline?>(null)
    }
    val lockedRouteDecision = remember(sourceUrl, playbackHeaders, clearKeys) {
        mutableStateOf<AnimeJaNaiRouteDecision?>(null)
    }
    val pipelineSwitchGeneration = remember(sourceUrl, playbackHeaders, clearKeys) {
        mutableStateOf(0)
    }
    val pipelineSwitchResumePositionMs = remember(sourceUrl, playbackHeaders, clearKeys) {
        mutableStateOf<Long?>(null)
    }
    val pipelineSwitchPlayWhenReady = remember(sourceUrl, playbackHeaders, clearKeys) {
        mutableStateOf<Boolean?>(null)
    }
    val requestMidPlaybackPipelineSwitch: (DesktopVideoPipeline) -> Unit = { target ->
        if (lockedRouteDecision.value?.pipeline != target) {
            latestDesktopAnimeContext.value?.onRequestStatePreservingReload?.invoke {}
            val captured = controller.prepareForMidPlaybackPipelineSwitch()
            pipelineSwitchResumePositionMs.value = captured.positionMs.takeIf { it > 0L }
            pipelineSwitchPlayWhenReady.value = !captured.paused
            manualPipelineOverride.value = target
            lockedRouteDecision.value = AnimeJaNaiRouteDecision(target, "Manual session switch")
            pipelineSwitchGeneration.value += 1
        }
    }

    SideEffect {
        onControllerReady(readyController)
    }

    DisposableEffect(host) {
        DesktopPlayerPictureInPicture.setHost(host)
        DesktopPlayerPictureInPicture.setController(controller)
        host.onDisplayableChanged = { displayable ->
            if (!displayable) {
                hostFirstPaintComplete.value = false
                hostFirstFullSizePaintComplete.value = false
            }
        }
        host.onFirstPaint = {
            hostFirstPaintComplete.value = true
        }
        host.onFirstFullSizePaint = {
            hostFirstFullSizePaintComplete.value = true
        }
        onDispose {
            DesktopPlayerPictureInPicture.release()
            host.onDisplayableChanged = null
            host.onFirstPaint = null
            host.onFirstFullSizePaint = null
        }
    }

    LaunchedEffect(controller) {
        controller.setControlCallbacks(
            onAction = { action -> latestOnPlayerControlsAction.value(action) },
            onEvent = { type, value -> latestOnPlayerControlsEvent.value(type, value) },
            onScrubChange = { positionMs -> latestOnPlayerControlsScrubChange.value(positionMs) },
            onScrubFinished = { positionMs -> latestOnPlayerControlsScrubFinished.value(positionMs) },
        )
        controller.setStringEventCallback { type, payload ->
            AnimeJaNaiSessionCoordinator.handleNativeStringEvent(
                type = type,
                payload = payload,
                controller = controller,
                runtimeStatus = runtimeStatus.value,
                context = latestDesktopAnimeContext.value,
                onRequestPipelineSwitch = requestMidPlaybackPipelineSwitch,
                onRuntimeInstalled = {
                    val hostHwnd = runCatching { AwtNativeViewResolver.resolveNativeViewPointer(host) }.getOrDefault(0L)
                    runtimeStatus.value = AnimeJaNaiRuntimeProbe.probe(hostHwnd)
                },
            )
            lastAppliedAnimeSettings.value = AnimeJaNaiSettingsRepository.state.value
        }
    }

    DisposableEffect(controller, sourceAvailable, sourceUrl, playbackHeaders, clearKeys) {
        onDispose { controller.dispose() }
    }

    // The controls overlay owns the player shortcuts. After alt-tab, desktop
    // window focus can return to the AWT/Compose host instead of the embedded
    // WebView, so explicitly hand keyboard focus back to the native controls
    // whenever the player window becomes active again.
    DisposableEffect(controller, hostFirstFullSizePaintComplete.value) {
        val uninstall = if (hostFirstFullSizePaintComplete.value) {
            controller.installWindowFocusForwarding()
        } else {
            null
        }
        onDispose { uninstall?.invoke() }
    }

    LaunchedEffect(
        controller,
        sourceAvailable,
        sourceUrl,
        playbackHeaders,
        clearKeys,
        decoderPriority,
        nvidiaRtxSuperResolutionEnabled,
        nvidiaRtxHdrEnabled,
        hostFirstFullSizePaintComplete.value,
        initialPositionMs,
        initialPositionRequestKey,
        pipelineSwitchGeneration.value,
    ) {
        if (!sourceAvailable || !hostFirstFullSizePaintComplete.value) {
            return@LaunchedEffect
        }
        delay(16L)

        if (DesktopHostOs.current == DesktopHostOs.WINDOWS) {
            val hostHwnd = runCatching { AwtNativeViewResolver.resolveNativeViewPointer(host) }.getOrDefault(0L)
            if (hostHwnd != 0L) {
                runtimeStatus.value = AnimeJaNaiRuntimeProbe.probe(hostHwnd)
            }
        }
        val currentRuntime = runtimeStatus.value

        // Single locked initial routing decision before first attach (at most 250ms wait on cache miss for tt... IDs).
        var decision = lockedRouteDecision.value
        if (decision == null && DesktopHostOs.current == DesktopHostOs.WINDOWS) {
            val smokePipelineEnv = System.getenv("NUVIO_ANIME_SMOKE_PIPELINE")?.takeIf(String::isNotBlank)
            if (smokePipelineEnv != null) {
                decision = AnimeJaNaiRouteDecision(
                    pipeline = DesktopVideoPipeline.fromWire(smokePipelineEnv),
                    reason = "Smoke override",
                )
            } else {
                val initialCtx = latestDesktopAnimeContext.value
                val needsShortMetaWait = initialCtx != null &&
                    initialCtx.genres.isEmpty() &&
                    (initialCtx.parentMetaId?.startsWith("tt", ignoreCase = true) == true ||
                        initialCtx.videoId?.startsWith("tt", ignoreCase = true) == true)
                if (needsShortMetaWait) {
                    val waitEnd = System.currentTimeMillis() + 250L
                    while (System.currentTimeMillis() < waitEnd &&
                        latestDesktopAnimeContext.value?.genres.orEmpty().isEmpty()
                    ) {
                        delay(25L)
                    }
                }
                decision = AnimeJaNaiDetector.resolvePipeline(
                    settings = latestAnimeSettings.value,
                    runtimeReady = currentRuntime.ready,
                    context = latestDesktopAnimeContext.value,
                    manualSessionOverride = manualPipelineOverride.value,
                )
            }
            lockedRouteDecision.value = decision
        }
        val activeDecision = decision ?: AnimeJaNaiRouteDecision(DesktopVideoPipeline.STANDARD_RTX, "Non-Windows desktop")

        val sessionConfigJson = if (DesktopHostOs.current == DesktopHostOs.WINDOWS) {
            val baseSettings = latestAnimeSettings.value
            val smokeSlot = System.getenv("NUVIO_ANIME_SMOKE_SLOT")?.toIntOrNull()?.coerceIn(0, ANIME_JANAI_MAX_SLOT)
            val smokeOledMode = System.getenv("NUVIO_ANIME_SMOKE_OLED_MODE")?.takeIf(String::isNotBlank)
            val smokeHud = System.getenv("NUVIO_ANIME_SMOKE_HUD")?.toBooleanStrictOrNull()
            val effectiveSettings = baseSettings.copy(
                defaultSlot = smokeSlot ?: baseSettings.resolvedSlot(),
                oledSdrMode = smokeOledMode?.let(AnimeJaNaiOledSdrMode::fromWire) ?: baseSettings.oledSdrMode,
                statsHudVisible = smokeHud ?: baseSettings.statsHudVisible,
            )
            if (activeDecision.pipeline == DesktopVideoPipeline.ANIME_JANAI && currentRuntime.ready) {
                withContext(Dispatchers.IO) {
                    AnimeJaNaiConfigGenerator.writeConfig(effectiveSettings, currentRuntime)
                }
            }
            val stateJson = AnimeJaNaiSessionCoordinator.buildWebStateJson(
                settings = effectiveSettings,
                runtimeStatus = currentRuntime,
                decision = activeDecision,
                context = latestDesktopAnimeContext.value,
            )
            controller.pushAnimeJaNaiStateToWeb(stateJson)
            lastAppliedAnimeSettings.value = baseSettings
            currentRuntime.toSessionConfig(
                pipeline = activeDecision.pipeline,
                settings = effectiveSettings,
                slotOverride = smokeSlot,
            ).toJson()
        } else {
            null
        }

        val effectivePositionMs = pipelineSwitchResumePositionMs.value ?: initialPositionMs
        val effectivePlayWhenReady = pipelineSwitchPlayWhenReady.value ?: playWhenReady
        pipelineSwitchResumePositionMs.value = null
        pipelineSwitchPlayWhenReady.value = null

        controller.attach(
            sourceUrl = sourceUrl,
            sourceHeaders = playbackHeaders,
            lavfOptions = clearKeys?.let(::clearKeyLavfOptions).orEmpty(),
            playWhenReady = effectivePlayWhenReady,
            initialPositionMs = effectivePositionMs,
            decoderPriority = decoderPriority,
            nvidiaRtxSuperResolutionEnabled = nvidiaRtxSuperResolutionEnabled,
            nvidiaRtxHdrEnabled = nvidiaRtxHdrEnabled,
            desktopVideoSessionConfigJson = sessionConfigJson,
            onError = { message -> latestOnError.value(message) },
        )
        initialPositionRequestKey?.let { key ->
            latestOnInitialPositionHandled.value(key, effectivePositionMs > 0L)
        }
        onControllerReady(readyController)
    }

    val animeInstallState by AnimeJaNaiRuntimeInstaller.state.collectAsState()

    LaunchedEffect(
        controller,
        animeSettings,
        lockedRouteDecision.value,
        desktopAnimeContext?.seriesKey,
        runtimeStatus.value,
        animeInstallState,
    ) {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return@LaunchedEffect
        val activeDecision = lockedRouteDecision.value ?: return@LaunchedEffect
        val currentRuntime = runtimeStatus.value
        val stateJson = AnimeJaNaiSessionCoordinator.buildWebStateJson(
            settings = animeSettings,
            runtimeStatus = currentRuntime,
            decision = activeDecision,
            context = desktopAnimeContext,
            installState = animeInstallState,
        )
        controller.pushAnimeJaNaiStateToWeb(stateJson)
        val prevApplied = lastAppliedAnimeSettings.value
        if (activeDecision.pipeline == DesktopVideoPipeline.ANIME_JANAI &&
            prevApplied != null &&
            prevApplied != animeSettings
        ) {
            lastAppliedAnimeSettings.value = animeSettings
            AnimeJaNaiSessionCoordinator.applyVisualOptionsToController(
                controller = controller,
                s = animeSettings,
                clearPureReference = false,
            )
            val customSlotChanged = animeSettings.aiEngine == AnimeJaNaiAiEngine.CUSTOM && (
                prevApplied.customModel != animeSettings.customModel ||
                    prevApplied.customTemporalFix != animeSettings.customTemporalFix ||
                    prevApplied.customRifeFactor != animeSettings.customRifeFactor ||
                    prevApplied.sdTwoStageUpscale != animeSettings.sdTwoStageUpscale
                )
            if (customSlotChanged) {
                withContext(Dispatchers.IO) {
                    AnimeJaNaiConfigGenerator.writeConfig(animeSettings, currentRuntime)
                }
                controller.rebuildAnimeJaNaiFilter(ANIME_JANAI_CUSTOM_SLOT)
            } else if (prevApplied.resolvedSlot() != animeSettings.resolvedSlot()) {
                controller.switchAnimeJaNaiSlot(animeSettings.resolvedSlot(), allowHdrOverride = false)
            }
        }
    }

    LaunchedEffect(controller, sourceAvailable, playWhenReady) {
        if (!sourceAvailable) return@LaunchedEffect
        if (playWhenReady) {
            controller.play()
        } else {
            controller.pause()
        }
    }

    LaunchedEffect(controller, resizeMode) {
        controller.setResizeMode(resizeMode)
    }

    LaunchedEffect(controller, playerControlsState) {
        controller.updateControls(playerControlsState)
        DesktopPlayerPictureInPicture.setWindowTitle(playerControlsState.pipWindowTitle)
    }

    LaunchedEffect(controller) {
        DesktopPlayerPictureInPicture.changes.drop(1).collect {
            controller.updateControls(latestControlsState.value)
        }
    }

    val mprisPlayer = remember(controller) {
        if (DesktopHostOs.current == DesktopHostOs.LINUX) {
            LinuxMprisPlayer(onCommand = { command ->
                controller.dispatchMediaPlayback(
                    when (command) {
                        LinuxMediaCommand.Play -> true
                        LinuxMediaCommand.Pause, LinuxMediaCommand.Stop -> false
                        LinuxMediaCommand.PlayPause -> null
                    },
                )
            })
        } else {
            null
        }
    }

    DisposableEffect(mprisPlayer) {
        mprisPlayer?.start()
        onDispose { mprisPlayer?.close() }
    }

    LaunchedEffect(controller) {
        AppPresenceState.current.collect { snapshot ->
            val player = snapshot as? PresenceSnapshot.Player
            controller.setNowPlayingMetadata(player?.title, player?.episodeLabel, player?.posterUrl)
            mprisPlayer?.setMetadata(player?.title, player?.episodeLabel, player?.posterUrl)
        }
    }

    LaunchedEffect(controller) {
        desktopFullscreenChanges.drop(1).collect {
            controller.onDesktopFullscreenChanged()
        }
    }

    LaunchedEffect(controller) {
        while (true) {
            if (!controller.isReleasing && !controller.isSwitchingPipeline) {
                val (snapshot, paused) = withContext(Dispatchers.IO) {
                    controller.snapshot() to controller.isPausedForMediaControls()
                }
                if (!controller.isSwitchingPipeline) {
                    onSnapshot(snapshot)
                    mprisPlayer?.setPlaying(!paused)
                }
            }
            delay(250L)
        }
    }

    val pipChanges by DesktopPlayerPictureInPicture.changes.collectAsState()
    val isInPip = pipChanges >= 0 && DesktopPlayerPictureInPicture.isEnabled

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        // SwingPanel keeps the stable AWT host. PiP moves only the native player
        // surface to the independent window, so Compose never loses its host peer.
        CompositionLocalProvider(LocalDensity provides platformDensity) {
            SwingPanel(
                factory = { host },
                modifier = if (isInPip) {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .requiredSize(1.dp)
                } else if (hostFirstPaintComplete.value) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .requiredSize(1.dp)
                },
                background = Color.Black,
            )
        }

        // Placeholder overlay shown when video has moved to PiP window
        if (isInPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = playerControlsState.pipPlaceholderTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { DesktopPlayerPictureInPicture.clear() },
                    ) {
                        Text(playerControlsState.pipRestoreLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopStubPlayerSurface(
    modifier: Modifier,
    initialPositionRequestKey: String?,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
) {
    val controller = remember { DesktopStubPlayerController() }

    LaunchedEffect(controller) {
        onControllerReady(controller)
        onSnapshot(PlayerPlaybackSnapshot(isLoading = false))
    }

    LaunchedEffect(initialPositionRequestKey) {
        initialPositionRequestKey?.let { key -> onInitialPositionHandled(key, false) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Desktop in-app playback is not available yet.",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private class DesktopStubPlayerController : PlayerEngineController {
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun seekBy(offsetMs: Long) = Unit
    override fun retry() = Unit
    override fun setPlaybackSpeed(speed: Float) = Unit
    override fun getAudioTracks(): List<AudioTrack> = emptyList()
    override fun getSubtitleTracks(): List<SubtitleTrack> = emptyList()
    override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
    override fun selectAudioTrack(index: Int) = Unit
    override fun selectSubtitleTrack(index: Int) = Unit
    override fun setSubtitleUri(url: String) = Unit
    override fun clearExternalSubtitle() = Unit
    override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
}
