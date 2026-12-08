package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.player.desktop.DesktopHostOs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val ANIME_JANAI_MAX_SLOT = 13
internal const val ANIME_JANAI_CUSTOM_SLOT = 12
internal const val ANIME_JANAI_SUPERSAMPLE_6K_SLOT = 13

internal enum class DesktopVideoPipeline(val wireValue: String, val label: String) {
    ANIME_JANAI("ANIME_JANAI", "AnimeJaNai Ultra"),
    STANDARD_RTX("STANDARD_RTX", "Standard / RTX Video");

    companion object {
        fun fromWire(value: String?): DesktopVideoPipeline =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: STANDARD_RTX
    }
}

internal enum class AnimeJaNaiRoutingMode(val key: String, val label: String, val description: String) {
    AUTO("auto", "Auto (Recommended)", "Use AnimeJaNai for anime; keep Standard / RTX for live-action and HDR"),
    ALWAYS_ANIME_JANAI("always", "Always AnimeJaNai", "Launch every video on the CUDA + Vulkan AnimeJaNai pipeline"),
    STANDARD_RTX_ONLY("standard", "Standard / RTX Only", "Use stock D3D11 + NVIDIA RTX Video for everything");

    companion object {
        fun fromKey(key: String?): AnimeJaNaiRoutingMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AUTO
    }
}

internal enum class AnimeJaNaiAiEngine(
    val wireValue: String,
    val label: String,
    val description: String,
) {
    NATURAL(
        "NATURAL",
        "V3.1 Natural",
        "Faithful 4K AI upscaling (full 16-bit 4:4:4 output) that keeps original soft shading, film texture, and hand-drawn line weight intact.",
    ),
    SHARP(
        "SHARP",
        "V3.1 Sharp",
        "Crisper 4K AI upscaling (full 16-bit 4:4:4 output) that pulls out cleaner lines and finer detail before any polish shaders run.",
    ),
    SUPERSAMPLE_6K(
        "SUPERSAMPLE_6K",
        "6K Supersample",
        "2-stage 6K AI supersampling (810p -> 6K on 1080p, 5K on 720p) downscaled back to 4K for zero-jaggy vector lines and dramatic restoration on soft Blu-rays (24 fps).",
    ),
    OFF(
        "OFF",
        "Shaders / Off",
        "Skips AnimeJaNai upscaling so classic Anime4K shaders or the original video run directly (motion smoothing still works).",
    ),
    CUSTOM(
        "CUSTOM",
        "Custom Slot 12",
        "Uses your custom model, TemporalFix, and RIFE configuration from the Advanced section.",
    );

    companion object {
        fun fromWire(value: String?): AnimeJaNaiAiEngine =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: SHARP
    }
}

internal enum class AnimeJaNaiMotionMode(
    val wireValue: String,
    val shortLabel: String,
    val label: String,
    val description: String,
    val rifeEnabled: Boolean,
    val numerator: Int,
    val denominator: Int,
) {
    NATIVE_24(
        "24",
        "24 fps",
        "Native (24 fps)",
        "Native source cadence (24 fps on standard anime) with zero motion interpolation. Keeps TemporalFix active for rock-steady lines.",
        false,
        1,
        1,
    ),
    CINEMA_48(
        "48",
        "48 fps",
        "Cinema (48 fps)",
        "Balanced 2x motion (48 fps on 24p anime) while keeping TemporalFix + full Balanced 4K AI active.",
        true,
        2,
        1,
    ),
    SMOOTH_60(
        "60",
        "60 fps",
        "Smooth (60 fps)",
        "Higher 2.5x smoothness (60 fps on 24p anime) using RIFE 4.26 Heavy + full Balanced FP16 4K AI (TemporalFix off).",
        true,
        5,
        2,
    ),
    ULTRA_120(
        "120",
        "120 fps",
        "Ultra (120 fps)",
        "High-refresh 5x smoothing (120 fps on 24p anime; 3x / 72 fps on 144–165 Hz displays). Uses the faster Performance model on 240 Hz monitors so 4K shaders stay fluid.",
        true,
        5,
        1,
    );

    fun toRifeFactor(displayRefreshHz: Int = 240): AnimeJaNaiRifeFactor = when (this) {
        NATIVE_24 -> AnimeJaNaiRifeFactor.OFF
        CINEMA_48 -> AnimeJaNaiRifeFactor.X2
        SMOOTH_60 -> AnimeJaNaiRifeFactor.X2_5
        ULTRA_120 -> if (displayRefreshHz in 135..170) AnimeJaNaiRifeFactor.X3 else AnimeJaNaiRifeFactor.X5
    }

    companion object {
        fun fromWire(value: String?): AnimeJaNaiMotionMode =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: CINEMA_48

        fun fromRifeFactor(factor: AnimeJaNaiRifeFactor): AnimeJaNaiMotionMode = when (factor) {
            AnimeJaNaiRifeFactor.OFF -> NATIVE_24
            AnimeJaNaiRifeFactor.X2 -> CINEMA_48
            AnimeJaNaiRifeFactor.X2_5 -> SMOOTH_60
            AnimeJaNaiRifeFactor.X3, AnimeJaNaiRifeFactor.X5 -> ULTRA_120
        }
    }
}

