package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.player.desktop.AwtNativeViewResolver
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiAiEngine
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiColorLook
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiHdrToneMapper
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiInstallPhase
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiLookPreset
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiMotionMode
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiOledSdrMode
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiRoutingMode
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiRuntimeInstaller
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiRuntimeProbe
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiSettingsRepository
import com.nuvio.app.features.player.desktop.animejanai.AnimeJaNaiShaderStyle
import java.awt.Window

private fun resolveCurrentDesktopWindowHwnd(): Long {
    val window = Window.getWindows().firstOrNull { it.isShowing && it.isActive }
        ?: Window.getWindows().firstOrNull { it.isShowing && it.isDisplayable }
        ?: return 0L
    return runCatching { AwtNativeViewResolver.resolveNativeViewPointer(window) }.getOrDefault(0L)
}

@Composable
internal actual fun DesktopVideoEnhancementSettingsSection(isTablet: Boolean) {
    if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return

    val settings by AnimeJaNaiSettingsRepository.state.collectAsState()
    val installState by AnimeJaNaiRuntimeInstaller.state.collectAsState()
    var runtime by remember { mutableStateOf(AnimeJaNaiRuntimeProbe.probe(resolveCurrentDesktopWindowHwnd())) }

    LaunchedEffect(installState.phase) {
        if (installState.phase == AnimeJaNaiInstallPhase.COMPLETED) {
            runtime = AnimeJaNaiRuntimeProbe.probe(resolveCurrentDesktopWindowHwnd())
        }
    }

    var showRoutingDialog by remember { mutableStateOf(false) }
    var showLookDialog by remember { mutableStateOf(false) }
    var showMotionDialog by remember { mutableStateOf(false) }
    var showShaderDialog by remember { mutableStateOf(false) }
    var showColorDialog by remember { mutableStateOf(false) }
    var showOledModeDialog by remember { mutableStateOf(false) }
    var showPeakNitsDialog by remember { mutableStateOf(false) }
    var showToneMapperDialog by remember { mutableStateOf(false) }

    val gpuCaps = runtime.gpuCapabilities
    val runtimeDescription = when {
        runtime.ready -> {
            val gpu = runtime.preferredNvidiaGpu.ifBlank { "NVIDIA GPU" }
            "Ready · $gpu · ${runtime.displayRefreshHz} Hz · ${gpuCaps.kernelSummary}"
        }
        !gpuCaps.isNvidia -> gpuCaps.kernelSummary
        installState.phase == AnimeJaNaiInstallPhase.INSTALLING -> installState.message
        installState.phase == AnimeJaNaiInstallPhase.FAILED -> "Install failed: ${installState.errorMessage.orEmpty()}"
        else -> "Not installed yet — click below to download (~320 MB, verified automatically)"
    }
    val currentLook = settings.activeLookPreset
    val lookDescription = if (currentLook != null) {
        "${currentLook.nameLabel} — ${currentLook.summary}"
    } else {
        "Custom Mix · ${settings.aiEngine.label} · ${settings.shaderStyle.label} · ${settings.colorLook.label}"
    }

    SettingsSection(
        title = "AnimeJaNai Ultra (RTX 6K/4K AI Upscaling)",
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = "Engine Status",
                description = runtimeDescription,
                enabled = false,
                isTablet = isTablet,
                onClick = {},
            )
            if (gpuCaps.isNvidia && (!runtime.ready || !runtime.hasApisrModel || !runtime.hasIllusDenoiseModel || installState.phase == AnimeJaNaiInstallPhase.INSTALLING)) {
                SettingsGroupDivider(isTablet = isTablet)
                val isInstalling = installState.phase == AnimeJaNaiInstallPhase.INSTALLING
                val isUpgrade = runtime.ready && (!runtime.hasApisrModel || !runtime.hasIllusDenoiseModel)
                val actionTitle = when {
                    isInstalling -> "Installing AI Upscaling Engine (${(installState.progress * 100).toInt()}%)"
                    installState.phase == AnimeJaNaiInstallPhase.FAILED -> "Retry AI Upscaling Engine Install"
                    isUpgrade -> "Download 6K Remaster Models (~80 MB)"
                    else -> "Install AI Upscaling Engine (~320 MB)"
                }
                val actionDesc = when {
                    isInstalling -> installState.message
                    installState.phase == AnimeJaNaiInstallPhase.FAILED -> installState.errorMessage ?: "Click to try again"
                    isUpgrade -> "Adds APISR Deep Remaster 6K & IllustrationJaNai V3 Denoise 6K models"
                    else -> "Downloads verified CUDA inference engine, 4K/6K neural models, and RIFE motion models automatically"
                }
                SettingsNavigationRow(
                    title = actionTitle,
                    description = actionDesc,
                    enabled = !isInstalling,
                    isTablet = isTablet,
                    onClick = { AnimeJaNaiRuntimeInstaller.startInstall() },
                )
                if (isInstalling) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { installState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = installState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = "Auto-Routing Mode",
                description = "${settings.routingMode.label} — ${settings.routingMode.description}",
                isTablet = isTablet,
                onClick = { showRoutingDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = "Default Anime Look",
                description = lookDescription,
                isTablet = isTablet,
                onClick = { showLookDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = "Motion Smoothness",
                description = "${settings.motionMode.label} — ${settings.motionMode.description}",
                isTablet = isTablet,
                onClick = { showMotionDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = "Line & Detail Polish",
                description = "${settings.shaderStyle.label} — ${settings.shaderStyle.description}",
                isTablet = isTablet,
                onClick = { showShaderDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = "Color Look",
                description = "${settings.colorLook.label} — ${settings.colorLook.description}",
                isTablet = isTablet,
                onClick = { showColorDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Chroma Edge Cleanup",
                description = "Sharpens 4:2:0 color edges when AI upscaling is off (AnimeJaNai 4K AI already outputs full 16-bit 4:4:4 color)",
                checked = settings.chromaCleanupEnabled,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(chromaCleanupEnabled = checked) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Debanding",
                description = "Smooths 8-bit anime banding in skies and dark OLED scenes",
                checked = settings.debandEnabled,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(debandEnabled = checked) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Static Film Grain",
                description = "Optional subtle film noise to mask stubborn low-bitrate banding (off by default)",
                checked = settings.staticGrainEnabled,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(staticGrainEnabled = checked) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = "OLED SDR Color Mode",
                description = "${settings.oledSdrMode.label} — ${settings.oledSdrMode.description}",
                isTablet = isTablet,
                onClick = { showOledModeDialog = true },
            )
            if (settings.oledSdrMode == AnimeJaNaiOledSdrMode.HDR_EXPANSION) {
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = "HDR Boost Brightness Ceiling",
                    description = "${settings.oledTargetPeakNits} nits (350–450 recommended for comfortable non-blown-out whites)",
                    isTablet = isTablet,
                    onClick = { showPeakNitsDialog = true },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = "HDR Highlight Curve",
                    description = "${settings.hdrExpansionToneMapper.label} — ${settings.hdrExpansionToneMapper.description}",
                    isTablet = isTablet,
                    onClick = { showToneMapperDialog = true },
                )
            }
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Preserve Anime ASS Typesetting",
                description = "Keeps fansub signs, fonts, and positioning intact during anime playback",
                checked = settings.preserveAssTypesetting,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(preserveAssTypesetting = checked) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "480p Two-Stage SD -> HD Upscale",
                description = "Upscales classic 480p anime through SD Compact then HD V3.1 (nearly native 4K)",
                checked = settings.sdTwoStageUpscale,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(sdTwoStageUpscale = checked) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Auto-Bypass AI in Picture-in-Picture",
                description = "Pauses neural upscaling while in tiny PiP and restores automatically on exit",
                checked = settings.pipAutoBypass,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(pipAutoBypass = checked) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Skip RTX VSR on Native 4K Streams",
                description = "Avoids redundant 2x VSR scaling on native 3840x2160 video in Standard / RTX mode",
                checked = settings.skipVsrOn4k,
                isTablet = isTablet,
                onCheckedChange = { checked -> AnimeJaNaiSettingsRepository.update { it.copy(skipVsrOn4k = checked) } },
            )
        }
    }

    if (showRoutingDialog) {
        DialogSurface(onDismissRequest = { showRoutingDialog = false }, title = "Auto-Routing Mode") {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimeJaNaiRoutingMode.entries.forEach { mode ->
                    DialogOption(
                        text = mode.label,
                        description = mode.description,
                        selected = settings.routingMode == mode,
                        onClick = {
                            AnimeJaNaiSettingsRepository.update { it.copy(routingMode = mode) }
                            showRoutingDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showRoutingDialog = false }) }
        }
    }

    if (showLookDialog) {
        DialogSurface(onDismissRequest = { showLookDialog = false }, title = "Default Anime Look") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimeJaNaiLookPreset.featured.forEach { preset ->
                    DialogOption(
                        text = preset.nameLabel,
                        description = preset.summary,
                        selected = currentLook == preset,
                        onClick = {
                            AnimeJaNaiSettingsRepository.applyLookPreset(preset)
                            showLookDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showLookDialog = false }) }
        }
    }

    if (showMotionDialog) {
        DialogSurface(onDismissRequest = { showMotionDialog = false }, title = "Motion Smoothness") {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimeJaNaiMotionMode.entries.filter { it.supports(settings.aiEngine) }.forEach { mode ->
                    DialogOption(
                        text = mode.label,
                        description = mode.description,
                        selected = settings.motionMode == mode,
                        onClick = {
                            val currentHz = AnimeJaNaiRuntimeProbe.queryDisplayRefreshHz(resolveCurrentDesktopWindowHwnd())
                            AnimeJaNaiSettingsRepository.update { cur ->
                                if (cur.aiEngine == AnimeJaNaiAiEngine.CUSTOM) {
                                    cur.copy(
                                        motionMode = mode,
                                        customRifeFactor = mode.toRifeFactor(currentHz),
                                    )
                                } else {
                                    cur.copy(motionMode = mode)
                                }
                            }
                            showMotionDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showMotionDialog = false }) }
        }
    }

    if (showShaderDialog) {
        DialogSurface(onDismissRequest = { showShaderDialog = false }, title = "Line & Detail Polish") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimeJaNaiShaderStyle.entries.forEach { style ->
                    DialogOption(
                        text = style.label,
                        description = style.description,
                        selected = settings.shaderStyle == style,
                        onClick = {
                            AnimeJaNaiSettingsRepository.update { it.copy(shaderStyle = style) }
                            showShaderDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showShaderDialog = false }) }
        }
    }

    if (showColorDialog) {
        DialogSurface(onDismissRequest = { showColorDialog = false }, title = "Color Look") {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimeJaNaiColorLook.entries.forEach { look ->
                    DialogOption(
                        text = look.label,
                        description = look.description,
                        selected = settings.colorLook == look,
                        onClick = {
                            AnimeJaNaiSettingsRepository.update { it.copy(colorLook = look) }
                            showColorDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showColorDialog = false }) }
        }
    }

    if (showOledModeDialog) {
        DialogSurface(onDismissRequest = { showOledModeDialog = false }, title = "OLED SDR Color Mode") {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimeJaNaiOledSdrMode.entries.forEach { mode ->
                    DialogOption(
                        text = mode.label,
                        description = mode.description,
                        selected = settings.oledSdrMode == mode,
                        onClick = {
                            AnimeJaNaiSettingsRepository.update { it.copy(oledSdrMode = mode) }
                            showOledModeDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showOledModeDialog = false }) }
        }
    }

    if (showPeakNitsDialog) {
        DialogSurface(onDismissRequest = { showPeakNitsDialog = false }, title = "HDR Boost Brightness Ceiling") {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    350 to "Gentle specular lift — very calm highlights",
                    450 to "True Black 400 OLED — comfortable specular glow",
                    550 to "Recommended · Balanced highlight-only OLED HDR",
                    700 to "Vivid speculars for bright OLED monitors",
                    850 to "High Peak OLED highlight stretch",
                    1000 to "Maximum Peak 1000 specular range",
                ).forEach { (nits, desc) ->
                    DialogOption(
                        text = "$nits nits",
                        description = desc,
                        selected = settings.oledTargetPeakNits == nits,
                        onClick = {
                            AnimeJaNaiSettingsRepository.update { it.copy(oledTargetPeakNits = nits) }
                            showPeakNitsDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showPeakNitsDialog = false }) }
        }
    }

    if (showToneMapperDialog) {
        DialogSurface(onDismissRequest = { showToneMapperDialog = false }, title = "HDR Highlight Curve") {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimeJaNaiHdrToneMapper.entries.forEach { mapper ->
                    DialogOption(
                        text = mapper.label,
                        description = mapper.description,
                        selected = settings.hdrExpansionToneMapper == mapper,
                        onClick = {
                            AnimeJaNaiSettingsRepository.update { it.copy(hdrExpansionToneMapper = mapper) }
                            showToneMapperDialog = false
                        },
                    )
                }
            }
            DialogButtons { DialogButton(text = "Done", onClick = { showToneMapperDialog = false }) }
        }
    }
}
