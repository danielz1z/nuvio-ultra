package com.nuvio.app.features.player.desktop.animejanai

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale

internal object AnimeJaNaiConfigGenerator {
    private const val RIFE_MODEL_V426_HEAVY = 4262
    private const val HD_MAX_RES = "2048x1152"

    fun writeConfig(
        settings: AnimeJaNaiSettingsState,
        runtimeStatus: AnimeJaNaiRuntimeStatus,
    ): File {
        val confFile = runtimeStatus.confFile
        confFile.parentFile?.mkdirs()
        val content = generateConfigText(
            settings = settings,
            displayRefreshHz = runtimeStatus.displayRefreshHz,
            hasTemporalFixS2 = runtimeStatus.hasTemporalFixS2,
            hasTemporalFixS3 = runtimeStatus.hasTemporalFixS3,
            hasApisrModel = runtimeStatus.hasApisrModel,
            hasIllusDenoiseModel = runtimeStatus.hasIllusDenoiseModel,
            supportsNativeFp8 = runtimeStatus.gpuCapabilities.supportsNativeFp8,
        )
        if (!confFile.isFile || confFile.readText(StandardCharsets.UTF_8) != content) {
            confFile.writeText(content, StandardCharsets.UTF_8)
        }
        return confFile
    }

    fun generateConfigText(
        settings: AnimeJaNaiSettingsState,
        displayRefreshHz: Int,
        hasTemporalFixS2: Boolean = true,
        hasTemporalFixS3: Boolean = true,
        hasApisrModel: Boolean = true,
        hasIllusDenoiseModel: Boolean = true,
        supportsNativeFp8: Boolean = true,
    ): String {
        val isMidHighHz = displayRefreshHz in 135..170
        val highFpsNum = if (isMidHighHz) 3 else 5
        val highFpsLabel = if (isMidHighHz) "72 fps (3x)" else "120 fps (5x)"
        // Native FP8 SPANF3 kernels require Blackwell (RTX 50-series); RTX 20/30/40 safely use FP16.
        val highFpsPrecision = if (!isMidHighHz && supportsNativeFp8) "fp8" else "fp16"
        val fast6kPrecision = if (supportsNativeFp8) "fp8" else "fp16"
        // 5x 120 fps on 240 Hz requires the lighter Performance FP8 model to leave shader headroom;
        // 3x 72 fps on 144-165 Hz defaults to Balanced FP16 unless Performance fallback is opted in.
        val usePerfForHighFps = !isMidHighHz || settings.slot4UsePerformanceFallback
        val sharpTemporalFix = if (hasTemporalFixS2) AnimeJaNaiTemporalFix.S2 else AnimeJaNaiTemporalFix.S1
        val deepRemasterTemporalFix = when {
            hasTemporalFixS3 -> AnimeJaNaiTemporalFix.S3
            hasTemporalFixS2 -> AnimeJaNaiTemporalFix.S2
            else -> AnimeJaNaiTemporalFix.S1
        }
        val eyeCandy6kStage1 = if (hasIllusDenoiseModel) {
            AnimeJaNaiUpscaleModel.ILLUS_V3_DENOISE.modelName
        } else {
            AnimeJaNaiUpscaleModel.V3_1_SHARP.modelName
        }
        val deepRemasterStage1 = if (hasApisrModel) {
            AnimeJaNaiUpscaleModel.APISR_2X.modelName
        } else {
            AnimeJaNaiUpscaleModel.V3_1_SHARP.modelName
        }
        val highNaturalModel = if (usePerfForHighFps) {
            AnimeJaNaiUpscaleModel.V3_1_PERFORMANCE
        } else {
            AnimeJaNaiUpscaleModel.V3_1_NATURAL
        }
        val highSharpModel = if (usePerfForHighFps) {
            AnimeJaNaiUpscaleModel.V3_1_SHARP_PERFORMANCE
        } else {
            AnimeJaNaiUpscaleModel.V3_1_SHARP
        }

        return buildString {
            appendLine("[global]")
            appendLine("config_version=3")
            appendLine("backend=CUDA")
            appendLine("native=on")
            appendLine("logging=yes")
            appendLine("reuse_held_frames=yes")
            appendLine("default_slot=0")
            appendLine()

            // Slots 1..4: V3.1 Natural across 24 / 48 / 60 / 120(or 72) fps
            appendUpscaleSlot(
                slot = 1,
                profileName = "Natural · 24 fps",
                hdModel = AnimeJaNaiUpscaleModel.V3_1_NATURAL,
                temporalFix = AnimeJaNaiTemporalFix.S1,
                rifeEnabled = false,
                rifeNum = 1,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
            )
            appendUpscaleSlot(
                slot = 2,
                profileName = "Natural · 48 fps",
                hdModel = AnimeJaNaiUpscaleModel.V3_1_NATURAL,
                temporalFix = AnimeJaNaiTemporalFix.S1,
                rifeEnabled = true,
                rifeNum = 2,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
            )
            appendUpscaleSlot(
                slot = 3,
                profileName = "Natural · 60 fps",
                hdModel = AnimeJaNaiUpscaleModel.V3_1_NATURAL,
                temporalFix = AnimeJaNaiTemporalFix.OFF,
                rifeEnabled = true,
                rifeNum = 5,
                rifeDen = 2,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
            )
            appendUpscaleSlot(
                slot = 4,
                profileName = "Natural · $highFpsLabel",
                hdModel = highNaturalModel,
                temporalFix = AnimeJaNaiTemporalFix.OFF,
                rifeEnabled = true,
                rifeNum = highFpsNum,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
                spanPrecision = highFpsPrecision,
            )

            // Slots 5..8: V3.1 Sharp across 24 / 48 / 60 / 120(or 72) fps
            appendUpscaleSlot(
                slot = 5,
                profileName = "Sharp · 24 fps",
                hdModel = AnimeJaNaiUpscaleModel.V3_1_SHARP,
                temporalFix = sharpTemporalFix,
                rifeEnabled = false,
                rifeNum = 1,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
            )
            appendUpscaleSlot(
                slot = 6,
                profileName = "Sharp · 48 fps",
                hdModel = AnimeJaNaiUpscaleModel.V3_1_SHARP,
                temporalFix = sharpTemporalFix,
                rifeEnabled = true,
                rifeNum = 2,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
            )
            appendUpscaleSlot(
                slot = 7,
                profileName = "Sharp · 60 fps",
                hdModel = AnimeJaNaiUpscaleModel.V3_1_SHARP,
                temporalFix = AnimeJaNaiTemporalFix.OFF,
                rifeEnabled = true,
                rifeNum = 5,
                rifeDen = 2,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
            )
            appendUpscaleSlot(
                slot = 8,
                profileName = "Sharp · $highFpsLabel",
                hdModel = highSharpModel,
                temporalFix = AnimeJaNaiTemporalFix.OFF,
                rifeEnabled = true,
                rifeNum = highFpsNum,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
                sdTwoStage = settings.sdTwoStageUpscale,
                spanPrecision = highFpsPrecision,
            )

            // Slots 9..11: RIFE-only (upscale=no) for Anime4K / shader-only modes with motion smoothing
            appendRifeOnlySlot(
                slot = 9,
                profileName = "RIFE Only · 48 fps",
                rifeNum = 2,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
            )
            appendRifeOnlySlot(
                slot = 10,
                profileName = "RIFE Only · 60 fps",
                rifeNum = 5,
                rifeDen = 2,
                rifeSceneThreshold = 0.150,
            )
            appendRifeOnlySlot(
                slot = 11,
                profileName = "RIFE Only · $highFpsLabel",
                rifeNum = highFpsNum,
                rifeDen = 1,
                rifeSceneThreshold = 0.150,
            )

            // Slot 12: User Custom
            appendUpscaleSlot(
                slot = ANIME_JANAI_CUSTOM_SLOT,
                profileName = "Custom",
                hdModel = settings.customModel,
                temporalFix = settings.customTemporalFix,
                rifeEnabled = settings.customRifeFactor.enabled,
                rifeNum = settings.customRifeFactor.numerator,
                rifeDen = settings.customRifeFactor.denominator,
                rifeSceneThreshold = settings.customRifeSceneThreshold,
                sdTwoStage = settings.sdTwoStageUpscale,
            )

            // Slot 13: Eye Candy 6K (24 fps) — TemporalFix s2 -> 810p -> IllustrationJaNai V3 Denoise -> V3.1 Sharp 6K
            appendDualStage6kSlot(
                slot = ANIME_JANAI_SUPERSAMPLE_6K_SLOT,
                profileName = "Eye Candy 6K · 24 fps",
                stage1Model = eyeCandy6kStage1,
                stage2Model = AnimeJaNaiUpscaleModel.V3_1_SHARP.modelName,
                temporalFix = sharpTemporalFix,
                rifeEnabled = false,
                rifeNum = 1,
                rifeDen = 1,
                sdTwoStage = settings.sdTwoStageUpscale,
                spanPrecision = "fp16",
            )

            // Slot 14: Eye Candy 6K (48 fps) — Source-res RIFE 2x -> IllustrationJaNai V3 Denoise -> V3.1 Sharp Perf 6K
            appendDualStage6kSlot(
                slot = ANIME_JANAI_SUPERSAMPLE_6K_48_SLOT,
                profileName = "Eye Candy 6K · 48 fps",
                stage1Model = eyeCandy6kStage1,
                stage2Model = AnimeJaNaiUpscaleModel.V3_1_SHARP_PERFORMANCE.modelName,
                temporalFix = AnimeJaNaiTemporalFix.OFF,
                rifeEnabled = true,
                rifeNum = 2,
                rifeDen = 1,
                sdTwoStage = settings.sdTwoStageUpscale,
                spanPrecision = fast6kPrecision,
            )

            // Slot 15: Eye Candy 6K (60 fps) — Source-res RIFE 2.5x -> IllustrationJaNai V3 Denoise -> V3.1 Sharp Perf 6K
            appendDualStage6kSlot(
                slot = ANIME_JANAI_SUPERSAMPLE_6K_60_SLOT,
                profileName = "Eye Candy 6K · 60 fps",
                stage1Model = eyeCandy6kStage1,
                stage2Model = AnimeJaNaiUpscaleModel.V3_1_SHARP_PERFORMANCE.modelName,
                temporalFix = AnimeJaNaiTemporalFix.OFF,
                rifeEnabled = true,
                rifeNum = 5,
                rifeDen = 2,
                sdTwoStage = settings.sdTwoStageUpscale,
                spanPrecision = fast6kPrecision,
            )

            // Share the full restoration path so 2× motion cannot substitute a faster model.
            for (slot in listOf(ANIME_JANAI_DEEP_REMASTER_6K_SLOT, ANIME_JANAI_DEEP_REMASTER_6K_48_SLOT)) {
                val doubleMotion = slot == ANIME_JANAI_DEEP_REMASTER_6K_48_SLOT
                appendDualStage6kSlot(
                    slot = slot,
                    profileName = "Deep Remaster 6K · ${if (doubleMotion) 48 else 24} fps",
                    stage1Model = deepRemasterStage1,
                    stage2Model = AnimeJaNaiUpscaleModel.V3_1_SHARP.modelName,
                    temporalFix = deepRemasterTemporalFix,
                    rifeEnabled = doubleMotion,
                    rifeNum = if (doubleMotion) 2 else 1,
                    rifeDen = 1,
                    sdTwoStage = settings.sdTwoStageUpscale,
                    spanPrecision = "fp16",
                )
            }
        }
    }

