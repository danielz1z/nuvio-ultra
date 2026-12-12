package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import java.io.File
import java.nio.file.Path
import java.nio.file.Paths

internal data class AnimeJaNaiGpuCapabilities(
    val gpuName: String,
    val isNvidia: Boolean,
    val supportsNativeFp8: Boolean,
) {
    val kernelSummary: String
        get() = when {
            !isNvidia -> "No NVIDIA GPU detected (Standard playback only)"
            supportsNativeFp8 -> "Native Blackwell CUDA (FP16/FP8)"
            else -> "Native NVIDIA CUDA (FP16)"
        }

    companion object {
        private val BLACKWELL_REGEX = Regex("""(?i)\b(rtx\s*50\d\d|blackwell)\b""")

        fun fromGpuName(name: String): AnimeJaNaiGpuCapabilities {
            val clean = name.trim()
            val nvidia = clean.contains("NVIDIA", ignoreCase = true) ||
                clean.contains("GeForce", ignoreCase = true) ||
                clean.contains("RTX", ignoreCase = true) ||
                clean.contains("GTX", ignoreCase = true)
            val fp8 = nvidia && BLACKWELL_REGEX.containsMatchIn(clean)
            return AnimeJaNaiGpuCapabilities(
                gpuName = clean,
                isNvidia = nvidia,
                supportsNativeFp8 = fp8,
            )
        }
    }
}

internal data class AnimeJaNaiRuntimeStatus(
    val ready: Boolean,
    val runtimeRoot: File,
    val ajiLibFile: File,
    val confFile: File,
    val modelDir: File,
    val rifeModelDir: File,
    val trtexecFile: File,
    val statsLogFile: File,
    val shadersDir: File,
    val lumaShaderFile: File,
    val chromaShaderFile: File,
    val missingItems: List<String>,
    val preferredNvidiaGpu: String,
    val displayRefreshHz: Int,
    val hasTemporalFixS2: Boolean = false,
    val hasTemporalFixS3: Boolean = false,
    val hasApisrModel: Boolean = false,
    val hasIllusDenoiseModel: Boolean = false,
) {
    val gpuCapabilities: AnimeJaNaiGpuCapabilities
        get() = AnimeJaNaiGpuCapabilities.fromGpuName(preferredNvidiaGpu)
    fun toSessionConfig(
        pipeline: DesktopVideoPipeline,
        settings: AnimeJaNaiSettingsState,
        slotOverride: Int? = null,
    ): DesktopVideoSessionConfig =
        DesktopVideoSessionConfig(
            pipeline = if (pipeline == DesktopVideoPipeline.ANIME_JANAI && ready) {
                DesktopVideoPipeline.ANIME_JANAI.wireValue
            } else {
                DesktopVideoPipeline.STANDARD_RTX.wireValue
            },
            desiredSlot = (slotOverride ?: settings.resolvedSlot()).coerceIn(0, ANIME_JANAI_MAX_SLOT),
            ajiLibPath = ajiLibFile.toMpvPath(),
            confPath = confFile.toMpvPath(),
            modelDir = modelDir.toMpvPath(),
            rifeModelDir = rifeModelDir.toMpvPath(),
            trtexecPath = trtexecFile.takeIf(File::isFile)?.toMpvPath().orEmpty(),
            statsLogPath = statsLogFile.toMpvPath(),
            shaderDir = shadersDir.toMpvPath(),
            lumaShaderPath = lumaShaderFile.takeIf(File::isFile)?.toMpvPath().orEmpty(),
            chromaShaderPath = chromaShaderFile.takeIf(File::isFile)?.toMpvPath().orEmpty(),
            vulkanDevice = preferredNvidiaGpu,
            debandEnabled = settings.debandEnabled,
            staticGrainEnabled = settings.staticGrainEnabled,
            chromaCleanupEnabled = settings.chromaCleanupEnabled,
            shaderStyle = settings.shaderStyle.wireValue,
            colorLook = settings.colorLook.wireValue,
            oledSdrMode = settings.oledSdrMode.wireValue,
            oledTargetPeakNits = settings.oledTargetPeakNits,
            hdrExpansionToneMapper = settings.hdrExpansionToneMapper.wireValue,
            preserveAssTypesetting = settings.preserveAssTypesetting,
            pipAutoBypass = settings.pipAutoBypass,
            skipVsrOn4k = settings.skipVsrOn4k,
            skipVsrOnHdr = settings.skipVsrOnHdr,
            initialStatsHudVisible = settings.statsHudVisible,
        )
}