internal enum class AnimeJaNaiShaderStyle(
    val wireValue: String,
    val label: String,
    val description: String,
) {
    NONE(
        "NONE",
        "AI Only",
        "No line thinning, denoising, or extra sharpening — pure neural upscaling only.",
    ),
    CLEAN_LINES(
        "CLEAN_LINES",
        "Clean + Lines",
        "4K-tuned non-local means denoise for spotless skin and skies, 4K/6K highlight clamp, Anime4K detail restore, thin outlines, and edge-only ink darkening.",
    ),
    LINES_ONLY(
        "LINES_ONLY",
        "Lines Only",
        "Zero-smoothing sharpness for clean modern anime: 4K/6K highlight clamp, Anime4K detail restore, thin outlines, and edge-only ink darkening that leaves flat skin untouched.",
    ),
    ANIME4K(
        "ANIME4K",
        "Anime4K",
        "Classic 11-pass Anime4K HQ shader stack (nlmeans + double Anime4K CNN + triple line thinning). Automatically switches AI Upscaler off so shaders upscale from source resolution.",
    );

    companion object {
        fun fromWire(value: String?): AnimeJaNaiShaderStyle = when (value?.uppercase()) {
            "NONE" -> NONE
            "CLEAN_LINES" -> CLEAN_LINES
            "LINES_ONLY" -> LINES_ONLY
            "ANIME4K" -> ANIME4K
            else -> CLEAN_LINES
        }
    }
}

internal enum class AnimeJaNaiColorLook(
    val wireValue: String,
    val label: String,
    val description: String,
) {
    REFERENCE(
        "REFERENCE",
        "Reference",
        "Untouched original studio colors, brightness, and contrast.",
    ),
    CINEMA(
        "CINEMA",
        "Cinema",
        "Deeper mid-shadows, crisp contrast, and a subtle color lift tuned to keep near-black OLED shadow detail intact.",
    ),
    DEEP_CONTRAST(
        "DEEP_CONTRAST",
        "Deep Contrast",
        "Stronger ink contrast and deeper blacks for bold stylized animation.",
    ),
    VIVID_OLED(
        "VIVID_OLED",
        "Vivid OLED",
        "Richer saturation and strong contrast built to make bright anime colors pop on OLED displays.",
    );

    companion object {
        fun fromWire(value: String?): AnimeJaNaiColorLook =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: CINEMA
    }
}

