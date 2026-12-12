package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.features.player.DesktopAnimePlaybackContext
import com.nuvio.app.features.player.desktop.NativePlayerController
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
internal data class AnimeJaNaiWebPresetDto(
    val slot: Int,
    val name: String,
    val summary: String,
)

@Serializable
internal data class AnimeJaNaiWebLookPresetDto(
    val key: String,
    val shortcutNumber: Int,
    val name: String,
    val badge: String,
    val summary: String,
    val tooltip: String,
    val aiEngine: String,
    val shaderStyle: String,
    val colorLook: String,
)

@Serializable
internal data class AnimeJaNaiWebStateDto(
    val runtimeReady: Boolean,
    val fullDeepRemaster: Boolean,
    val missingItems: List<String>,
    val installPhase: String = "idle",
    val installMessage: String = "",
    val installProgress: Int = 0,
    val installError: String = "",
    val activePipeline: String,
    val routeReason: String,
    val routingMode: String,
    val seriesKey: String,
    val seriesOverride: String,
    val preferredGpu: String,
    val isNvidiaGpu: Boolean = true,
    val supportsNativeFp8: Boolean = false,
    val displayRefreshHz: Int,
    val defaultSlot: Int,
    val activeLookKey: String,
    val aiEngine: String,
    val motionMode: String,
    val shaderStyle: String,
    val colorLook: String,
    val chromaCleanupEnabled: Boolean,
    val debandEnabled: Boolean,
    val staticGrainEnabled: Boolean,
    val oledSdrMode: String,
    val oledTargetPeakNits: Int,
    val hdrExpansionToneMapper: String,
    val preserveAssTypesetting: Boolean,
    val pipAutoBypass: Boolean,
    val statsHudVisible: Boolean,
    val customModel: String,
    val customTemporalFix: String,
    val customRifeFactor: String,
    val customRifeSceneThreshold: Double,
    val sdTwoStageUpscale: Boolean,
    val presets: List<AnimeJaNaiWebPresetDto>,
    val lookPresets: List<AnimeJaNaiWebLookPresetDto>,
)