    private fun StringBuilder.appendDualStage6kSlot(
        slot: Int,
        profileName: String,
        stage1Model: String,
        stage2Model: String,
        temporalFix: AnimeJaNaiTemporalFix,
        rifeEnabled: Boolean,
        rifeNum: Int,
        rifeDen: Int,
        sdTwoStage: Boolean,
        spanPrecision: String,
    ) {
        val rifeBeforeUpscale = temporalFix == AnimeJaNaiTemporalFix.OFF
        appendLine("[slot_$slot]")
        appendLine("profile_name=$profileName")
        appendLine("native_span_precision=$spanPrecision")

        // Chain 1: 1080p / >720p HD -> downscale to 75% (810p) then Stage 1 (2x) -> Stage 2 (2x) = 6K (5760x3240)
        appendChain(
            chainIndex = 1,
            minResolution = "1281x721",
            maxResolution = HD_MAX_RES,
            upscale = true,
            models = listOf(stage1Model, stage2Model),
            modelResizeFactors = listOf(75, 100),
            temporalFix = temporalFix,
            rifeEnabled = rifeEnabled,
            rifeNum = rifeNum,
            rifeDen = rifeDen,
            rifeSceneThreshold = "0.150",
            rifeBeforeUpscale = rifeBeforeUpscale,
        )

        // Chain 2: 720p HD (including 4:3 960x720) -> Stage 1 (2x) -> Stage 2 (2x) = 5K (5120x2880)
        appendChain(
            chainIndex = 2,
            minResolution = "900x680",
            maxResolution = HD_MAX_RES,
            upscale = true,
            models = listOf(stage1Model, stage2Model),
            temporalFix = temporalFix,
            rifeEnabled = rifeEnabled,
            rifeNum = rifeNum,
            rifeDen = rifeDen,
            rifeSceneThreshold = "0.150",
            rifeBeforeUpscale = rifeBeforeUpscale,
        )

        // Chain 3: SD (<720p) -> SD Compact (+ Stage 1 or Stage 2 when 2-stage SD is enabled)
        val sdModels = if (sdTwoStage) {
            listOf(AnimeJaNaiUpscaleModel.SD_COMPACT_MODEL, stage1Model)
        } else {
            listOf(AnimeJaNaiUpscaleModel.SD_COMPACT_MODEL)
        }
        appendChain(
            chainIndex = 3,
            minResolution = "0x0",
            maxResolution = HD_MAX_RES,
            upscale = true,
            models = sdModels,
            temporalFix = temporalFix,
            rifeEnabled = rifeEnabled,
            rifeNum = rifeNum,
            rifeDen = rifeDen,
            rifeSceneThreshold = "0.150",
            rifeBeforeUpscale = rifeBeforeUpscale,
        )
        appendLine()
    }