internal enum class AnimeJaNaiLookPreset(
    val key: String,
    val shortcutNumber: Int,
    val nameLabel: String,
    val badge: String,
    val summary: String,
    val tooltip: String,
    val aiEngine: AnimeJaNaiAiEngine,
    val shaderStyle: AnimeJaNaiShaderStyle,
    val colorLook: AnimeJaNaiColorLook,
) {
    ULTRA_REMASTER(
        key = "ultra_remaster",
        shortcutNumber = 1,
        nameLabel = "Ultra Remaster",
        badge = "Recommended",
        summary = "Sharp 4K AI · Clean denoise, crisp linework & Cinema contrast",
        tooltip = "Best all-rounder for older and newer anime: V3.1 Sharp 4K AI + TemporalFix s2 paired with 4K denoise, crisp line restoration, and edge-only ink darkening that keeps skin spotless at 48 & 60 fps.",
        aiEngine = AnimeJaNaiAiEngine.SHARP,
        shaderStyle = AnimeJaNaiShaderStyle.CLEAN_LINES,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    PRECISION_4K(
        key = "precision_4k",
        shortcutNumber = 2,
        nameLabel = "Precision 4K",
        badge = "Zero Blur",
        summary = "Sharp 4K AI · Zero smoothing so fine modern textures stay untouched",
        tooltip = "Built for clean modern anime where you want zero extra smoothing and maximum background detail. Keeps edge-only line polish so flat skin stays spotless at 48, 60, or 120 fps.",
        aiEngine = AnimeJaNaiAiEngine.SHARP,
        shaderStyle = AnimeJaNaiShaderStyle.LINES_ONLY,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    RESTORE_6K(
        key = "restore_6k",
        shortcutNumber = 3,
        nameLabel = "6K Restore",
        badge = "6K · 24p",
        summary = "Supersamples soft older releases to 6K, then downscales to 4K",
        tooltip = "Built for soft, grainy older 720p/1080p releases: stabilizes noise with TemporalFix s2, renders to 6K (5K on 720p), cleans and sharpens at 6K, then downscales cleanly to 4K for anti-aliased vector edges. Runs at native 24 fps.",
        aiEngine = AnimeJaNaiAiEngine.SUPERSAMPLE_6K,
        shaderStyle = AnimeJaNaiShaderStyle.CLEAN_LINES,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    REFERENCE(
        key = "reference",
        shortcutNumber = 4,
        nameLabel = "Reference",
        badge = "Studio",
        summary = "Natural 4K AI only · Original line weight & studio colors untouched",
        tooltip = "Faithful 4K restoration for films and classics. Keeps original line thickness, painted background texture, and studio colors untouched while cleaning softness and compression.",
        aiEngine = AnimeJaNaiAiEngine.NATURAL,
        shaderStyle = AnimeJaNaiShaderStyle.NONE,
        colorLook = AnimeJaNaiColorLook.REFERENCE,
    ),
    ANIME4K_SHADERS(
        key = "anime4k_shaders",
        shortcutNumber = 5,
        nameLabel = "Anime4K Shaders",
        badge = "GPU Only",
        summary = "Classic 11-pass Anime4K GPU shaders · Lighter, works on any GPU",
        tooltip = "Runs the classic 11-pass Anime4K HQ shader stack with Deep Contrast and no AI upscaler — lighter and works on any GPU (still supports RIFE motion smoothing on NVIDIA GPUs).",
        aiEngine = AnimeJaNaiAiEngine.OFF,
        shaderStyle = AnimeJaNaiShaderStyle.ANIME4K,
        colorLook = AnimeJaNaiColorLook.DEEP_CONTRAST,
    ),
    ORIGINAL(
        key = "original",
        shortcutNumber = 0,
        nameLabel = "Original",
        badge = "Bypass",
        summary = "Raw playback · Upscaling, line shaders & color grading off",
        tooltip = "Turns off AI upscaling, line shaders, and color grading while keeping your OLED tone mode and debanding. Use Pure Reference A/B above to bypass everything.",
        aiEngine = AnimeJaNaiAiEngine.OFF,
        shaderStyle = AnimeJaNaiShaderStyle.NONE,
        colorLook = AnimeJaNaiColorLook.REFERENCE,
    );

    val isNative24Locked: Boolean
        get() = this == ORIGINAL || this == RESTORE_6K

    companion object {
        fun fromKey(key: String?): AnimeJaNaiLookPreset? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        fun fromShortcut(number: Int): AnimeJaNaiLookPreset? =
            entries.firstOrNull { it.shortcutNumber == number }
    }
}

internal enum class AnimeJaNaiUpscaleModel(val modelName: String, val label: String) {
    V3_1_NATURAL("2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16", "V3.1 Natural (Balanced)"),
    V3_1_SHARP("2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16", "V3.1 Sharp (Balanced)"),
    V3_1_PERFORMANCE("2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16", "V3.1 Natural (Performance)"),
    V3_1_SHARP_PERFORMANCE("2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16", "V3.1 Sharp (Performance)");

    companion object {
        const val SD_COMPACT_MODEL = "2x_AnimeJaNai_SD_V1beta34_Compact_1x3xHxW_dyn-HW_strong_fp16_op21_dynamo"
        fun fromModelName(name: String?): AnimeJaNaiUpscaleModel =
            entries.firstOrNull { it.modelName == name } ?: V3_1_NATURAL
    }
}

internal enum class AnimeJaNaiTemporalFix(val modelName: String?, val key: String, val label: String) {
    OFF(null, "off", "Off"),
    S1("temporalfix_s1_v1.1_op18_fp16", "s1", "Strength 1 (Subtle)"),
    S2("temporalfix_s2_v1_op18_fp16", "s2", "Strength 2 (Medium)"),
    S3("temporalfix_s3_v1_op18_fp16", "s3", "Strength 3 (Strong)");

    companion object {
        fun fromKey(key: String?): AnimeJaNaiTemporalFix =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: S1
    }
}

internal enum class AnimeJaNaiRifeFactor(
    val key: String,
    val label: String,
    val enabled: Boolean,
    val numerator: Int,
    val denominator: Int,
) {
    OFF("off", "Off (Native 1x)", false, 1, 1),
    X2("2x", "2x (48 fps on 24p)", true, 2, 1),
    X2_5("2.5x", "2.5x (60 fps on 24p)", true, 5, 2),
    X3("3x", "3x (72 fps on 24p)", true, 3, 1),
    X5("5x", "5x (120 fps on 24p)", true, 5, 1);

    companion object {
        fun fromKey(key: String?): AnimeJaNaiRifeFactor =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: OFF
    }
}

internal enum class AnimeJaNaiOledSdrMode(val wireValue: String, val label: String, val description: String) {
    ACCURATE_SDR("ACCURATE_SDR", "Accurate SDR", "Standard SDR output with untouched studio brightness levels"),
    POWER22_SDR("POWER22_SDR", "Pure 2.2 Blacks", "Recommended for Windows HDR OLEDs — fixes lifted gray shadows while keeping whites natural"),
    HDR_EXPANSION("HDR_EXPANSION", "HDR Boost", "Optional SDR-to-HDR highlight lift tied to your Windows SDR brightness level");

    companion object {
        fun fromWire(value: String?): AnimeJaNaiOledSdrMode =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: POWER22_SDR
    }
}

internal enum class AnimeJaNaiHdrToneMapper(val wireValue: String, val label: String, val description: String) {
    SPLINE("spline", "Spline (Smooth · Recommended)", "Smooth inverse curve that lifts bright highlights without harsh clipping"),
    BT_2446A("bt.2446a", "BT.2446a (Broadcast)", "Standard broadcast SDR-to-HDR expansion curve");

    companion object {
        fun fromWire(value: String?): AnimeJaNaiHdrToneMapper =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: SPLINE
    }
}

internal data class AnimeJaNaiPresetInfo(
    val slot: Int,
    val name: String,
    val summary: String,
)

internal data class AnimeJaNaiSettingsState(
    val routingMode: AnimeJaNaiRoutingMode = AnimeJaNaiRoutingMode.AUTO,
    val aiEngine: AnimeJaNaiAiEngine = AnimeJaNaiAiEngine.SHARP,
    val motionMode: AnimeJaNaiMotionMode = AnimeJaNaiMotionMode.CINEMA_48,
    val shaderStyle: AnimeJaNaiShaderStyle = AnimeJaNaiShaderStyle.CLEAN_LINES,
    val colorLook: AnimeJaNaiColorLook = AnimeJaNaiColorLook.CINEMA,
    val chromaCleanupEnabled: Boolean = true,
    val defaultSlot: Int = 6,
    val debandEnabled: Boolean = true,
    val staticGrainEnabled: Boolean = false,
    val oledSdrMode: AnimeJaNaiOledSdrMode = AnimeJaNaiOledSdrMode.POWER22_SDR,
    val oledTargetPeakNits: Int = 400,
    val hdrExpansionToneMapper: AnimeJaNaiHdrToneMapper = AnimeJaNaiHdrToneMapper.SPLINE,
    val preserveAssTypesetting: Boolean = true,
    val pipAutoBypass: Boolean = true,
    val skipVsrOn4k: Boolean = true,
    val skipVsrOnHdr: Boolean = true,
    val slot4UsePerformanceFallback: Boolean = false,
    val sdTwoStageUpscale: Boolean = true,
    val customModel: AnimeJaNaiUpscaleModel = AnimeJaNaiUpscaleModel.V3_1_SHARP,
    val customTemporalFix: AnimeJaNaiTemporalFix = AnimeJaNaiTemporalFix.S1,
    val customRifeFactor: AnimeJaNaiRifeFactor = AnimeJaNaiRifeFactor.X2,
    val customRifeSceneThreshold: Double = 0.150,
    val statsHudVisible: Boolean = false,
    val perSeriesOverrides: Map<String, DesktopVideoPipeline> = emptyMap(),
) {
    val activeLookPreset: AnimeJaNaiLookPreset?
        get() = AnimeJaNaiLookPreset.entries.firstOrNull {
            it.aiEngine == aiEngine && it.shaderStyle == shaderStyle && it.colorLook == colorLook
        }

    fun resolvedSlot(): Int = resolveSlot(aiEngine, motionMode)

    companion object {
        fun resolveSlot(engine: AnimeJaNaiAiEngine, motion: AnimeJaNaiMotionMode): Int = when (engine) {
            AnimeJaNaiAiEngine.NATURAL -> when (motion) {
                AnimeJaNaiMotionMode.NATIVE_24 -> 1
                AnimeJaNaiMotionMode.CINEMA_48 -> 2
                AnimeJaNaiMotionMode.SMOOTH_60 -> 3
                AnimeJaNaiMotionMode.ULTRA_120 -> 4
            }
            AnimeJaNaiAiEngine.SHARP -> when (motion) {
                AnimeJaNaiMotionMode.NATIVE_24 -> 5
                AnimeJaNaiMotionMode.CINEMA_48 -> 6
                AnimeJaNaiMotionMode.SMOOTH_60 -> 7
                AnimeJaNaiMotionMode.ULTRA_120 -> 8
            }
            AnimeJaNaiAiEngine.SUPERSAMPLE_6K -> ANIME_JANAI_SUPERSAMPLE_6K_SLOT
            AnimeJaNaiAiEngine.OFF -> when (motion) {
                AnimeJaNaiMotionMode.NATIVE_24 -> 0
                AnimeJaNaiMotionMode.CINEMA_48 -> 9
                AnimeJaNaiMotionMode.SMOOTH_60 -> 10
                AnimeJaNaiMotionMode.ULTRA_120 -> 11
            }
            AnimeJaNaiAiEngine.CUSTOM -> ANIME_JANAI_CUSTOM_SLOT
        }

        internal fun migrateLegacyV1Slot(legacySlot: Int): Triple<AnimeJaNaiAiEngine, AnimeJaNaiMotionMode, AnimeJaNaiShaderStyle> =
            when (legacySlot) {
                0 -> Triple(AnimeJaNaiAiEngine.OFF, AnimeJaNaiMotionMode.NATIVE_24, AnimeJaNaiShaderStyle.NONE)
                1 -> Triple(AnimeJaNaiAiEngine.NATURAL, AnimeJaNaiMotionMode.NATIVE_24, AnimeJaNaiShaderStyle.NONE)
                2 -> Triple(AnimeJaNaiAiEngine.SHARP, AnimeJaNaiMotionMode.NATIVE_24, AnimeJaNaiShaderStyle.NONE)
                3 -> Triple(AnimeJaNaiAiEngine.NATURAL, AnimeJaNaiMotionMode.CINEMA_48, AnimeJaNaiShaderStyle.NONE)
                4 -> Triple(AnimeJaNaiAiEngine.NATURAL, AnimeJaNaiMotionMode.ULTRA_120, AnimeJaNaiShaderStyle.NONE)
                5 -> Triple(AnimeJaNaiAiEngine.SHARP, AnimeJaNaiMotionMode.CINEMA_48, AnimeJaNaiShaderStyle.NONE)
                6 -> Triple(AnimeJaNaiAiEngine.CUSTOM, AnimeJaNaiMotionMode.NATIVE_24, AnimeJaNaiShaderStyle.NONE)
                else -> Triple(AnimeJaNaiAiEngine.SHARP, AnimeJaNaiMotionMode.CINEMA_48, AnimeJaNaiShaderStyle.CLEAN_LINES)
            }
    }
}

@Serializable
internal data class DesktopVideoSessionConfig(
    val pipeline: String = DesktopVideoPipeline.STANDARD_RTX.wireValue,
    val desiredSlot: Int = 6,
    val ajiLibPath: String = "",
    val confPath: String = "",
    val modelDir: String = "",
    val rifeModelDir: String = "",
    val trtexecPath: String = "",
    val statsLogPath: String = "",
    val shaderDir: String = "",
    val lumaShaderPath: String = "",
    val chromaShaderPath: String = "",
    val vulkanDevice: String = "",
    val debandEnabled: Boolean = true,
    val staticGrainEnabled: Boolean = false,
    val chromaCleanupEnabled: Boolean = true,
    val shaderStyle: String = AnimeJaNaiShaderStyle.CLEAN_LINES.wireValue,
    val colorLook: String = AnimeJaNaiColorLook.CINEMA.wireValue,
    val oledSdrMode: String = AnimeJaNaiOledSdrMode.POWER22_SDR.wireValue,
    val oledTargetPeakNits: Int = 400,
    val hdrExpansionToneMapper: String = AnimeJaNaiHdrToneMapper.SPLINE.wireValue,
    val preserveAssTypesetting: Boolean = true,
    val pipAutoBypass: Boolean = true,
    val skipVsrOn4k: Boolean = true,
    val skipVsrOnHdr: Boolean = true,
    val initialStatsHudVisible: Boolean = false,
) {
    fun toJson(): String = sessionJson.encodeToString(this)

    companion object {
        private val sessionJson = Json { encodeDefaults = true }
    }
}

internal object AnimeJaNaiSettingsRepository {
    private const val STORE_NAME = "nuvio_animejanai"
    private const val CURRENT_SCHEMA_VERSION = 3

    private const val KEY_SCHEMA_VERSION = "settings_schema_version"
    private const val KEY_ROUTING_MODE = "routing_mode"
    private const val KEY_AI_ENGINE = "ai_engine"
    private const val KEY_MOTION_MODE = "motion_mode"
    private const val KEY_SHADER_STYLE = "shader_style"
    private const val KEY_COLOR_LOOK = "color_look"
    private const val KEY_CHROMA_CLEANUP = "chroma_cleanup_enabled"
    private const val KEY_DEFAULT_SLOT = "default_slot"
    private const val KEY_DEBAND = "deband_enabled"
    private const val KEY_STATIC_GRAIN = "static_grain_enabled"
    private const val KEY_OLED_SDR_MODE = "oled_sdr_mode"
    private const val KEY_OLED_PEAK_NITS = "oled_target_peak_nits"
    private const val KEY_HDR_TONE_MAPPER = "hdr_expansion_tone_mapper"
    private const val KEY_PRESERVE_ASS = "preserve_ass_typesetting"
    private const val KEY_PIP_AUTO_BYPASS = "pip_auto_bypass"
    private const val KEY_SKIP_VSR_4K = "skip_vsr_on_4k"
    private const val KEY_SKIP_VSR_HDR = "skip_vsr_on_hdr"
    private const val KEY_SLOT4_PERF_FALLBACK = "slot4_perf_fallback"
    private const val KEY_SD_TWO_STAGE = "sd_two_stage_upscale"
    private const val KEY_CUSTOM_MODEL = "custom_model"
    private const val KEY_CUSTOM_TFIX = "custom_temporal_fix"
    private const val KEY_CUSTOM_RIFE = "custom_rife_factor"
    private const val KEY_CUSTOM_RIFE_SCD = "custom_rife_scene_threshold"
    private const val KEY_STATS_HUD = "stats_hud_visible"
    private const val KEY_SERIES_OVERRIDES = "per_series_overrides"

    private val json = Json { ignoreUnknownKeys = true }
    private val store by lazy { DesktopStorage.store(STORE_NAME) }

    @Volatile
    private var pre24pLockedMotionMode: AnimeJaNaiMotionMode? = null

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<AnimeJaNaiSettingsState> = _state.asStateFlow()

    val isSupportedHost: Boolean
        get() = DesktopHostOs.current == DesktopHostOs.WINDOWS

    fun resolveSlot(engine: AnimeJaNaiAiEngine, motion: AnimeJaNaiMotionMode): Int =
        AnimeJaNaiSettingsState.resolveSlot(engine, motion)

    fun presetCatalog(displayRefreshHz: Int, supportsNativeFp8: Boolean = true): List<AnimeJaNaiPresetInfo> {
        val highFps = if (displayRefreshHz in 135..170) "72 fps (3x)" else "120 fps (5x)"
        val highModelLabel = when {
            displayRefreshHz in 135..170 -> "Balanced FP16"
            supportsNativeFp8 -> "Perf FP8"
            else -> "Perf FP16"
        }
        return listOf(
            AnimeJaNaiPresetInfo(0, "AI Off", "Direct pass-through"),
            AnimeJaNaiPresetInfo(1, "Natural · 24 fps", "V3.1 Natural FP16 + TemporalFix s1"),
            AnimeJaNaiPresetInfo(2, "Natural · 48 fps", "V3.1 Natural FP16 + TemporalFix s1 -> 4K RIFE 2x"),
            AnimeJaNaiPresetInfo(3, "Natural · 60 fps", "Source RIFE 2.5x -> V3.1 Natural FP16"),
            AnimeJaNaiPresetInfo(4, "Natural · $highFps", "Source RIFE -> V3.1 Natural $highModelLabel"),
            AnimeJaNaiPresetInfo(5, "Sharp · 24 fps", "V3.1 Sharp FP16 + TemporalFix s2"),
            AnimeJaNaiPresetInfo(6, "Sharp · 48 fps", "V3.1 Sharp FP16 + TemporalFix s2 -> 4K RIFE 2x"),
            AnimeJaNaiPresetInfo(7, "Sharp · 60 fps", "Source RIFE 2.5x -> V3.1 Sharp FP16"),
            AnimeJaNaiPresetInfo(8, "Sharp · $highFps", "Source RIFE -> V3.1 Sharp $highModelLabel"),
            AnimeJaNaiPresetInfo(9, "RIFE Only · 48 fps", "Source RIFE 2x (no AI upscale)"),
            AnimeJaNaiPresetInfo(10, "RIFE Only · 60 fps", "Source RIFE 2.5x (no AI upscale)"),
            AnimeJaNaiPresetInfo(11, "RIFE Only · $highFps", "Source RIFE (no AI upscale)"),
            AnimeJaNaiPresetInfo(12, "Custom Slot 12", "User-configured model, TemporalFix, and RIFE"),
            AnimeJaNaiPresetInfo(13, "6K Restore · 24 fps", "TemporalFix s2 -> 810p -> 6K 2-stage V3.1 Sharp FP16 (5K on 720p)"),
        )
    }

    fun update(transform: (AnimeJaNaiSettingsState) -> AnimeJaNaiSettingsState) {
        val prev = _state.value
        val rawNext = transform(prev)
        // Clear any remembered pre-24p-locked motion if user explicitly changed motion or manually left a 24p-locked look.
        val prevWasLocked = prev.activeLookPreset?.isNative24Locked == true
        val nextIsLocked = rawNext.activeLookPreset?.isNative24Locked == true
        if (rawNext.motionMode != prev.motionMode || (prevWasLocked && !nextIsLocked)) {
            pre24pLockedMotionMode = null
        }
        // Guardrails:
        // 1. Never stack the full 11-pass Anime4K shader pipeline on top of AI upscaling.
        // 2. 6K Restore is a 24 fps mode:
        //    - Entering 6K switches motion to 24 fps automatically.
        //    - Explicitly picking 48/60/120 fps while in 6K steps cleanly to 4K Sharp AI (keeping shader style).
        var guardedEngine = rawNext.aiEngine
        var guardedStyle = rawNext.shaderStyle
        var guardedMotion = rawNext.motionMode

        if (guardedStyle == AnimeJaNaiShaderStyle.ANIME4K &&
            prev.shaderStyle != AnimeJaNaiShaderStyle.ANIME4K
        ) {
            guardedEngine = AnimeJaNaiAiEngine.OFF
        } else if (guardedStyle == AnimeJaNaiShaderStyle.ANIME4K &&
            guardedEngine != AnimeJaNaiAiEngine.OFF
        ) {
            guardedStyle = AnimeJaNaiShaderStyle.CLEAN_LINES
        }

        val entered6k = guardedEngine == AnimeJaNaiAiEngine.SUPERSAMPLE_6K &&
            prev.aiEngine != AnimeJaNaiAiEngine.SUPERSAMPLE_6K

        if (entered6k) {
            guardedMotion = AnimeJaNaiMotionMode.NATIVE_24
        } else if (guardedEngine == AnimeJaNaiAiEngine.SUPERSAMPLE_6K &&
            guardedMotion != AnimeJaNaiMotionMode.NATIVE_24
        ) {
            guardedEngine = AnimeJaNaiAiEngine.SHARP
        }

        val resolvedSlot = resolveSlot(guardedEngine, guardedMotion).coerceIn(0, ANIME_JANAI_MAX_SLOT)
        val normalized = rawNext.copy(
            aiEngine = guardedEngine,
            motionMode = guardedMotion,
            shaderStyle = guardedStyle,
            defaultSlot = resolvedSlot,
            oledTargetPeakNits = rawNext.oledTargetPeakNits.coerceIn(250, 1500),
            customRifeSceneThreshold = rawNext.customRifeSceneThreshold.coerceIn(0.05, 0.50),
        )
        _state.value = normalized
        saveState(normalized)
    }

    fun applyLookPreset(preset: AnimeJaNaiLookPreset) {
        val prev = _state.value
        val wasLocked = prev.activeLookPreset?.isNative24Locked == true
        val targetLocked = preset.isNative24Locked
        val preservedMemory = if (wasLocked && targetLocked) pre24pLockedMotionMode else null
        val rememberedToRestore = if (wasLocked &&
            !targetLocked &&
            prev.motionMode == AnimeJaNaiMotionMode.NATIVE_24
        ) {
            pre24pLockedMotionMode
        } else {
            null
        }
        val rememberForLock = if (!wasLocked &&
            targetLocked &&
            prev.motionMode != AnimeJaNaiMotionMode.NATIVE_24
        ) {
            prev.motionMode
        } else {
            null
        }
        update { cur ->
            val nextMotion = when {
                targetLocked -> AnimeJaNaiMotionMode.NATIVE_24
                rememberedToRestore != null -> rememberedToRestore
                else -> cur.motionMode
            }
            cur.copy(
                aiEngine = preset.aiEngine,
                motionMode = nextMotion,
                shaderStyle = preset.shaderStyle,
                colorLook = preset.colorLook,
            )
        }
        when {
            rememberForLock != null -> pre24pLockedMotionMode = rememberForLock
            preservedMemory != null -> pre24pLockedMotionMode = preservedMemory
            rememberedToRestore != null -> pre24pLockedMotionMode = null
        }
    }

    fun setSeriesOverride(seriesKey: String, pipeline: DesktopVideoPipeline?) {
        val cleanKey = seriesKey.trim()
        if (cleanKey.isEmpty()) return
        update { current ->
            val updated = current.perSeriesOverrides.toMutableMap()
            if (pipeline == null) {
                updated.remove(cleanKey)
            } else {
                updated[cleanKey] = pipeline
            }
            current.copy(perSeriesOverrides = updated)
        }
    }

    internal fun migrateLegacyV1Slot(legacySlot: Int): Triple<AnimeJaNaiAiEngine, AnimeJaNaiMotionMode, AnimeJaNaiShaderStyle> =
        AnimeJaNaiSettingsState.migrateLegacyV1Slot(legacySlot)

    private fun loadState(): AnimeJaNaiSettingsState {
        if (!isSupportedHost) return AnimeJaNaiSettingsState()
        return runCatching {
            val schemaVersion = store.getString(KEY_SCHEMA_VERSION)?.toIntOrNull()
            val hasAnyLegacyKey = store.getString(KEY_DEFAULT_SLOT) != null || store.getString(KEY_ROUTING_MODE) != null
            val overridesRaw = store.getString(KEY_SERIES_OVERRIDES).orEmpty()
            val overrides = if (overridesRaw.isBlank()) {
                emptyMap()
            } else {
                runCatching {
                    json.decodeFromString<Map<String, String>>(overridesRaw)
                        .mapValues { (_, wire) -> DesktopVideoPipeline.fromWire(wire) }
                }.getOrDefault(emptyMap())
            }

            if (schemaVersion == null && !hasAnyLegacyKey) {
                val fresh = AnimeJaNaiSettingsState()
                saveState(fresh)
                return@runCatching fresh
            }

            if ((schemaVersion ?: 1) < 2) {
                val legacySlot = store.getString(KEY_DEFAULT_SLOT)?.toIntOrNull() ?: 5
                val (engine, motion, style) = migrateLegacyV1Slot(legacySlot)
                val customRife = AnimeJaNaiRifeFactor.fromKey(store.getString(KEY_CUSTOM_RIFE))
                val effMotion = if (engine == AnimeJaNaiAiEngine.CUSTOM) {
                    AnimeJaNaiMotionMode.fromRifeFactor(customRife)
                } else {
                    motion
                }
                val migrated = AnimeJaNaiSettingsState(
                    routingMode = AnimeJaNaiRoutingMode.fromKey(store.getString(KEY_ROUTING_MODE)),
                    aiEngine = engine,
                    motionMode = effMotion,
                    shaderStyle = style,
                    colorLook = AnimeJaNaiColorLook.REFERENCE,
                    chromaCleanupEnabled = true,
                    defaultSlot = resolveSlot(engine, effMotion),
                    debandEnabled = store.getString(KEY_DEBAND)?.toBooleanStrictOrNull() ?: true,
                    staticGrainEnabled = false,
                    oledSdrMode = AnimeJaNaiOledSdrMode.POWER22_SDR,
                    oledTargetPeakNits = 400,
                    hdrExpansionToneMapper = AnimeJaNaiHdrToneMapper.SPLINE,
                    preserveAssTypesetting = store.getString(KEY_PRESERVE_ASS)?.toBooleanStrictOrNull() ?: true,
                    pipAutoBypass = store.getString(KEY_PIP_AUTO_BYPASS)?.toBooleanStrictOrNull() ?: true,
                    skipVsrOn4k = store.getString(KEY_SKIP_VSR_4K)?.toBooleanStrictOrNull() ?: true,
                    skipVsrOnHdr = store.getString(KEY_SKIP_VSR_HDR)?.toBooleanStrictOrNull() ?: true,
                    slot4UsePerformanceFallback = store.getString(KEY_SLOT4_PERF_FALLBACK)?.toBooleanStrictOrNull() ?: false,
                    sdTwoStageUpscale = store.getString(KEY_SD_TWO_STAGE)?.toBooleanStrictOrNull() ?: true,
                    customModel = AnimeJaNaiUpscaleModel.fromModelName(store.getString(KEY_CUSTOM_MODEL)),
                    customTemporalFix = AnimeJaNaiTemporalFix.fromKey(store.getString(KEY_CUSTOM_TFIX)),
                    customRifeFactor = customRife,
                    customRifeSceneThreshold = (store.getString(KEY_CUSTOM_RIFE_SCD)?.toDoubleOrNull() ?: 0.150).coerceIn(0.05, 0.50),
                    statsHudVisible = store.getString(KEY_STATS_HUD)?.toBooleanStrictOrNull() ?: false,
                    perSeriesOverrides = overrides,
                )
                saveState(migrated)
                return@runCatching migrated
            }

            val rawAiEngine = AnimeJaNaiAiEngine.fromWire(store.getString(KEY_AI_ENGINE))
            val rawMotionMode = AnimeJaNaiMotionMode.fromWire(store.getString(KEY_MOTION_MODE))
            val shaderStyle = AnimeJaNaiShaderStyle.fromWire(store.getString(KEY_SHADER_STYLE))
            val aiEngine = if (shaderStyle == AnimeJaNaiShaderStyle.ANIME4K) AnimeJaNaiAiEngine.OFF else rawAiEngine
            val motionMode = if (aiEngine == AnimeJaNaiAiEngine.SUPERSAMPLE_6K) {
                AnimeJaNaiMotionMode.NATIVE_24
            } else {
                rawMotionMode
            }
            val colorLook = AnimeJaNaiColorLook.fromWire(store.getString(KEY_COLOR_LOOK))
            val rawOledMode = AnimeJaNaiOledSdrMode.fromWire(store.getString(KEY_OLED_SDR_MODE))
            // v2 -> v3 upgrade: reset previously migrated blown-out HDR_EXPANSION to safe Pure 2.2 Blacks;
            // fixed HDR Boost (with Windows SDR reference white) stays one click away.
            val upgradedOledMode = if ((schemaVersion ?: 2) < CURRENT_SCHEMA_VERSION &&
                rawOledMode == AnimeJaNaiOledSdrMode.HDR_EXPANSION
            ) {
                AnimeJaNaiOledSdrMode.POWER22_SDR
            } else {
                rawOledMode
            }
            val loaded = AnimeJaNaiSettingsState(
                routingMode = AnimeJaNaiRoutingMode.fromKey(store.getString(KEY_ROUTING_MODE)),
                aiEngine = aiEngine,
                motionMode = motionMode,
                shaderStyle = shaderStyle,
                colorLook = colorLook,
                chromaCleanupEnabled = store.getString(KEY_CHROMA_CLEANUP)?.toBooleanStrictOrNull() ?: true,
                defaultSlot = resolveSlot(aiEngine, motionMode),
                debandEnabled = store.getString(KEY_DEBAND)?.toBooleanStrictOrNull() ?: true,
                staticGrainEnabled = store.getString(KEY_STATIC_GRAIN)?.toBooleanStrictOrNull() ?: false,
                oledSdrMode = upgradedOledMode,
                oledTargetPeakNits = (store.getString(KEY_OLED_PEAK_NITS)?.toIntOrNull() ?: 400).coerceIn(250, 1500),
                hdrExpansionToneMapper = AnimeJaNaiHdrToneMapper.fromWire(store.getString(KEY_HDR_TONE_MAPPER)),
                preserveAssTypesetting = store.getString(KEY_PRESERVE_ASS)?.toBooleanStrictOrNull() ?: true,
                pipAutoBypass = store.getString(KEY_PIP_AUTO_BYPASS)?.toBooleanStrictOrNull() ?: true,
                skipVsrOn4k = store.getString(KEY_SKIP_VSR_4K)?.toBooleanStrictOrNull() ?: true,
                skipVsrOnHdr = store.getString(KEY_SKIP_VSR_HDR)?.toBooleanStrictOrNull() ?: true,
                slot4UsePerformanceFallback = store.getString(KEY_SLOT4_PERF_FALLBACK)?.toBooleanStrictOrNull() ?: false,
                sdTwoStageUpscale = store.getString(KEY_SD_TWO_STAGE)?.toBooleanStrictOrNull() ?: true,
                customModel = AnimeJaNaiUpscaleModel.fromModelName(store.getString(KEY_CUSTOM_MODEL)),
                customTemporalFix = AnimeJaNaiTemporalFix.fromKey(store.getString(KEY_CUSTOM_TFIX)),
                customRifeFactor = AnimeJaNaiRifeFactor.fromKey(store.getString(KEY_CUSTOM_RIFE)),
                customRifeSceneThreshold = (store.getString(KEY_CUSTOM_RIFE_SCD)?.toDoubleOrNull() ?: 0.150).coerceIn(0.05, 0.50),
                statsHudVisible = store.getString(KEY_STATS_HUD)?.toBooleanStrictOrNull() ?: false,
                perSeriesOverrides = overrides,
            )
            if ((schemaVersion ?: 2) < CURRENT_SCHEMA_VERSION) {
                saveState(loaded)
            }
            loaded
        }.getOrDefault(AnimeJaNaiSettingsState())
    }

    private fun saveState(state: AnimeJaNaiSettingsState) {
        if (!isSupportedHost) return
        runCatching {
            store.putString(KEY_ROUTING_MODE, state.routingMode.key)
            store.putString(KEY_AI_ENGINE, state.aiEngine.wireValue)
            store.putString(KEY_MOTION_MODE, state.motionMode.wireValue)
            store.putString(KEY_SHADER_STYLE, state.shaderStyle.wireValue)
            store.putString(KEY_COLOR_LOOK, state.colorLook.wireValue)
            store.putString(KEY_CHROMA_CLEANUP, state.chromaCleanupEnabled.toString())
            store.putString(KEY_DEFAULT_SLOT, state.defaultSlot.toString())
            store.putString(KEY_DEBAND, state.debandEnabled.toString())
            store.putString(KEY_STATIC_GRAIN, state.staticGrainEnabled.toString())
            store.putString(KEY_OLED_SDR_MODE, state.oledSdrMode.wireValue)
            store.putString(KEY_OLED_PEAK_NITS, state.oledTargetPeakNits.toString())
            store.putString(KEY_HDR_TONE_MAPPER, state.hdrExpansionToneMapper.wireValue)
            store.putString(KEY_PRESERVE_ASS, state.preserveAssTypesetting.toString())
            store.putString(KEY_PIP_AUTO_BYPASS, state.pipAutoBypass.toString())
            store.putString(KEY_SKIP_VSR_4K, state.skipVsrOn4k.toString())
            store.putString(KEY_SKIP_VSR_HDR, state.skipVsrOnHdr.toString())
            store.putString(KEY_SLOT4_PERF_FALLBACK, state.slot4UsePerformanceFallback.toString())
            store.putString(KEY_SD_TWO_STAGE, state.sdTwoStageUpscale.toString())
            store.putString(KEY_CUSTOM_MODEL, state.customModel.modelName)
            store.putString(KEY_CUSTOM_TFIX, state.customTemporalFix.key)
            store.putString(KEY_CUSTOM_RIFE, state.customRifeFactor.key)
            store.putString(KEY_CUSTOM_RIFE_SCD, state.customRifeSceneThreshold.toString())
            store.putString(KEY_STATS_HUD, state.statsHudVisible.toString())
            val overridesJson = json.encodeToString(state.perSeriesOverrides.mapValues { (_, v) -> v.wireValue })
            store.putString(KEY_SERIES_OVERRIDES, overridesJson)
            // Write schema version marker LAST after all migrated fields are persisted.
            store.putString(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION.toString())
        }
    }
}