internal object AnimeJaNaiRuntimeProbe {
    @Volatile
    private var cachedNvidiaGpu: String? = null

    @Volatile
    private var bundledShadersSyncedForRoot: String? = null

    private val BUNDLED_SHADER_FILES = listOf(
        "CfL_Prediction.glsl",
        "Nuvio_SculptDepth_4K.glsl",
        "Nuvio_CinemaGlow_4K.glsl",
        "Nuvio_Kai_Glow.glsl",
        "Nuvio_OKLab_CinemaOLED_4K.glsl",
        "Nuvio_OKLab_VividOLED_4K.glsl",
        "Nuvio_SpecularHDR_OLED.glsl",
        "ArtCNN_C4F32_DN.glsl",
        "Nuvio_NLMeans_4K.glsl",
        "Nuvio_Clamp_Highlights_4K.glsl",
        "Nuvio_Thin_Clean_HQ.glsl",
        "Nuvio_Darken_Clean_HQ.glsl",
        "Nuvio_StaticGrain_Output.glsl",
        "nlmeans.glsl",
        "Anime4K_Clamp_Highlights.glsl",
        "Anime4K_Restore_CNN_VL.glsl",
        "Anime4K_Upscale_CNN_x2_VL.glsl",
        "Anime4K_Restore_CNN_M.glsl",
        "Anime4K_AutoDownscalePre_x2.glsl",
        "Anime4K_AutoDownscalePre_x4.glsl",
        "Anime4K_Upscale_CNN_x2_M.glsl",
        "Anime4K_Thin_HQ.glsl",
        "Anime4K_Thin_Fast.glsl",
        "Anime4K_Thin_VeryFast.glsl",
    )