    private fun StringBuilder.appendUpscaleSlot(
        slot: Int,
        profileName: String,
        hdModel: AnimeJaNaiUpscaleModel,
        temporalFix: AnimeJaNaiTemporalFix,
        rifeEnabled: Boolean,
        rifeNum: Int,
        rifeDen: Int,
        rifeSceneThreshold: Double,
        sdTwoStage: Boolean,
        spanPrecision: String = "fp16",
    ) {
        // Per aji_trt.cpp:1582-1587, any temporal model forces rife_before_upscale=no (post-upscale 4K RIFE).
        // Source-res RIFE only executes when TemporalFix is OFF.
        val rifeBeforeUpscale = temporalFix == AnimeJaNaiTemporalFix.OFF
        val scdFormatted = String.format(Locale.US, "%.3f", rifeSceneThreshold)

        appendLine("[slot_$slot]")
        appendLine("profile_name=$profileName")
        appendLine("native_span_precision=$spanPrecision")

        // Chain 1: HD (720p..2K theatrical) placed BEFORE SD so exact 1280x720 matches HD (bounds are inclusive).
        // >2048x1152 (e.g. native 4K) matches no chain and automatically bypasses AI.
        appendChain(
            chainIndex = 1,
            minResolution = "1280x720",
            maxResolution = HD_MAX_RES,
            upscale = true,
            models = listOf(hdModel.modelName),
            temporalFix = temporalFix,
            rifeEnabled = rifeEnabled,
            rifeNum = rifeNum,
            rifeDen = rifeDen,
            rifeSceneThreshold = scdFormatted,
            rifeBeforeUpscale = rifeBeforeUpscale,
        )

        // Chain 2: SD (<720p)
        val sdModels = if (sdTwoStage) {
            listOf(AnimeJaNaiUpscaleModel.SD_COMPACT_MODEL, hdModel.modelName)
        } else {
            listOf(AnimeJaNaiUpscaleModel.SD_COMPACT_MODEL)
        }
        appendChain(
            chainIndex = 2,
            minResolution = "0x0",
            maxResolution = "1280x720",
            upscale = true,
            models = sdModels,
            temporalFix = temporalFix,
            rifeEnabled = rifeEnabled,
            rifeNum = rifeNum,
            rifeDen = rifeDen,
            rifeSceneThreshold = scdFormatted,
            rifeBeforeUpscale = rifeBeforeUpscale,
        )
        appendLine()
    }

