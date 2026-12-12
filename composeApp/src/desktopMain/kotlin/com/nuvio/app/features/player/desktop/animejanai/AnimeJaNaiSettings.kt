package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.player.desktop.DesktopHostOs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val ANIME_JANAI_MAX_SLOT = 17
internal const val ANIME_JANAI_CUSTOM_SLOT = 12
internal const val ANIME_JANAI_SUPERSAMPLE_6K_SLOT = 13
internal const val ANIME_JANAI_SUPERSAMPLE_6K_48_SLOT = 14
internal const val ANIME_JANAI_SUPERSAMPLE_6K_60_SLOT = 15
internal const val ANIME_JANAI_DEEP_REMASTER_6K_SLOT = 16
internal const val ANIME_JANAI_DEEP_REMASTER_6K_48_SLOT = 17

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
        "V3.1 Sharp 4K",
        "Fast, crisp 4K AI upscaling (full 16-bit 4:4:4 output) built for all frame rates up to 120 fps.",
    ),
    SUPERSAMPLE_6K(
        "SUPERSAMPLE_6K",
        "Eye Candy 6K",
        "Dual-stage 6K neural upscaling (IllustrationJaNai V3 Denoise -> V3.1 Sharp at 5760x3240) downscaled cleanly to 4K for spotless liquid cel fills and ultra-clean lines at 24, 48, or 60 fps.",
    ),
    DEEP_REMASTER_6K(
        "DEEP_REMASTER_6K",
        "Deep Remaster 6K",
        "Restores fine detail with TemporalFix, APISR and Sharp Balanced. Optional 2× motion runs after reconstruction.",
    ),
    OFF(
        "OFF",
        "Shaders / Off",
        "Skips CUDA AI upscaling so ArtCNN GPU shaders or the original video run directly (motion smoothing still works).",
    ),
    CUSTOM(
        "CUSTOM",
        "Custom Slot 12",
        "Uses your custom model, TemporalFix, and RIFE configuration from the Advanced section.",
    );

    companion object {
        fun fromWire(value: String?): AnimeJaNaiAiEngine =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: SUPERSAMPLE_6K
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
        "Doubles the source frame rate. Deep Remaster keeps all restoration stages at full quality.",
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

    fun supports(engine: AnimeJaNaiAiEngine): Boolean =
        engine != AnimeJaNaiAiEngine.DEEP_REMASTER_6K || this == NATIVE_24 || this == CINEMA_48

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
        "No line thinning, depth sculpting, or glow — pure neural upscaling only.",
    ),
    EYE_CANDY(
        "EYE_CANDY",
        "Eye Candy",
        "Triple multi-scale whisper-thinning (zero thick ink darkening), edge-stopping 4K depth sculpting, and clean selective optical glow for bright highlights.",
    ),
    KAI_GLOW(
        "KAI_GLOW",
        "Kai Glow",
        "Smooths quiet patches of color and spreads soft light around highlights while protecting fine ink.",
    ),
    KAI_INK(
        "KAI_INK",
        "Kai Ink",
        "Adds definition along drawn contours and keeps the soft light of Kai Glow.",
    ),
    KAI_HQ(
        "KAI_HQ",
        "Kai HQ",
        "Uses the classic Anime4K HQ shader chain in place of AI upscaling.",
    ),
    CRISP_SILK(
        "CRISP_SILK",
        "Crisp Silk",
        "Triple multi-scale whisper-thinning and 4K depth sculpting with zero light glow — ultra-sleek modern lines and spotless cel surfaces.",
    ),
    ARTCNN(
        "ARTCNN",
        "ArtCNN GPU",
        "Modern ArtCNN neural GPU upscaler + triple whisper-thinning, 4K depth sculpting, and selective glow. Switches CUDA AI off so it runs cleanly on any GPU.",
    );

    val upscalesFromSource: Boolean
        get() = this == ARTCNN || this == KAI_HQ

    companion object {
        fun fromWire(value: String?): AnimeJaNaiShaderStyle = when (value?.uppercase()) {
            "NONE" -> NONE
            "EYE_CANDY", "CLEAN_LINES" -> EYE_CANDY
            "KAI_GLOW" -> KAI_GLOW
            "KAI_INK" -> KAI_INK
            "KAI_HQ" -> KAI_HQ
            "CRISP_SILK", "LINES_ONLY" -> CRISP_SILK
            "ARTCNN", "ANIME4K" -> ARTCNN
            else -> EYE_CANDY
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
        "Cinema OLED",
        "Perceptual OKLab 4K OLED mastering: deep sleek blacks, clean luminous midtones, richer color depth, and protected natural skin tones.",
    ),
    KAI(
        "KAI",
        "Kai",
        "Classic Kai contrast and color. Highlight HDR keeps the original brightness curve.",
    ),
    DEEP_CONTRAST(
        "DEEP_CONTRAST",
        "Deep Contrast",
        "Deeper ink shadow curve layered onto Cinema OLED for bold, moody high-contrast anime.",
    ),
    VIVID_OLED(
        "VIVID_OLED",
        "Vivid OLED",
        "Perceptual OKLab high-vibrancy OLED mastering with jewel-toned shadow richness and natural skin protection.",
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
    KAI_GLOW_6K(
        key = "kai_glow_6k",
        shortcutNumber = 1,
        nameLabel = "Kai Glow 6K",
        badge = "Soft light",
        summary = "Deep Remaster with smooth color and soft light around highlights",
        tooltip = "Uses the original palette. Softens uneven color inside shapes while keeping fine outlines and shadows clear.",
        aiEngine = AnimeJaNaiAiEngine.DEEP_REMASTER_6K,
        shaderStyle = AnimeJaNaiShaderStyle.KAI_GLOW,
        colorLook = AnimeJaNaiColorLook.REFERENCE,
    ),
    DEEP_REMASTER_6K(
        key = "deep_remaster_6k",
        shortcutNumber = 2,
        nameLabel = "Deep Remaster 6K",
        badge = "Cinema",
        summary = "The original Deep Remaster with Cinema OLED color",
        tooltip = "Restores fine details in soft releases and adds the original Eye Candy polish and Cinema color at native speed.",
        aiEngine = AnimeJaNaiAiEngine.DEEP_REMASTER_6K,
        shaderStyle = AnimeJaNaiShaderStyle.EYE_CANDY,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    DEEP_NEUTRAL_6K(
        key = "deep_neutral_6k",
        shortcutNumber = 3,
        nameLabel = "Deep Neutral 6K",
        badge = "Studio color",
        summary = "Deep Remaster with Eye Candy polish and Reference color",
        tooltip = "Keeps the original palette with the same fine detail and restrained glow as Deep Remaster. Starts at native speed.",
        aiEngine = AnimeJaNaiAiEngine.DEEP_REMASTER_6K,
        shaderStyle = AnimeJaNaiShaderStyle.EYE_CANDY,
        colorLook = AnimeJaNaiColorLook.REFERENCE,
    ),
    KAI_INK_6K(
        key = "kai_ink_6k",
        shortcutNumber = 4,
        nameLabel = "Kai Ink 6K",
        badge = "Bold lines",
        summary = "Kai Glow with stronger ink around eyes, hair and outlines",
        tooltip = "Deepens drawn contours and brings out local detail while keeping the same studio colors and light as Kai Glow.",
        aiEngine = AnimeJaNaiAiEngine.DEEP_REMASTER_6K,
        shaderStyle = AnimeJaNaiShaderStyle.KAI_INK,
        colorLook = AnimeJaNaiColorLook.REFERENCE,
    ),
    REFERENCE(
        key = "reference",
        shortcutNumber = 5,
        nameLabel = "Reference",
        badge = "Pure AI",
        summary = "Natural 4K AI only · Original line weight & studio colors untouched",
        tooltip = "Faithful 4K restoration for films and classics. Keeps original line thickness, painted background texture, and studio colors untouched while cleaning softness and compression.",
        aiEngine = AnimeJaNaiAiEngine.NATURAL,
        shaderStyle = AnimeJaNaiShaderStyle.NONE,
        colorLook = AnimeJaNaiColorLook.REFERENCE,
    ),
    KAI_HQ(
        key = "kai_hq",
        shortcutNumber = 6,
        nameLabel = "Kai HQ",
        badge = "Anime4K",
        summary = "The classic Kai shader stack and color for comparison",
        tooltip = "Uses the eleven Anime4K HQ shaders directly on the source. Motion and HDR still use Nuvio’s player.",
        aiEngine = AnimeJaNaiAiEngine.OFF,
        shaderStyle = AnimeJaNaiShaderStyle.KAI_HQ,
        colorLook = AnimeJaNaiColorLook.KAI,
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
    ),

    // Existing saved looks stay available without crowding the quick choices.
    EYE_CANDY_6K(
        key = "eye_candy_6k",
        shortcutNumber = -1,
        nameLabel = "Eye Candy 6K",
        badge = "24–60 fps",
        summary = "6K Dual-AI · Razor-thin lines, sculpted depth & Cinema OLED (24–60 fps)",
        tooltip = "Flagship modern look: renders at 6K through IllustrationJaNai V3 Denoise + V3.1 Sharp, applies triple whisper-thinning with zero line darkening, 4K depth sculpting, selective glow, and perceptual OKLab OLED color. Runs smoothly at 24, 48, and 60 fps.",
        aiEngine = AnimeJaNaiAiEngine.SUPERSAMPLE_6K,
        shaderStyle = AnimeJaNaiShaderStyle.EYE_CANDY,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    EYE_CANDY_4K(
        key = "eye_candy_4k",
        shortcutNumber = -1,
        nameLabel = "Eye Candy 4K",
        badge = "4K · 120 fps",
        summary = "V3.1 Sharp 4K AI · Full Eye Candy polish up to 120 fps",
        tooltip = "Ultra-fast 4K daily driver with the exact same triple whisper-thinning, 4K depth sculpting, selective glow, and Cinema OLED mastering — tuned to fly cleanly at 48, 60, and 120 fps.",
        aiEngine = AnimeJaNaiAiEngine.SHARP,
        shaderStyle = AnimeJaNaiShaderStyle.EYE_CANDY,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    CRISP_STUDIO(
        key = "crisp_studio",
        shortcutNumber = -1,
        nameLabel = "Crisp Studio",
        badge = "Zero Glow",
        summary = "Sharp 4K AI · Razor-thin lines & 3D depth with zero optical glow",
        tooltip = "Clean, ultra-sleek modern linework and sculpted depth without any light bloom — ideal for clean modern anime at 24, 48, 60, or 120 fps.",
        aiEngine = AnimeJaNaiAiEngine.SHARP,
        shaderStyle = AnimeJaNaiShaderStyle.CRISP_SILK,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    ),
    ARTCNN_SHADERS(
        key = "artcnn_shaders",
        shortcutNumber = -1,
        nameLabel = "ArtCNN Shaders",
        badge = "GPU Only",
        summary = "Modern neural GPU shader + Eye Candy polish · Works on any GPU",
        tooltip = "Runs the modern ArtCNN neural GPU upscaler paired with triple whisper-thinning, 4K depth sculpting, and Cinema OLED without CUDA AI upscaling — lightweight and compatible with any GPU.",
        aiEngine = AnimeJaNaiAiEngine.OFF,
        shaderStyle = AnimeJaNaiShaderStyle.ARTCNN,
        colorLook = AnimeJaNaiColorLook.CINEMA,
    );

    val startsAtNativeSpeed: Boolean
        get() = this == ORIGINAL || this == DEEP_REMASTER_6K || this == DEEP_NEUTRAL_6K

    companion object {
        val featured = entries.filter { it.shortcutNumber >= 0 }

        fun fromKey(key: String?): AnimeJaNaiLookPreset? = when (key?.lowercase()) {
            "eye_candy_6k", "ultra_remaster" -> EYE_CANDY_6K
            "deep_remaster_6k", "restore_6k" -> DEEP_REMASTER_6K
            "eye_candy_4k" -> EYE_CANDY_4K
            "crisp_studio", "precision_4k" -> CRISP_STUDIO
            "reference" -> REFERENCE
            "artcnn_shaders", "anime4k_shaders" -> ARTCNN_SHADERS
            "original" -> ORIGINAL
            else -> entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
        }

        fun fromShortcut(number: Int): AnimeJaNaiLookPreset? =
            entries.firstOrNull { number >= 0 && it.shortcutNumber == number }
    }
}

internal enum class AnimeJaNaiUpscaleModel(val modelName: String, val label: String) {
    V3_1_NATURAL("2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16", "V3.1 Natural (Balanced)"),
    V3_1_SHARP("2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16", "V3.1 Sharp (Balanced)"),
    V3_1_PERFORMANCE("2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16", "V3.1 Natural (Performance)"),
    V3_1_SHARP_PERFORMANCE("2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16", "V3.1 Sharp (Performance)"),
    ILLUS_V3_DENOISE("2x_IllustrationJaNai_V3denoise_SPAN_S_30k_fp16", "IllustrationJaNai V3 Denoise (2x)"),
    APISR_2X("2x_APISR_RRDB_GAN_fp16", "APISR RRDB GAN (2x Classic Remaster)");

    companion object {
        const val SD_COMPACT_MODEL = "2x_AnimeJaNai_SD_V1beta34_Compact_1x3xHxW_dyn-HW_strong_fp16_op21_dynamo"
        val CORE_REQUIRED_MODELS = listOf(V3_1_NATURAL, V3_1_SHARP, V3_1_PERFORMANCE, V3_1_SHARP_PERFORMANCE)
        fun fromModelName(name: String?): AnimeJaNaiUpscaleModel =
            entries.firstOrNull { it.modelName == name } ?: V3_1_SHARP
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
    HDR_EXPANSION("HDR_EXPANSION", "Highlight HDR", "Highlight-only OLED HDR — keeps faces & dialogue calm SDR while fire, sunlight, and neon pop in HDR");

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
    val aiEngine: AnimeJaNaiAiEngine = AnimeJaNaiAiEngine.SUPERSAMPLE_6K,
    val motionMode: AnimeJaNaiMotionMode = AnimeJaNaiMotionMode.CINEMA_48,
    val shaderStyle: AnimeJaNaiShaderStyle = AnimeJaNaiShaderStyle.EYE_CANDY,
    val colorLook: AnimeJaNaiColorLook = AnimeJaNaiColorLook.CINEMA,
    val chromaCleanupEnabled: Boolean = true,
    val defaultSlot: Int = ANIME_JANAI_SUPERSAMPLE_6K_48_SLOT,
    val debandEnabled: Boolean = true,
    val staticGrainEnabled: Boolean = false,
    val oledSdrMode: AnimeJaNaiOledSdrMode = AnimeJaNaiOledSdrMode.POWER22_SDR,
    val oledTargetPeakNits: Int = 550,
    val hdrExpansionToneMapper: AnimeJaNaiHdrToneMapper = AnimeJaNaiHdrToneMapper.SPLINE,
    val preserveAssTypesetting: Boolean = true,
    val pipAutoBypass: Boolean = true,
    val skipVsrOn4k: Boolean = true,
    val skipVsrOnHdr: Boolean = true,
    val slot4UsePerformanceFallback: Boolean = false,
    val sdTwoStageUpscale: Boolean = true,
    val customModel: AnimeJaNaiUpscaleModel = AnimeJaNaiUpscaleModel.V3_1_SHARP,
    val customTemporalFix: AnimeJaNaiTemporalFix = AnimeJaNaiTemporalFix.S2,
    val customRifeFactor: AnimeJaNaiRifeFactor = AnimeJaNaiRifeFactor.X2,
    val customRifeSceneThreshold: Double = 0.150,
    val statsHudVisible: Boolean = false,
    val perSeriesOverrides: Map<String, DesktopVideoPipeline> = emptyMap(),
) {
    val activeLookPreset: AnimeJaNaiLookPreset?
        get() = AnimeJaNaiLookPreset.entries.firstOrNull {
            it.aiEngine == aiEngine && it.shaderStyle == shaderStyle && it.colorLook == colorLook &&
                (it != AnimeJaNaiLookPreset.ORIGINAL || motionMode == AnimeJaNaiMotionMode.NATIVE_24)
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
            AnimeJaNaiAiEngine.SUPERSAMPLE_6K -> when (motion) {
                AnimeJaNaiMotionMode.NATIVE_24 -> ANIME_JANAI_SUPERSAMPLE_6K_SLOT
                AnimeJaNaiMotionMode.CINEMA_48 -> ANIME_JANAI_SUPERSAMPLE_6K_48_SLOT
                AnimeJaNaiMotionMode.SMOOTH_60 -> ANIME_JANAI_SUPERSAMPLE_6K_60_SLOT
                AnimeJaNaiMotionMode.ULTRA_120 -> 8
            }
            AnimeJaNaiAiEngine.DEEP_REMASTER_6K -> when (motion) {
                AnimeJaNaiMotionMode.CINEMA_48 -> ANIME_JANAI_DEEP_REMASTER_6K_48_SLOT
                else -> ANIME_JANAI_DEEP_REMASTER_6K_SLOT
            }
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
                else -> Triple(AnimeJaNaiAiEngine.SUPERSAMPLE_6K, AnimeJaNaiMotionMode.CINEMA_48, AnimeJaNaiShaderStyle.EYE_CANDY)
            }
    }
}

@Serializable
internal data class DesktopVideoSessionConfig(
    val pipeline: String = DesktopVideoPipeline.STANDARD_RTX.wireValue,
    val desiredSlot: Int = ANIME_JANAI_SUPERSAMPLE_6K_48_SLOT,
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
    val shaderStyle: String = AnimeJaNaiShaderStyle.EYE_CANDY.wireValue,
    val colorLook: String = AnimeJaNaiColorLook.CINEMA.wireValue,
    val oledSdrMode: String = AnimeJaNaiOledSdrMode.POWER22_SDR.wireValue,
    val oledTargetPeakNits: Int = 550,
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
    private const val CURRENT_SCHEMA_VERSION = 4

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
    private var rememberedMotion: AnimeJaNaiMotionMode? = null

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
            AnimeJaNaiPresetInfo(13, "Eye Candy 6K · 24 fps", "TemporalFix s2 -> IllustrationJaNai V3 Denoise -> V3.1 Sharp 6K"),
            AnimeJaNaiPresetInfo(14, "Eye Candy 6K · 48 fps", "RIFE 2x -> IllustrationJaNai V3 Denoise -> V3.1 Sharp 6K"),
            AnimeJaNaiPresetInfo(15, "Eye Candy 6K · 60 fps", "RIFE 2.5x -> IllustrationJaNai V3 Denoise -> V3.1 Sharp 6K"),
            AnimeJaNaiPresetInfo(16, "Deep Remaster 6K · 24 fps", "TemporalFix s3 -> APISR GAN -> V3.1 Sharp 6K reconstruction"),
            AnimeJaNaiPresetInfo(17, "Deep Remaster 6K · 48 fps", "Full Deep Remaster followed by 2× RIFE"),
        )
    }

    fun update(transform: (AnimeJaNaiSettingsState) -> AnimeJaNaiSettingsState) {
        val prev = _state.value
        val rawNext = transform(prev)
        if (rawNext.motionMode != prev.motionMode ||
            (prev.activeLookPreset?.startsAtNativeSpeed == true && rawNext.activeLookPreset?.startsAtNativeSpeed != true)
        ) {
            rememberedMotion = null
        }
        // Source-resolution upscaling shaders never stack on top of CUDA upscaling.
        var guardedEngine = rawNext.aiEngine
        var guardedStyle = rawNext.shaderStyle
        var guardedMotion = rawNext.motionMode

        if (guardedStyle.upscalesFromSource &&
            prev.shaderStyle != guardedStyle
        ) {
            guardedEngine = AnimeJaNaiAiEngine.OFF
        } else if (guardedStyle.upscalesFromSource &&
            guardedEngine != AnimeJaNaiAiEngine.OFF
        ) {
            guardedStyle = AnimeJaNaiShaderStyle.EYE_CANDY
        }

        // Never change reconstruction engines to satisfy a motion request on Deep Remaster.
        if (!guardedMotion.supports(guardedEngine)) {
            guardedMotion = prev.motionMode.takeIf { it.supports(guardedEngine) } ?: AnimeJaNaiMotionMode.NATIVE_24
        }

        if (guardedEngine == AnimeJaNaiAiEngine.SUPERSAMPLE_6K &&
            guardedMotion == AnimeJaNaiMotionMode.ULTRA_120
        ) {
            guardedEngine = if (prev.aiEngine != AnimeJaNaiAiEngine.SUPERSAMPLE_6K) {
                guardedMotion = AnimeJaNaiMotionMode.SMOOTH_60
                AnimeJaNaiAiEngine.SUPERSAMPLE_6K
            } else {
                AnimeJaNaiAiEngine.SHARP
            }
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
        val previousChoice = if (prev.activeLookPreset?.startsAtNativeSpeed == true &&
            prev.motionMode == AnimeJaNaiMotionMode.NATIVE_24
        ) rememberedMotion ?: prev.motionMode else prev.motionMode
        val nextMotion = when {
            preset.startsAtNativeSpeed -> AnimeJaNaiMotionMode.NATIVE_24
            !previousChoice.supports(preset.aiEngine) -> AnimeJaNaiMotionMode.NATIVE_24
            else -> previousChoice
        }
        update { cur ->
            cur.copy(
                aiEngine = preset.aiEngine,
                motionMode = nextMotion,
                shaderStyle = preset.shaderStyle,
                colorLook = preset.colorLook,
            )
        }
        rememberedMotion = previousChoice.takeIf { preset.startsAtNativeSpeed }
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

            val rawSchema = schemaVersion ?: 2
            val rawAiEngine = AnimeJaNaiAiEngine.fromWire(store.getString(KEY_AI_ENGINE))
            val rawMotionMode = AnimeJaNaiMotionMode.fromWire(store.getString(KEY_MOTION_MODE))
            val rawShaderWire = store.getString(KEY_SHADER_STYLE)
            val shaderStyle = AnimeJaNaiShaderStyle.fromWire(rawShaderWire)
            // v3 -> v4 upgrade: migrate previous default (Sharp 4K + Clean Lines) smoothly to flagship Eye Candy 6K.
            val migratedEngine = if (rawSchema < 4 &&
                rawAiEngine == AnimeJaNaiAiEngine.SHARP &&
                (rawShaderWire.isNullOrBlank() || rawShaderWire.equals("CLEAN_LINES", ignoreCase = true))
            ) {
                AnimeJaNaiAiEngine.SUPERSAMPLE_6K
            } else {
                rawAiEngine
            }
            val aiEngine = if (shaderStyle.upscalesFromSource) AnimeJaNaiAiEngine.OFF else migratedEngine
            val motionMode = when {
                !rawMotionMode.supports(aiEngine) -> AnimeJaNaiMotionMode.NATIVE_24
                aiEngine == AnimeJaNaiAiEngine.SUPERSAMPLE_6K && rawMotionMode == AnimeJaNaiMotionMode.ULTRA_120 ->
                    AnimeJaNaiMotionMode.SMOOTH_60
                else -> rawMotionMode
            }
            val colorLook = AnimeJaNaiColorLook.fromWire(store.getString(KEY_COLOR_LOOK))
            val rawOledMode = AnimeJaNaiOledSdrMode.fromWire(store.getString(KEY_OLED_SDR_MODE))
            val upgradedOledMode = if (rawSchema < 3 &&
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
                oledTargetPeakNits = (store.getString(KEY_OLED_PEAK_NITS)?.toIntOrNull() ?: 550).coerceIn(250, 1500),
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
            if (rawSchema < CURRENT_SCHEMA_VERSION) {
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