internal object AnimeJaNaiSessionCoordinator {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun buildWebStateJson(
        settings: AnimeJaNaiSettingsState,
        runtimeStatus: AnimeJaNaiRuntimeStatus,
        decision: AnimeJaNaiRouteDecision,
        context: DesktopAnimePlaybackContext?,
        installState: AnimeJaNaiInstallState = AnimeJaNaiRuntimeInstaller.state.value,
    ): String {
        val seriesKey = context?.seriesKey.orEmpty()
        val seriesOverride = if (seriesKey.isNotEmpty()) {
            settings.perSeriesOverrides[seriesKey]?.wireValue.orEmpty()
        } else {
            ""
        }
        val dto = AnimeJaNaiWebStateDto(
            runtimeReady = runtimeStatus.ready,
            fullDeepRemaster = runtimeStatus.hasApisrModel && runtimeStatus.hasTemporalFixS3,
            missingItems = runtimeStatus.missingItems,
            installPhase = installState.phase.wireValue,
            installMessage = installState.message,
            installProgress = (installState.progress * 100f).toInt().coerceIn(0, 100),
            installError = installState.errorMessage.orEmpty(),
            activePipeline = decision.pipeline.wireValue,
            routeReason = decision.reason,
            routingMode = settings.routingMode.key,
            seriesKey = seriesKey,
            seriesOverride = seriesOverride,
            preferredGpu = runtimeStatus.preferredNvidiaGpu,
            isNvidiaGpu = runtimeStatus.gpuCapabilities.isNvidia,
            supportsNativeFp8 = runtimeStatus.gpuCapabilities.supportsNativeFp8,
            displayRefreshHz = runtimeStatus.displayRefreshHz,
            defaultSlot = settings.resolvedSlot(),
            activeLookKey = settings.activeLookPreset?.takeIf { it in AnimeJaNaiLookPreset.featured }?.key.orEmpty(),
            aiEngine = settings.aiEngine.wireValue,
            motionMode = settings.motionMode.wireValue,
            shaderStyle = settings.shaderStyle.wireValue,
            colorLook = settings.colorLook.wireValue,
            chromaCleanupEnabled = settings.chromaCleanupEnabled,
            debandEnabled = settings.debandEnabled,
            staticGrainEnabled = settings.staticGrainEnabled,
            oledSdrMode = settings.oledSdrMode.wireValue,
            oledTargetPeakNits = settings.oledTargetPeakNits,
            hdrExpansionToneMapper = settings.hdrExpansionToneMapper.wireValue,
            preserveAssTypesetting = settings.preserveAssTypesetting,
            pipAutoBypass = settings.pipAutoBypass,
            statsHudVisible = settings.statsHudVisible,
            customModel = settings.customModel.modelName,
            customTemporalFix = settings.customTemporalFix.key,
            customRifeFactor = settings.customRifeFactor.key,
            customRifeSceneThreshold = settings.customRifeSceneThreshold,
            sdTwoStageUpscale = settings.sdTwoStageUpscale,
            presets = AnimeJaNaiSettingsRepository.presetCatalog(
                displayRefreshHz = runtimeStatus.displayRefreshHz,
                supportsNativeFp8 = runtimeStatus.gpuCapabilities.supportsNativeFp8,
            ).map { AnimeJaNaiWebPresetDto(it.slot, it.name, it.summary) },
            lookPresets = AnimeJaNaiLookPreset.featured.map {
                AnimeJaNaiWebLookPresetDto(
                    key = it.key,
                    shortcutNumber = it.shortcutNumber,
                    name = it.nameLabel,
                    badge = it.badge,
                    summary = it.summary,
                    tooltip = it.tooltip,
                    aiEngine = it.aiEngine.wireValue,
                    shaderStyle = it.shaderStyle.wireValue,
                    colorLook = it.colorLook.wireValue,
                )
            },
        )
        return json.encodeToString(dto)
    }