    private fun StringBuilder.appendRifeOnlySlot(
        slot: Int,
        profileName: String,
        rifeNum: Int,
        rifeDen: Int,
        rifeSceneThreshold: Double,
    ) {
        val scdFormatted = String.format(Locale.US, "%.3f", rifeSceneThreshold)
        appendLine("[slot_$slot]")
        appendLine("profile_name=$profileName")
        appendChain(
            chainIndex = 1,
            minResolution = "0x0",
            maxResolution = HD_MAX_RES,
            upscale = false,
            models = emptyList(),
            temporalFix = AnimeJaNaiTemporalFix.OFF,
            rifeEnabled = true,
            rifeNum = rifeNum,
            rifeDen = rifeDen,
            rifeSceneThreshold = scdFormatted,
            rifeBeforeUpscale = true,
        )
        appendLine()
    }

    private fun StringBuilder.appendChain(
        chainIndex: Int,
        minResolution: String,
        maxResolution: String,
        upscale: Boolean,
        models: List<String>,
        temporalFix: AnimeJaNaiTemporalFix,
        rifeEnabled: Boolean,
        rifeNum: Int,
        rifeDen: Int,
        rifeSceneThreshold: String,
        rifeBeforeUpscale: Boolean,
        modelResizeFactors: List<Int> = emptyList(),
    ) {
        val p = "chain_${chainIndex}_"
        appendLine("${p}min_resolution=$minResolution")
        appendLine("${p}max_resolution=$maxResolution")
        appendLine("${p}min_fps=0")
        appendLine("${p}max_fps=inf")
        appendLine("${p}upscale=${if (upscale) "yes" else "no"}")
        if (upscale) {
            models.forEachIndexed { idx, modelName ->
                val m = idx + 1
                val resizeFactor = modelResizeFactors.getOrElse(idx) { 100 }
                appendLine("${p}model_${m}_name=$modelName")
                appendLine("${p}model_${m}_resize_factor_before_upscale=$resizeFactor")
                appendLine("${p}model_${m}_resize_height_before_upscale=0")
            }
        }
        if (temporalFix.modelName != null) {
            appendLine("${p}temporal_fix_model=${temporalFix.modelName}")
            appendLine("${p}temporal_fix_before_upscale=yes")
            appendLine("${p}temporal_fix_scene_threshold=0.150")
        }
        appendLine("${p}rife=${if (rifeEnabled) "yes" else "no"}")
        if (rifeEnabled) {
            appendLine("${p}rife_model=$RIFE_MODEL_V426_HEAVY")
            appendLine("${p}rife_ensemble=no")
            appendLine("${p}rife_factor_numerator=$rifeNum")
            appendLine("${p}rife_factor_denominator=$rifeDen")
            appendLine("${p}rife_scene_detect_threshold=$rifeSceneThreshold")
            appendLine("${p}rife_scene_detect_enhanced=yes")
            appendLine("${p}rife_before_upscale=${if (rifeBeforeUpscale) "yes" else "no"}")
        }
    }
}