    fun runtimeRoot(): Path {
        val override = System.getenv("NUVIO_ANIME_RUNTIME_ROOT")?.takeIf(String::isNotBlank)
        if (override != null) return Paths.get(override)
        val localAppData = System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)
        val base = localAppData?.let(Paths::get)
            ?: Paths.get(System.getProperty("user.home").orEmpty(), "AppData", "Local")
        return base.resolve("NuvioUltra").resolve("animejanai")
    }

    fun ensureBundledShadersExtracted(shadersDir: File) {
        val rootKey = shadersDir.absolutePath
        if (bundledShadersSyncedForRoot == rootKey) return
        runCatching {
            shadersDir.mkdirs()
            val cl = AnimeJaNaiRuntimeProbe::class.java.classLoader
            for (name in BUNDLED_SHADER_FILES) {
                val res = cl.getResourceAsStream("animejanai-shaders/$name") ?: continue
                res.use { input ->
                    val bytes = input.readBytes()
                    val dest = File(shadersDir, name)
                    if (!dest.isFile || !dest.readBytes().contentEquals(bytes)) {
                        dest.writeBytes(bytes)
                    }
                }
            }
            bundledShadersSyncedForRoot = rootKey
        }
    }

    fun invalidateCache() {
        bundledShadersSyncedForRoot = null
    }

    fun probe(windowHwnd: Long = 0L): AnimeJaNaiRuntimeStatus {
        val root = runtimeRoot().toFile()
        val inferenceDir = File(root, "inference")
        val ajiLib = File(inferenceDir, "aji.dll")
        val ajiCuda = File(inferenceDir, "aji_cuda.dll")
        val cudart = File(inferenceDir, "cudart64_13.dll")
        val trtexec = File(inferenceDir, "trtexec.exe")
        val modelDir = File(root, "onnx")
        val rifeDir = File(root, "rife")
        val shadersDir = File(root, "shaders")
        if (DesktopHostOs.current == DesktopHostOs.WINDOWS) {
            ensureBundledShadersExtracted(shadersDir)
        }
        val lumaShader = File(shadersDir, "noise_static_luma.hook")
        val chromaShader = File(shadersDir, "noise_static_chroma.hook")
        val confFile = File(root, "animejanai.conf")
        val statsLogFile = File(root, "currentanimejanai.log")

        val gpuName = queryPreferredNvidiaGpuName()
        val gpuCaps = AnimeJaNaiGpuCapabilities.fromGpuName(gpuName)
        val refreshHz = queryDisplayRefreshHz(windowHwnd)
        val hasTfixS2 = AnimeJaNaiTemporalFix.S2.modelName?.let { File(modelDir, "$it.onnx").isFile } ?: false
        val hasTfixS3 = AnimeJaNaiTemporalFix.S3.modelName?.let { File(modelDir, "$it.onnx").isFile } ?: false
        val hasApisr = File(modelDir, "${AnimeJaNaiUpscaleModel.APISR_2X.modelName}.onnx").isFile
        val hasIllusDenoise = File(modelDir, "${AnimeJaNaiUpscaleModel.ILLUS_V3_DENOISE.modelName}.onnx").isFile

        val missing = buildList {
            if (DesktopHostOs.current != DesktopHostOs.WINDOWS) {
                add("Windows host required")
            } else {
                if (!gpuCaps.isNvidia) {
                    add("NVIDIA RTX GPU required for CUDA AI upscaling")
                }
                if (!ajiLib.isFile) add("aji.dll")
                if (!ajiCuda.isFile) add("aji_cuda.dll")
                if (!cudart.isFile) add("cudart64_13.dll")
                for (model in AnimeJaNaiUpscaleModel.CORE_REQUIRED_MODELS) {
                    if (!File(modelDir, "${model.modelName}.onnx").isFile) {
                        add("${model.label} ONNX model")
                    }
                }
                val tfixS1 = AnimeJaNaiTemporalFix.S1.modelName
                if (tfixS1 != null && !File(modelDir, "$tfixS1.onnx").isFile) {
                    add("TemporalFix s1 ONNX model")
                }
                if (!File(modelDir, "${AnimeJaNaiUpscaleModel.SD_COMPACT_MODEL}.onnx").isFile) {
                    add("SD Compact ONNX model")
                }
                if (!File(rifeDir, "rife_v4.26_heavy.onnx").isFile) {
                    add("RIFE v4.26 Heavy ONNX model")
                }
            }
        }

        return AnimeJaNaiRuntimeStatus(
            ready = missing.isEmpty(),
            runtimeRoot = root,
            ajiLibFile = ajiLib,
            confFile = confFile,
            modelDir = modelDir,
            rifeModelDir = rifeDir,
            trtexecFile = trtexec,
            statsLogFile = statsLogFile,
            shadersDir = shadersDir,
            lumaShaderFile = lumaShader,
            chromaShaderFile = chromaShader,
            missingItems = missing,
            preferredNvidiaGpu = gpuName,
            displayRefreshHz = refreshHz,
            hasTemporalFixS2 = hasTfixS2,
            hasTemporalFixS3 = hasTfixS3,
            hasApisrModel = hasApisr,
            hasIllusDenoiseModel = hasIllusDenoise,
        )
    }

    fun queryPreferredNvidiaGpuName(): String {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return ""
        cachedNvidiaGpu?.let { return it }
        val resolved = runCatching {
            NativePlayerBridge.ensureLoaded()
            NativePlayerBridge.queryPreferredNvidiaGpuName().trim()
        }.getOrDefault("")
        if (resolved.isNotEmpty()) {
            cachedNvidiaGpu = resolved
        }
        return resolved
    }

    fun queryDisplayRefreshHz(windowHwnd: Long = 0L): Int {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return 60
        return runCatching {
            NativePlayerBridge.ensureLoaded()
            NativePlayerBridge.queryDisplayRefreshHz(windowHwnd)
        }.getOrDefault(60).takeIf { it in 24..540 } ?: 60
    }
}

private fun File.toMpvPath(): String = absolutePath.replace('\\', '/')