    fun handleNativeStringEvent(
        type: String,
        payload: String,
        controller: NativePlayerController,
        runtimeStatus: AnimeJaNaiRuntimeStatus,
        context: DesktopAnimePlaybackContext?,
        onRequestPipelineSwitch: (DesktopVideoPipeline) -> Unit,
        onRuntimeInstalled: () -> Unit = {},
    ) {
        if (type != "animeJaNaiCommand" && type != "animeJaNaiShortcut") return
        val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return
        val action = obj["action"]?.jsonPrimitive?.content.orEmpty()

        when (action) {
            "selectLookPreset" -> {
                val preset = AnimeJaNaiLookPreset.fromKey(obj["key"]?.jsonPrimitive?.content) ?: return
                AnimeJaNaiSettingsRepository.applyLookPreset(preset)
                val latest = AnimeJaNaiSettingsRepository.state.value
                // Pass clearPureReference=false here so switchAnimeJaNaiSlot exits Pure Reference
                // and activates the target slot in a single switch (no transient old-slot hop).
                applyVisualOptionsToController(controller, latest, clearPureReference = false)
                controller.switchAnimeJaNaiSlot(latest.resolvedSlot(), allowHdrOverride = false)
            }
            "selectLookPresetShortcut" -> {
                val number = obj["index"]?.jsonPrimitive?.intOrNull ?: return
                val preset = AnimeJaNaiLookPreset.fromShortcut(number) ?: return
                AnimeJaNaiSettingsRepository.applyLookPreset(preset)
                val latest = AnimeJaNaiSettingsRepository.state.value
                applyVisualOptionsToController(controller, latest, clearPureReference = false)
                controller.switchAnimeJaNaiSlot(latest.resolvedSlot(), allowHdrOverride = false)
            }
            "setAiEngine" -> {
                val engine = AnimeJaNaiAiEngine.fromWire(obj["engine"]?.jsonPrimitive?.content)
                AnimeJaNaiSettingsRepository.update { it.copy(aiEngine = engine) }
                val latest = AnimeJaNaiSettingsRepository.state.value
                applyVisualOptionsToController(controller, latest, clearPureReference = false)
                controller.switchAnimeJaNaiSlot(latest.resolvedSlot(), allowHdrOverride = false)
            }
            "setMotionMode" -> {
                val mode = AnimeJaNaiMotionMode.fromWire(obj["mode"]?.jsonPrimitive?.content)
                val prev = AnimeJaNaiSettingsRepository.state.value
                val wasCustom = prev.aiEngine == AnimeJaNaiAiEngine.CUSTOM
                AnimeJaNaiSettingsRepository.update { cur ->
                    if (cur.aiEngine == AnimeJaNaiAiEngine.CUSTOM) {
                        cur.copy(motionMode = mode, customRifeFactor = mode.toRifeFactor(runtimeStatus.displayRefreshHz))
                    } else {
                        cur.copy(motionMode = mode)
                    }
                }
                val latest = AnimeJaNaiSettingsRepository.state.value
                if (latest.shaderStyle != prev.shaderStyle || latest.aiEngine != prev.aiEngine) {
                    applyVisualOptionsToController(controller, latest, clearPureReference = false)
                }
                if (wasCustom && latest.aiEngine == AnimeJaNaiAiEngine.CUSTOM) {
                    AnimeJaNaiConfigGenerator.writeConfig(latest, runtimeStatus)
                    controller.rebuildAnimeJaNaiFilter(ANIME_JANAI_CUSTOM_SLOT)
                } else {
                    controller.switchAnimeJaNaiSlot(latest.resolvedSlot(), allowHdrOverride = false)
                }
            }
            "setShaderStyle" -> {
                val prevSlot = AnimeJaNaiSettingsRepository.state.value.resolvedSlot()
                val style = AnimeJaNaiShaderStyle.fromWire(obj["style"]?.jsonPrimitive?.content)
                AnimeJaNaiSettingsRepository.update { it.copy(shaderStyle = style) }
                val latest = AnimeJaNaiSettingsRepository.state.value
                applyVisualOptionsToController(controller, latest, clearPureReference = false)
                if (latest.resolvedSlot() != prevSlot) {
                    controller.switchAnimeJaNaiSlot(latest.resolvedSlot(), allowHdrOverride = false)
                }
            }
            "setColorLook" -> {
                val look = AnimeJaNaiColorLook.fromWire(obj["look"]?.jsonPrimitive?.content)
                AnimeJaNaiSettingsRepository.update { it.copy(colorLook = look) }
                applyVisualOptionsToController(controller)
            }
            "setChromaCleanup" -> {
                val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(chromaCleanupEnabled = enabled) }
                applyVisualOptionsToController(controller)
            }
            "slot" -> {
                val slot = obj["slot"]?.jsonPrimitive?.intOrNull ?: return
                if (slot in 0..ANIME_JANAI_MAX_SLOT) {
                    controller.switchAnimeJaNaiSlot(slot, allowHdrOverride = false)
                }
            }
            "statsHud", "toggleStatsHud" -> {
                val visible = obj["visible"]?.jsonPrimitive?.booleanOrNull ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(statsHudVisible = visible) }
            }
            "setDeband" -> {
                val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(debandEnabled = enabled) }
                applyVisualOptionsToController(controller)
            }
            "setStaticGrain" -> {
                val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(staticGrainEnabled = enabled) }
                applyVisualOptionsToController(controller)
            }
            "setOledSdrMode" -> {
                val wire = obj["mode"]?.jsonPrimitive?.content ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(oledSdrMode = AnimeJaNaiOledSdrMode.fromWire(wire)) }
                applyVisualOptionsToController(controller)
            }
            "setOledPeakNits" -> {
                val nits = obj["nits"]?.jsonPrimitive?.intOrNull ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(oledTargetPeakNits = nits) }
                applyVisualOptionsToController(controller)
            }
            "setHdrToneMapper" -> {
                val mapper = obj["mapper"]?.jsonPrimitive?.content ?: return
                AnimeJaNaiSettingsRepository.update { it.copy(hdrExpansionToneMapper = AnimeJaNaiHdrToneMapper.fromWire(mapper)) }
                applyVisualOptionsToController(controller)
            }
            "updateCustomSlot" -> {
                val model = obj["model"]?.jsonPrimitive?.content
                val tfix = obj["temporalFix"]?.jsonPrimitive?.content
                val rife = obj["rifeFactor"]?.jsonPrimitive?.content
                val scd = obj["rifeSceneThreshold"]?.jsonPrimitive?.doubleOrNull
                val sd2 = obj["sdTwoStageUpscale"]?.jsonPrimitive?.booleanOrNull
                AnimeJaNaiSettingsRepository.update { cur ->
                    val nextRife = rife?.let(AnimeJaNaiRifeFactor::fromKey) ?: cur.customRifeFactor
                    cur.copy(
                        aiEngine = AnimeJaNaiAiEngine.CUSTOM,
                        motionMode = AnimeJaNaiMotionMode.fromRifeFactor(nextRife),
                        customModel = model?.let(AnimeJaNaiUpscaleModel::fromModelName) ?: cur.customModel,
                        customTemporalFix = tfix?.let(AnimeJaNaiTemporalFix::fromKey) ?: cur.customTemporalFix,
                        customRifeFactor = nextRife,
                        customRifeSceneThreshold = scd ?: cur.customRifeSceneThreshold,
                        sdTwoStageUpscale = sd2 ?: cur.sdTwoStageUpscale,
                    )
                }
                val latest = AnimeJaNaiSettingsRepository.state.value
                AnimeJaNaiConfigGenerator.writeConfig(latest, runtimeStatus)
                applyVisualOptionsToController(controller, latest, clearPureReference = true)
                controller.rebuildAnimeJaNaiFilter(ANIME_JANAI_CUSTOM_SLOT)
            }
            "switchPipeline" -> {
                val target = DesktopVideoPipeline.fromWire(obj["pipeline"]?.jsonPrimitive?.content)
                onRequestPipelineSwitch(target)
            }
            "installRuntime" -> {
                AnimeJaNaiRuntimeInstaller.startInstall { ok ->
                    if (ok) onRuntimeInstalled()
                }
            }
            "setSeriesOverride" -> {
                val key = context?.seriesKey?.takeIf(String::isNotBlank) ?: return
                val mode = obj["pipeline"]?.jsonPrimitive?.content.orEmpty()
                if (mode.isBlank() || mode.equals("AUTO", ignoreCase = true)) {
                    AnimeJaNaiSettingsRepository.setSeriesOverride(key, null)
                } else {
                    val target = DesktopVideoPipeline.fromWire(mode)
                    AnimeJaNaiSettingsRepository.setSeriesOverride(key, target)
                    onRequestPipelineSwitch(target)
                }
            }
        }
    }

    fun applyVisualOptionsToController(
        controller: NativePlayerController,
        s: AnimeJaNaiSettingsState = AnimeJaNaiSettingsRepository.state.value,
        clearPureReference: Boolean = false,
    ) {
        controller.setAnimeJaNaiVisualOptions(
            deband = s.debandEnabled,
            staticGrain = s.staticGrainEnabled,
            chromaCleanup = s.chromaCleanupEnabled,
            shaderStyle = s.shaderStyle.wireValue,
            colorLook = s.colorLook.wireValue,
            oledSdrMode = s.oledSdrMode.wireValue,
            targetPeakNits = s.oledTargetPeakNits,
            toneMapper = s.hdrExpansionToneMapper.wireValue,
            clearPureReference = clearPureReference,
        )
    }
}
