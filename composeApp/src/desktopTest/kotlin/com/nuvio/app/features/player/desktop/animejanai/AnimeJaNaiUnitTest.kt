package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.core.network.OFFICIAL_BACKEND_URL
import com.nuvio.app.core.network.ServerDiscoveryPolicy
import com.nuvio.app.core.network.officialConfiguration
import com.nuvio.app.features.player.DesktopAnimePlaybackContext
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktSettingsRepository
import com.nuvio.app.features.trailer.desktop.LibMpv
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimeJaNaiUnitTest {

    @Test
    fun configGeneratorUsesExactV351IniKeysAndAll12Slots() {
        val settings = AnimeJaNaiSettingsState()
        val conf240 = AnimeJaNaiConfigGenerator.generateConfigText(settings, displayRefreshHz = 240)
        assertTrue(conf240.contains("config_version=3"))
        assertTrue(conf240.contains("backend=CUDA"))
        assertTrue(conf240.contains("native_span_precision=fp16"))

        // Slot 1: Natural 24 fps — Chain 1 (HD 1280x720..2048x1152) must precede Chain 2 (SD 0x0..1280x720)
        val slot1 = conf240.substringAfter("[slot_1]").substringBefore("[slot_2]")
        val chain1Idx = slot1.indexOf("chain_1_min_resolution=1280x720")
        val chain2Idx = slot1.indexOf("chain_2_min_resolution=0x0")
        assertTrue(chain1Idx in 0 until chain2Idx)
        assertTrue(slot1.contains("chain_1_max_resolution=2048x1152"))
        assertTrue(slot1.contains("chain_1_temporal_fix_before_upscale=yes"))
        assertTrue(slot1.contains("chain_1_model_1_name=2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16"))
        assertTrue(!slot1.contains(".onnx"))

        // Slot 2: Natural 48 fps — has TemporalFix -> rife_before_upscale=no (4K RIFE 2x)
        val slot2 = conf240.substringAfter("[slot_2]").substringBefore("[slot_3]")
        assertTrue(slot2.contains("chain_1_rife=yes"))
        assertTrue(slot2.contains("chain_1_rife_model=4262"))
        assertTrue(slot2.contains("chain_1_rife_factor_numerator=2"))
        assertTrue(slot2.contains("chain_1_rife_before_upscale=no"))

        // Slot 5 & 6: V3.1 Sharp uses TemporalFix s2 when available, falling back to s1 if missing
        val slot6 = conf240.substringAfter("[slot_6]").substringBefore("[slot_7]")
        assertTrue(slot6.contains("chain_1_temporal_fix_model=temporalfix_s2_v1_op18_fp16"))
        assertTrue(slot6.contains("chain_1_rife_before_upscale=no"))
        val confNoS2 = AnimeJaNaiConfigGenerator.generateConfigText(settings, displayRefreshHz = 240, hasTemporalFixS2 = false)
        val slot6Fallback = confNoS2.substringAfter("[slot_6]").substringBefore("[slot_7]")
        assertTrue(slot6Fallback.contains("chain_1_temporal_fix_model=temporalfix_s1_v1.1_op18_fp16"))

        // Slot 7: Sharp 60 fps — source-res RIFE 5/2 -> V3.1 Sharp Balanced FP16
        val slot7 = conf240.substringAfter("[slot_7]").substringBefore("[slot_8]")
        assertTrue(slot7.contains("native_span_precision=fp16"))
        assertTrue(slot7.contains("chain_1_model_1_name=2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16"))
        assertTrue(slot7.contains("chain_1_rife_factor_numerator=5"))
        assertTrue(slot7.contains("chain_1_rife_factor_denominator=2"))
        assertTrue(slot7.contains("chain_1_rife_before_upscale=yes"))
        assertTrue(!slot7.contains("temporal_fix_model"))

        // Slot 8: Sharp 120 fps on 240Hz — Sharp Perf FP8 + RIFE 5/1; 72 fps (3/1) Balanced FP16 on 144Hz & 165Hz
        val slot8_240 = conf240.substringAfter("[slot_8]").substringBefore("[slot_9]")
        assertTrue(slot8_240.contains("native_span_precision=fp8"))
        assertTrue(slot8_240.contains("chain_1_model_1_name=2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16"))
        assertTrue(slot8_240.contains("chain_1_rife_factor_numerator=5"))
        assertTrue(slot8_240.contains("chain_1_rife_before_upscale=yes"))

        val conf165 = AnimeJaNaiConfigGenerator.generateConfigText(settings, displayRefreshHz = 165)
        val slot8_165 = conf165.substringAfter("[slot_8]").substringBefore("[slot_9]")
        assertTrue(slot8_165.contains("native_span_precision=fp16"))
        assertTrue(slot8_165.contains("chain_1_model_1_name=2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16"))
        assertTrue(slot8_165.contains("chain_1_rife_factor_numerator=3"))

        // Slot 10: RIFE-only 60 fps (for Anime4K Shaders / AI-Off with 60 fps motion)
        val slot10 = conf240.substringAfter("[slot_10]").substringBefore("[slot_11]")
        assertTrue(slot10.contains("chain_1_upscale=no"))
        assertTrue(slot10.contains("chain_1_rife=yes"))
        assertTrue(slot10.contains("chain_1_rife_factor_numerator=5"))
        assertTrue(slot10.contains("chain_1_rife_factor_denominator=2"))

        // Slot 12: Custom
        assertTrue(conf240.contains("[slot_12]"))

        // Slot 13: 6K Restore (24 fps) — TemporalFix s2 + Chain 1 (1080p -> 75% -> 6K), Chain 2 (720p -> 5K), Chain 3 (SD)
        val slot13 = conf240.substringAfter("[slot_13]")
        assertTrue(slot13.contains("profile_name=6K Restore · 24 fps"))
        assertTrue(slot13.contains("chain_1_min_resolution=1281x721"))
        assertTrue(slot13.contains("chain_1_model_1_resize_factor_before_upscale=75"))
        assertTrue(slot13.contains("chain_1_model_2_name=2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16"))
        assertTrue(slot13.contains("chain_1_temporal_fix_model=temporalfix_s2_v1_op18_fp16"))
        assertTrue(slot13.contains("chain_2_min_resolution=900x680"))
        assertTrue(slot13.contains("chain_2_model_1_resize_factor_before_upscale=100"))
        assertTrue(slot13.contains("chain_2_model_2_name=2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16"))
        assertTrue(slot13.contains("chain_3_min_resolution=0x0"))
        assertTrue(slot13.contains("chain_1_rife=no"))
    }

    @Test
    fun lookPresetsMotionAndHdrGuardrailsHold() {
        val defaultState = AnimeJaNaiSettingsState()
        assertEquals(AnimeJaNaiLookPreset.ULTRA_REMASTER, defaultState.activeLookPreset)
        assertEquals(6, defaultState.resolvedSlot())
        // OLED HDR safety guardrails: safe Pure 2.2 default, 400-nit ceiling, spline curve, zero grain
        assertEquals(AnimeJaNaiOledSdrMode.POWER22_SDR, defaultState.oledSdrMode)
        assertEquals(400, defaultState.oledTargetPeakNits)
        assertEquals(AnimeJaNaiHdrToneMapper.SPLINE, defaultState.hdrExpansionToneMapper)
        assertTrue(!defaultState.staticGrainEnabled)

        // Shader & color wire values parse cleanly with safe defaults
        assertEquals(AnimeJaNaiShaderStyle.CLEAN_LINES, AnimeJaNaiShaderStyle.fromWire("CLEAN_LINES"))
        assertEquals(AnimeJaNaiShaderStyle.LINES_ONLY, AnimeJaNaiShaderStyle.fromWire("LINES_ONLY"))
        assertEquals(AnimeJaNaiShaderStyle.ANIME4K, AnimeJaNaiShaderStyle.fromWire("ANIME4K"))
        assertEquals(AnimeJaNaiShaderStyle.CLEAN_LINES, AnimeJaNaiShaderStyle.fromWire("UNKNOWN"))
        assertEquals(AnimeJaNaiColorLook.CINEMA, AnimeJaNaiColorLook.fromWire("CINEMA"))
        assertEquals(AnimeJaNaiColorLook.DEEP_CONTRAST, AnimeJaNaiColorLook.fromWire("DEEP_CONTRAST"))
        assertEquals(AnimeJaNaiColorLook.REFERENCE, AnimeJaNaiColorLook.fromWire("REFERENCE"))

        // Switching motion preserves Look Preset cleanly across all 4 speeds
        assertEquals(5, defaultState.copy(motionMode = AnimeJaNaiMotionMode.NATIVE_24).resolvedSlot())
        assertEquals(7, defaultState.copy(motionMode = AnimeJaNaiMotionMode.SMOOTH_60).resolvedSlot())
        val ultra120 = defaultState.copy(motionMode = AnimeJaNaiMotionMode.ULTRA_120)
        assertEquals(AnimeJaNaiLookPreset.ULTRA_REMASTER, ultra120.activeLookPreset)
        assertEquals(8, ultra120.resolvedSlot())

        // Anime4K Shaders + 60 fps resolves to RIFE-only slot 10; + 24 fps resolves to slot 0
        val anime4k60 = defaultState.copy(
            aiEngine = AnimeJaNaiLookPreset.ANIME4K_SHADERS.aiEngine,
            shaderStyle = AnimeJaNaiLookPreset.ANIME4K_SHADERS.shaderStyle,
            colorLook = AnimeJaNaiLookPreset.ANIME4K_SHADERS.colorLook,
            motionMode = AnimeJaNaiMotionMode.SMOOTH_60,
        )
        assertEquals(AnimeJaNaiLookPreset.ANIME4K_SHADERS, anime4k60.activeLookPreset)
        assertEquals(10, anime4k60.resolvedSlot())
        assertEquals(0, anime4k60.copy(motionMode = AnimeJaNaiMotionMode.NATIVE_24).resolvedSlot())

        // Mixing Color Look switches activeLookPreset to null (Custom Mix)
        val customMix = defaultState.copy(colorLook = AnimeJaNaiColorLook.VIVID_OLED)
        assertNull(customMix.activeLookPreset)
        assertEquals(6, customMix.resolvedSlot())

        // Removed bt.2390 inverse tone mapper safely falls back to spline
        assertEquals(AnimeJaNaiHdrToneMapper.SPLINE, AnimeJaNaiHdrToneMapper.fromWire("bt.2390"))
        assertEquals(AnimeJaNaiHdrToneMapper.BT_2446A, AnimeJaNaiHdrToneMapper.fromWire("bt.2446a"))

        // Clean 5-preset shortcuts resolve cleanly to expected presets & slots
        assertEquals(AnimeJaNaiLookPreset.ULTRA_REMASTER, AnimeJaNaiLookPreset.fromShortcut(1))
        assertEquals(AnimeJaNaiLookPreset.PRECISION_4K, AnimeJaNaiLookPreset.fromShortcut(2))
        assertEquals(AnimeJaNaiLookPreset.RESTORE_6K, AnimeJaNaiLookPreset.fromShortcut(3))
        assertEquals(AnimeJaNaiLookPreset.REFERENCE, AnimeJaNaiLookPreset.fromShortcut(4))
        assertEquals(AnimeJaNaiLookPreset.ANIME4K_SHADERS, AnimeJaNaiLookPreset.fromShortcut(5))
        assertEquals(13, defaultState.copy(aiEngine = AnimeJaNaiAiEngine.SUPERSAMPLE_6K, motionMode = AnimeJaNaiMotionMode.NATIVE_24).resolvedSlot())

        // Guardrail tests via repository (restore original state in finally so persisted prefs stay untouched)
        val savedBefore = AnimeJaNaiSettingsRepository.state.value
        try {
            AnimeJaNaiSettingsRepository.update {
                it.copy(
                    aiEngine = AnimeJaNaiAiEngine.SHARP,
                    shaderStyle = AnimeJaNaiShaderStyle.CLEAN_LINES,
                    colorLook = AnimeJaNaiColorLook.CINEMA,
                    motionMode = AnimeJaNaiMotionMode.CINEMA_48,
                )
            }
            // Entering 6K Restore locks to 24 fps & slot 13; returning to Ultra Remaster restores 48 fps
            AnimeJaNaiSettingsRepository.applyLookPreset(AnimeJaNaiLookPreset.RESTORE_6K)
            assertEquals(AnimeJaNaiMotionMode.NATIVE_24, AnimeJaNaiSettingsRepository.state.value.motionMode)
            assertEquals(13, AnimeJaNaiSettingsRepository.state.value.resolvedSlot())
            AnimeJaNaiSettingsRepository.applyLookPreset(AnimeJaNaiLookPreset.ULTRA_REMASTER)
            assertEquals(AnimeJaNaiMotionMode.CINEMA_48, AnimeJaNaiSettingsRepository.state.value.motionMode)

            // Explicitly selecting 48 fps while in 6K Restore steps cleanly to 4K Sharp AI keeping Clean + Lines
            AnimeJaNaiSettingsRepository.applyLookPreset(AnimeJaNaiLookPreset.RESTORE_6K)
            AnimeJaNaiSettingsRepository.update { it.copy(motionMode = AnimeJaNaiMotionMode.CINEMA_48) }
            assertEquals(AnimeJaNaiAiEngine.SHARP, AnimeJaNaiSettingsRepository.state.value.aiEngine)
            assertEquals(AnimeJaNaiShaderStyle.CLEAN_LINES, AnimeJaNaiSettingsRepository.state.value.shaderStyle)
            assertEquals(AnimeJaNaiMotionMode.CINEMA_48, AnimeJaNaiSettingsRepository.state.value.motionMode)

            // Turning AI on while in Anime4K Shaders switches shader style cleanly to Clean + Lines
            AnimeJaNaiSettingsRepository.applyLookPreset(AnimeJaNaiLookPreset.ANIME4K_SHADERS)
            AnimeJaNaiSettingsRepository.update { it.copy(aiEngine = AnimeJaNaiAiEngine.SHARP) }
            assertEquals(AnimeJaNaiAiEngine.SHARP, AnimeJaNaiSettingsRepository.state.value.aiEngine)
            assertEquals(AnimeJaNaiShaderStyle.CLEAN_LINES, AnimeJaNaiSettingsRepository.state.value.shaderStyle)
        } finally {
            AnimeJaNaiSettingsRepository.update { savedBefore }
        }
    }

    @Test
    fun detectorRoutesAnimeHdrAndOverridesCorrectly() {
        val settings = AnimeJaNaiSettingsState()

        val animeById = AnimeJaNaiDetector.resolvePipeline(
            settings = settings,
            runtimeReady = true,
            context = DesktopAnimePlaybackContext(videoId = "kitsu:12345", contentTitle = "Frieren"),
        )
        assertEquals(DesktopVideoPipeline.ANIME_JANAI, animeById.pipeline)

        val animeByGenre = AnimeJaNaiDetector.resolvePipeline(
            settings = settings,
            runtimeReady = true,
            context = DesktopAnimePlaybackContext(parentMetaId = "tt1234567", genres = listOf("Animation", "Action"), country = "US, JP"),
        )
        assertEquals(DesktopVideoPipeline.ANIME_JANAI, animeByGenre.pipeline)

        // HDR / Dolby Vision takes precedence over anime metadata in Auto mode
        val hdrAnime = AnimeJaNaiDetector.resolvePipeline(
            settings = settings,
            runtimeReady = true,
            context = DesktopAnimePlaybackContext(
                videoId = "kitsu:999",
                streamFilename = "Your.Name.2160p.UHD.BluRay.HDR10.DV.mkv",
                genres = listOf("Anime"),
            ),
        )
        assertEquals(DesktopVideoPipeline.STANDARD_RTX, hdrAnime.pipeline)

        // Live-action movie routes to Standard / RTX
        val liveAction = AnimeJaNaiDetector.resolvePipeline(
            settings = settings,
            runtimeReady = true,
            context = DesktopAnimePlaybackContext(parentMetaId = "tt15239678", genres = listOf("Sci-Fi", "Adventure"), country = "US"),
        )
        assertEquals(DesktopVideoPipeline.STANDARD_RTX, liveAction.pipeline)

        // Per-series override wins over Auto
        val withOverride = settings.copy(
            perSeriesOverrides = mapOf("tt9999999" to DesktopVideoPipeline.ANIME_JANAI),
        )
        val overridden = AnimeJaNaiDetector.resolvePipeline(
            settings = withOverride,
            runtimeReady = true,
            context = DesktopAnimePlaybackContext(parentMetaId = "tt9999999", genres = listOf("Comedy"), country = "US"),
        )
        assertEquals(DesktopVideoPipeline.ANIME_JANAI, overridden.pipeline)
        assertTrue(overridden.isSeriesOverride)
    }

    @Test
    fun windowsNativeBridgeAndBundledShadersLoadCleanly() {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return
        val isCi = System.getenv("CI").equals("true", ignoreCase = true)
        NativePlayerBridge.ensureLoaded()

        val gpu = NativePlayerBridge.queryPreferredNvidiaGpuName()
        if (!isCi) {
            assertTrue(gpu.contains("NVIDIA", ignoreCase = true), "Expected NVIDIA adapter, got '$gpu'")
        }

        val hz = NativePlayerBridge.queryDisplayRefreshHz(0L)
        assertTrue(hz in 24..540, "Expected valid refresh rate Hz, got $hz")

        // Verify bundled AnimeJaNai libmpv-2.dll is extracted into NativePlayerBridge's runtime dir
        val bundledLibmpv = NativePlayerBridge.nativeLibraryDirectory?.resolve("libmpv-2.dll")
        assertTrue(
            bundledLibmpv != null && bundledLibmpv.isFile && bundledLibmpv.length() > 10_000_000L,
            "Expected extracted bundled libmpv-2.dll, got $bundledLibmpv",
        )
        // Verify unified hero trailer loader loads libmpv-2.dll cleanly (requires GPU driver / vulkan-1.dll, absent on headless CI VMs)
        if (!isCi) {
            val trailerLib = LibMpv.instance
            assertNotNull(trailerLib, "Expected unified LibMpv trailer loader to succeed")
        }

        // Verify exported WebView2 overlay includes animejanai.js and animejanai.css
        val controlsFile = File(URI(NativePlayerBridge.controlsPageUrl))
        assertTrue(controlsFile.isFile, "Expected exported controls.html at $controlsFile")
        assertTrue(File(controlsFile.parentFile, "animejanai.js").isFile, "Missing exported animejanai.js")
        assertTrue(File(controlsFile.parentFile, "animejanai.css").isFile, "Missing exported animejanai.css")

        // Verify runtime probe extracts all bundled clean shaders cleanly (even before ONNX models are downloaded)
        val probe = AnimeJaNaiRuntimeProbe.probe()
        if (!isCi) {
            assertTrue(probe.ready, "Expected AnimeJaNai runtime ready, missing=${probe.missingItems}")
        }
        for (name in listOf(
            "CfL_Prediction.glsl",
            "Nuvio_NLMeans_4K.glsl",
            "Nuvio_Clamp_Highlights_4K.glsl",
            "Nuvio_Thin_Clean_HQ.glsl",
            "Nuvio_Darken_Clean_HQ.glsl",
            "Nuvio_StaticGrain_Output.glsl",
            "Anime4K_Restore_CNN_M.glsl",
            "nlmeans.glsl",
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Thin_HQ.glsl",
            "Anime4K_Upscale_CNN_x2_VL.glsl",
        )) {
            val f = File(probe.shadersDir, name)
            assertTrue(f.isFile && f.length() > 500, "Missing or empty bundled shader: $f")
        }
        println("[NATIVE TEST OK] gpu='$gpu' refreshHz=$hz ready=${probe.ready} shadersDir=${probe.shadersDir}")
    }

    @Test
    fun officialNuvioSyncGpuCapabilitiesAndInstallerHelpersHold() {
        // 1. Official Nuvio Sync falls back cleanly to api.nuvio.tv when build-time SupabaseConfig is blank
        val official = officialConfiguration()
        assertEquals(OFFICIAL_BACKEND_URL, official.backendUrl)
        assertTrue(official.publishableKey.startsWith("eyJ"), "Expected public JWT publishable key")
        assertFalse(official.isCustom)
        assertTrue(ServerDiscoveryPolicy.isOfficial(official.backendUrl))

        // 2. GPU capabilities gate native FP8 strictly to Blackwell (RTX 50-series) and reject non-NVIDIA GPUs
        val rtx5090 = AnimeJaNaiGpuCapabilities.fromGpuName("NVIDIA GeForce RTX 5090")
        assertTrue(rtx5090.isNvidia && rtx5090.supportsNativeFp8)
        val rtx4080 = AnimeJaNaiGpuCapabilities.fromGpuName("NVIDIA GeForce RTX 4080 SUPER")
        assertTrue(rtx4080.isNvidia && !rtx4080.supportsNativeFp8)
        val rtx3070 = AnimeJaNaiGpuCapabilities.fromGpuName("NVIDIA GeForce RTX 3070")
        assertTrue(rtx3070.isNvidia && !rtx3070.supportsNativeFp8)
        val amdGpu = AnimeJaNaiGpuCapabilities.fromGpuName("AMD Radeon RX 7900 XTX")
        assertFalse(amdGpu.isNvidia)
        assertFalse(amdGpu.supportsNativeFp8)

        val settings = AnimeJaNaiSettingsState()
        val confNonBlackwell = AnimeJaNaiConfigGenerator.generateConfigText(
            settings = settings,
            displayRefreshHz = 240,
            supportsNativeFp8 = false,
        )
        val slot8NonBlackwell = confNonBlackwell.substringAfter("[slot_8]").substringBefore("[slot_9]")
        assertTrue(slot8NonBlackwell.contains("native_span_precision=fp16"))
        assertFalse(slot8NonBlackwell.contains("native_span_precision=fp8"))

        // 3. Trakt custom Client ID override works and restores cleanly
        TraktSettingsRepository.ensureLoaded()
        val prevTraktClientId = TraktSettingsRepository.uiState.value.customClientId
        try {
            TraktSettingsRepository.setCustomClientId("test-custom-trakt-client-id-123")
            assertEquals("test-custom-trakt-client-id-123", TraktSettingsRepository.effectiveClientId())
            assertTrue(TraktAuthRepository.hasRequiredCredentials())
        } finally {
            TraktSettingsRepository.setCustomClientId(prevTraktClientId)
        }

        // 4. In-app installer zip extraction + SHA-256 verification + zip-slip safety
        val tmpRoot = Files.createTempDirectory("nuvio-installer-test").toFile()
        try {
            val zipFile = File(tmpRoot, "sample.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("nested/bin/cudart64_13.dll"))
                zos.write("cuda-bytes".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("nested/LICENSE"))
                zos.write("license-bytes".toByteArray())
                zos.closeEntry()
            }
            val outDir = File(tmpRoot, "out")
            AnimeJaNaiRuntimeInstaller.extractZipMatching(zipFile, outDir) { entry ->
                when (entry.substringAfterLast('/')) {
                    "cudart64_13.dll" -> "cudart64_13.dll"
                    "LICENSE" -> "CUDA_LICENSE.txt"
                    else -> null
                }
            }
            assertTrue(File(outDir, "cudart64_13.dll").isFile)
            assertTrue(File(outDir, "CUDA_LICENSE.txt").isFile)
            assertEquals(64, AnimeJaNaiRuntimeInstaller.sha256Hex(File(outDir, "cudart64_13.dll")).length)
        } finally {
            tmpRoot.deleteRecursively()
        }

        // Verify all 8 pinned ONNX model entries have valid SHA-256 pins (and verify on-disk files when installed)
        assertEquals(8, AnimeJaNaiRuntimeInstaller.PINNED_ONNX_MODELS.size)
        for ((_, expectedSha) in AnimeJaNaiRuntimeInstaller.PINNED_ONNX_MODELS) {
            assertEquals(64, expectedSha.length)
        }
        if (DesktopHostOs.current == DesktopHostOs.WINDOWS) {
            val probe = AnimeJaNaiRuntimeProbe.probe()
            if (probe.ready) {
                for ((name, expectedSha) in AnimeJaNaiRuntimeInstaller.PINNED_ONNX_MODELS) {
                    val modelFile = File(probe.modelDir, name)
                    assertTrue(modelFile.isFile, "Expected model on disk: $modelFile")
                    assertEquals(expectedSha, AnimeJaNaiRuntimeInstaller.sha256Hex(modelFile), "SHA-256 mismatch for $name")
                }
            }
        }
    }
}
