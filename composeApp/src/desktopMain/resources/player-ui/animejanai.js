(function () {
  "use strict";

  const postCommand = payloadObj => {
    const webViewBridge = window.chrome && window.chrome.webview;
    if (!webViewBridge) return;
    webViewBridge.postMessage({
      type: "animeJaNaiCommand",
      payload: JSON.stringify(payloadObj),
    });
  };

  let appState = null;
  let liveStats = null;
  let drawerOpen = false;
  let toastTimer = null;
  let lastDrawerStructuralKey = "";
  let advancedOpen = false;
  let telemetryOpen = false;
  let activeTipTitle = "";
  let activeTipText = "";

  const DEFAULT_TIP_TITLE = "Hover Guide";
  const DEFAULT_TIP_TEXT = "Hover over any preset, motion option, or toggle above to see what it changes on screen.";

  const SHADER_LABELS = {
    NONE: "AI Only",
    KAI_GLOW: "Kai Glow",
    KAI_INK: "Kai Ink",
    KAI_HQ: "Kai HQ",
    EYE_CANDY: "Eye Candy",
    CRISP_SILK: "Crisp Silk",
    ARTCNN: "ArtCNN GPU",
    CLEAN_LINES: "Eye Candy",
    LINES_ONLY: "Crisp Silk",
    ANIME4K: "ArtCNN GPU",
  };

  const COLOR_LABELS = {
    REFERENCE: "Reference",
    CINEMA: "Cinema OLED",
    KAI: "Kai",
    DEEP_CONTRAST: "Deep Contrast",
    VIVID_OLED: "Vivid OLED",
  };

  const isStatsHudVisible = (s, st) =>
    typeof st.statsHudVisible === "boolean" ? st.statsHudVisible : Boolean(s.statsHudVisible);

  const computeStructuralKey = () => {
    const s = appState || {};
    const st = liveStats || {};
    return JSON.stringify([
      st.pipeline || s.activePipeline || "STANDARD_RTX",
      typeof st.activeSlot === "number" ? st.activeSlot : Number(s.defaultSlot || 0),
      Boolean(st.pureReference),
      st.transferState || "UNKNOWN",
      Boolean(st.userHdrOverride),
      Number(st.sdrWhiteNits || 0),
      Number(st.effectivePeakNits || 0),
      String(st.outFormat || ""),
      s.activeLookKey || "",
      s.aiEngine || "SUPERSAMPLE_6K",
      s.motionMode || "48",
      s.shaderStyle || "EYE_CANDY",
      s.colorLook || "CINEMA",
      Boolean(s.chromaCleanupEnabled),
      Boolean(s.debandEnabled),
      Boolean(s.staticGrainEnabled),
      s.oledSdrMode || "POWER22_SDR",
      Number(s.oledTargetPeakNits || 550),
      s.hdrExpansionToneMapper || "spline",
      isStatsHudVisible(s, st),
      s.seriesKey || "",
      s.seriesOverride || "",
      s.routeReason || "",
      s.customModel || "",
      s.customTemporalFix || "s1",
      s.customRifeFactor || "2x",
      Boolean(s.runtimeReady),
      s.fullDeepRemaster,
      Boolean(s.isNvidiaGpu),
      s.installPhase || "idle",
      Number(s.installProgress || 0),
      s.installMessage || "",
      s.installError || "",
      Boolean(s.sdTwoStageUpscale),
    ]);
  };

  const describeCustomOrder = (tfix, rife) => {
    if (rife === "off") {
      return tfix === "off" ? "Order: 2x Upscale only" : "Order: Pre-upscale TemporalFix -> 2x Upscale";
    }
    return tfix === "off"
      ? "Order: Source-res RIFE -> 2x Upscale (fast high-FPS mode)"
      : "Order: Pre-upscale TemporalFix -> 2x Upscale -> Post-upscale 4K RIFE (enforced when TemporalFix is active)";
  };

  const updateDrawerTelemetryOnly = () => {
    const st = liveStats || {};
    const set = (id, text) => {
      const el = document.getElementById(id);
      if (el) el.textContent = text;
    };
    set("ajnStatRes", st.inW ? `${st.inW}x${st.inH} -> ${st.outW}x${st.outH}` : "—");
    set("ajnStatFmt", `${st.outFormat || "—"} / ${st.hwdec || "—"}`);
    set("ajnStatFps", st.vfFps ? `${Number(st.srcFps || 0).toFixed(2)} -> ${Number(st.vfFps || 0).toFixed(2)} fps` : "—");
    set("ajnStatDrops", `${Number(st.frameDrops || 0)} / ${Number(st.delayedFrames || 0)}`);
    set("ajnStatInColor", `${st.inGamma || "—"} / ${st.inPrimaries || "—"}`);
    set("ajnStatOutColor", `${st.targetGamma || "—"} / ${st.targetPrimaries || "—"}`);
  };

  const els = {
    modal: () => document.getElementById("animeJaNaiModal"),
    closeBtn: () => document.getElementById("animeJaNaiCloseButton"),
    body: () => document.getElementById("animeJaNaiBody"),
    hud: () => document.getElementById("animeJaNaiStatsHud"),
    toast: () => document.getElementById("animeJaNaiToast"),
  };

  const ensureTipBar = () => {
    const modal = els.modal();
    if (!modal) return null;
    const panel = modal.querySelector(".ajn-panel");
    if (!panel) return null;
    let bar = document.getElementById("ajnTipBar");
    if (!bar) {
      bar = document.createElement("div");
      bar.id = "ajnTipBar";
      bar.className = "ajn-tip-bar idle";
      bar.innerHTML = `<div class="ajn-tip-title" id="ajnTipTitle"></div><div class="ajn-tip-text" id="ajnTipText"></div>`;
      panel.appendChild(bar);
    }
    return bar;
  };

  const setTipBar = (title, text) => {
    activeTipTitle = title || "";
    activeTipText = text || "";
    const bar = ensureTipBar();
    if (!bar) return;
    const titleEl = document.getElementById("ajnTipTitle");
    const textEl = document.getElementById("ajnTipText");
    if (activeTipText) {
      bar.classList.remove("idle");
      if (titleEl) titleEl.textContent = activeTipTitle || "What this does";
      if (textEl) textEl.textContent = activeTipText;
    } else {
      bar.classList.add("idle");
      if (titleEl) titleEl.textContent = DEFAULT_TIP_TITLE;
      if (textEl) textEl.textContent = DEFAULT_TIP_TEXT;
    }
  };

  const escapeHtml = text =>
    String(text == null ? "" : text)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");

  const showToast = message => {
    const el = els.toast();
    if (!el || !message) return;
    el.textContent = message;
    el.hidden = false;
    window.requestAnimationFrame(() => el.classList.add("visible"));
    if (toastTimer) window.clearTimeout(toastTimer);
    toastTimer = window.setTimeout(() => {
      el.classList.remove("visible");
      window.setTimeout(() => {
        if (!el.classList.contains("visible")) el.hidden = true;
      }, 200);
    }, 3200);
  };

  const renderHud = () => {
    const hud = els.hud();
    if (!hud) return;
    const visible = isStatsHudVisible(appState || {}, liveStats || {});
    if (!visible || !liveStats) {
      hud.hidden = true;
      return;
    }
    const isAjn = liveStats.pipeline === "ANIME_JANAI";
    const pipeLabel = isAjn ? "AnimeJaNai Ultra (CUDA + Vulkan)" : "Standard / RTX Video (D3D11)";
    const activeSlot = Number(liveStats.activeSlot || 0);
    const s = appState || {};
    const lookMatch = Array.isArray(s.lookPresets)
      ? s.lookPresets.find(p => p.key === s.activeLookKey)
      : null;
    const styleLabel = SHADER_LABELS[liveStats.shaderStyle || s.shaderStyle || "NONE"] || "AI Only";
    const colorLabel = COLOR_LABELS[liveStats.colorLook || s.colorLook || "REFERENCE"] || "Reference";
    const lookLine = liveStats.pureReference
      ? "Pure Reference (All Off)"
      : `${lookMatch ? lookMatch.name : "Custom Mix"} · ${styleLabel} · ${colorLabel}`;
    const resLine = liveStats.inW > 0
      ? `${liveStats.inW}x${liveStats.inH} -> ${liveStats.outW}x${liveStats.outH} (${liveStats.outFormat || "?"})`
      : "Initializing...";
    const fpsLine = `${Number(liveStats.srcFps || 0).toFixed(2)} -> ${Number(liveStats.vfFps || 0).toFixed(2)} fps @ ${Number(liveStats.displayFps || 0).toFixed(1)} Hz`;
    const colorLine = `${liveStats.inGamma || "?"}/${liveStats.inPrimaries || "?"} -> ${liveStats.targetGamma || "?"}/${liveStats.targetPrimaries || "?"}`;
    const gpuName = liveStats.ajiGpu || liveStats.vulkanDevice || s.preferredGpu || "GPU";
    const transferBadge = isAjn
      ? (liveStats.pureReference ? "PURE REF" : liveStats.transferState)
      : (liveStats.rtxVf ? "RTX ACTIVE" : "NATIVE");

    hud.innerHTML = `
      <div class="ajn-stats-hud-head">
        <span>${escapeHtml(pipeLabel)}</span>
        <span class="ajn-badge ${liveStats.transferState === "HDR_BYPASS" ? "warn" : "ok"}">${escapeHtml(transferBadge)}</span>
      </div>
      <div class="ajn-stats-hud-line"><span>GPU:</span> ${escapeHtml(gpuName)} (${escapeHtml(liveStats.gpuApi || "?")} / ${escapeHtml(liveStats.hwdec || "sw")})</div>
      ${isAjn ? `<div class="ajn-stats-hud-line"><span>Look:</span> ${escapeHtml(lookLine)} (Slot ${activeSlot})</div>` : ""}
      <div class="ajn-stats-hud-line"><span>Video:</span> ${escapeHtml(resLine)}</div>
      <div class="ajn-stats-hud-line"><span>Color:</span> ${escapeHtml(colorLine)}</div>
      <div class="ajn-stats-hud-line"><span>Rate:</span> ${escapeHtml(fpsLine)} | Drops: ${Number(liveStats.frameDrops || 0)} | Delay: ${Number(liveStats.delayedFrames || 0)}</div>
      ${liveStats.trtBuilding ? `<div class="ajn-stats-hud-line" style="color:#fcd34d">Building TensorRT engine...</div>` : ""}
      ${isAjn && liveStats.ajiBackend ? `<div class="ajn-stats-hud-line"><span>Engine:</span> ${escapeHtml(liveStats.ajiBackend)}</div>` : ""}
    `;
    hud.hidden = false;
  };

  const renderDrawer = () => {
    const body = els.body();
    if (!body || !drawerOpen) return;
    const savedScrollTop = body.scrollTop;
    ensureTipBar();
    setTipBar(activeTipTitle, activeTipText);

    const s = appState || {};
    const st = liveStats || {};
    const pipeline = st.pipeline || s.activePipeline || "STANDARD_RTX";
    const isAjn = pipeline === "ANIME_JANAI";
    const pureRef = Boolean(st.pureReference);
    const transferState = st.transferState || "UNKNOWN";
    const lookPresets = Array.isArray(s.lookPresets) ? s.lookPresets : [];
    const activeLookKey = s.activeLookKey || "";
    const aiEngine = s.aiEngine || "SUPERSAMPLE_6K";
    const motionMode = s.motionMode || "48";
    const shaderStyle = s.shaderStyle || "EYE_CANDY";
    const colorLook = s.colorLook || "CINEMA";
    const chromaCleanup = s.chromaCleanupEnabled !== false;
    const activeSlot = typeof st.activeSlot === "number" ? st.activeSlot : Number(s.defaultSlot || 0);
    const outFmtLower = String(st.outFormat || "").toLowerCase();
    const aiOutputs444 = outFmtLower
      ? outFmtLower.includes("444")
      : (!pureRef && isAjn && aiEngine !== "OFF" && activeSlot !== 0 && (activeSlot <= 8 || (activeSlot >= 12 && activeSlot <= 17)));
    const isDeepRemaster = aiEngine === "DEEP_REMASTER_6K";
    const isEyeCandy6k = aiEngine === "SUPERSAMPLE_6K";
    const refreshHz = Number(s.displayRefreshHz || 240);
    const isMidHighHz = refreshHz >= 135 && refreshHz <= 170;
    const ultraFpsLabel = isMidHighHz ? "72 fps" : "120 fps";
    const ultraFpsSub = isMidHighHz ? "3x Ultra" : "5x Ultra";
    const highFpsModelLabel = s.supportsNativeFp8 ? "Performance FP8" : "Performance FP16";
    const ultraFpsTip = isMidHighHz
      ? "3x high-refresh motion (72 fps on 24p anime) tuned for your 144–165 Hz display with full Balanced FP16 4K AI."
      : `5x high-refresh motion (120 fps on 24p anime) for 240 Hz displays. Uses the faster ${highFpsModelLabel} AI model so 4K shaders stay fluid with zero drops.`;
    const sdrWhiteNits = Number(st.sdrWhiteNits || 0);
    const effectivePeakNits = Number(st.effectivePeakNits || 0);
    const selectedPeakNits = Number(s.oledTargetPeakNits || 550);
    const customTfix = s.customTemporalFix || "s1";
    const customRife = s.customRifeFactor || "2x";
    const isCustom3xOnHighHz = aiEngine === "CUSTOM" && customRife === "3x" && !isMidHighHz;
    const customOrderNote = describeCustomOrder(customTfix, customRife);
    const hudChecked = isStatsHudVisible(s, st);

    const hdrBanner = isAjn && transferState === "HDR_BYPASS" && !st.userHdrOverride
      ? `<div class="ajn-hdr-banner">
           <div><strong>Native HDR video detected (${escapeHtml(st.inGamma || "pq")}).</strong> Anime upscaling &amp; color looks pause automatically so real HDR highlights stay accurate.</div>
           <button class="panel-button" type="button" data-ajn-action="overrideHdrBypass" data-tip-title="Force AI on HDR" data-tip="Overrides the HDR safety pause for this playback session only.">Force enable anyway for this session</button>
         </div>`
      : "";

    const seriesOverrideSection = s.seriesKey
      ? `<div class="ajn-row" data-tip-title="Remember For This Show" data-tip="Locks this series to AnimeJaNai or Standard/RTX so you never have to switch manually.">
           <div>
             <div class="ajn-row-label">Remember for this series</div>
             <div class="ajn-row-hint">${escapeHtml(s.routeReason || "Auto")}</div>
           </div>
           <select class="ajn-select" data-ajn-select="seriesOverride">
             <option value="AUTO" ${!s.seriesOverride ? "selected" : ""}>Auto</option>
             <option value="ANIME_JANAI" ${s.seriesOverride === "ANIME_JANAI" ? "selected" : ""}>Always AnimeJaNai</option>
             <option value="STANDARD_RTX" ${s.seriesOverride === "STANDARD_RTX" ? "selected" : ""}>Always Standard / RTX</option>
           </select>
         </div>`
      : `<div class="ajn-row-hint">Route: ${escapeHtml(s.routeReason || "Auto")}</div>`;

    const lookCardsHtml = lookPresets.map(p => {
      const selected = isAjn && !pureRef && activeLookKey === p.key;
      const hotkeyHtml = p.shortcutNumber >= 1 && p.shortcutNumber <= 9
        ? `<span class="ajn-hotkey">Ctrl+Shift+${p.shortcutNumber}</span>`
        : "";
      const badgeCls = p.key === "kai_glow_6k"
        ? "ok"
        : (p.key === "deep_remaster_6k" || p.key === "deep_neutral_6k" ? "accent" : "");
      return `
        <button class="ajn-preset-card ${selected ? "selected" : ""}" type="button"
          data-ajn-look="${escapeHtml(p.key)}"
          data-tip-title="${escapeHtml(p.name)}"
          data-tip="${escapeHtml(p.tooltip)}">
          <div>
            <div class="ajn-preset-head">
              <span class="ajn-preset-title">${escapeHtml(p.name)}</span>
              ${p.badge ? `<span class="ajn-badge ${badgeCls}">${escapeHtml(p.badge)}</span>` : ""}
            </div>
            <div class="ajn-preset-sub">${escapeHtml(p.summary)}</div>
          </div>
          ${hotkeyHtml}
        </button>`;
    }).join("");

    const peakOptions = [
      { nits: 350, label: "350 nits · Gentle Specular Lift" },
      { nits: 450, label: "450 nits · True Black 400 OLED" },
      { nits: 550, label: "550 nits · Balanced OLED (Rec)" },
      { nits: 700, label: "700 nits · Vivid Speculars" },
      { nits: 850, label: "850 nits · High Peak OLED" },
      { nits: 1000, label: "1000 nits · Peak 1000 Max" },
    ];

    body.innerHTML = `
      ${hdrBanner}

      ${isAjn ? `
      <div class="ajn-section">
        <div class="ajn-section-title">
          <span>Anime Look Presets ${!activeLookKey && !pureRef ? '<span class="ajn-badge accent" style="margin-left:4px;">Custom Mix</span>' : ""}</span>
          <span class="ajn-hotkey">Ctrl+Shift+0 = A/B</span>
        </div>
        <div class="ajn-row" data-tip-title="Pure Reference A/B Compare" data-tip="Instantly turns off AI upscaling, line shaders, color looks, debanding, and HDR Boost so you can compare against the raw untouched stream. Press Ctrl+Shift+0 anytime.">
          <div>
            <div class="ajn-row-label">Pure Reference A/B Compare</div>
            <div class="ajn-row-hint">Flip everything off &amp; back on to compare live</div>
          </div>
          <button class="ajn-toggle" type="button" role="switch" aria-checked="${pureRef ? "true" : "false"}" data-ajn-toggle="pureReference"></button>
        </div>
        ${isDeepRemaster && s.fullDeepRemaster === false ? '<div class="ajn-hdr-banner">Deep Remaster is using a fallback. Install the complete AI engine for full restoration.</div>' : ""}
        <div class="ajn-preset-list">${lookCardsHtml}</div>
      </div>

      <div class="ajn-section">
        <div class="ajn-section-title">
          <span>Motion Smoothness</span>
          ${isCustom3xOnHighHz
            ? '<span class="ajn-badge accent">Custom: 72 fps (3x)</span>'
            : (isDeepRemaster
              ? '<span class="ajn-badge accent">Deep Remaster 6K</span>'
              : (isEyeCandy6k ? '<span class="ajn-badge ok">24 / 48 / 60 fps in 6K</span>' : '<span class="ajn-badge ok">Works with 4K looks</span>'))}
        </div>
        <div class="ajn-seg-row ${isDeepRemaster ? "" : "four"}">
          <button class="ajn-seg-btn ${motionMode === "24" ? "selected" : ""}" type="button" data-ajn-motion="24"
            data-tip-title="Native (24 fps)"
            data-tip="Keeps native source cadence (24 fps on standard anime) with zero motion interpolation. Keeps TemporalFix active so fine lines stay rock-steady.">
            24 fps<span class="ajn-seg-sub">Native</span>
          </button>
          <button class="ajn-seg-btn ${motionMode === "48" ? "selected" : ""}" type="button" data-ajn-motion="48"
            data-tip-title="Cinema (48 fps)"
            data-tip="${isDeepRemaster ? "Doubles motion after full restoration. Experimental at 6K. Check dropped frames in Stats." : "Adds one frame between each pair of source frames for 48 fps on 24p anime."}">
            48 fps<span class="ajn-seg-sub">${isDeepRemaster ? "2× Experimental" : "2× Cinema"}</span>
          </button>
          ${isDeepRemaster ? "" : `<button class="ajn-seg-btn ${motionMode === "60" ? "selected" : ""}" type="button" data-ajn-motion="60"
            data-tip-title="Smooth (60 fps)"
            data-tip="Higher 2.5x smoothness (60 fps on 24p anime) using RIFE 4.26 Heavy — runs in full Eye Candy 6K and 4K looks.">
            60 fps<span class="ajn-seg-sub">2.5x Smooth</span>
          </button>
          <button class="ajn-seg-btn ${motionMode === "120" && !isCustom3xOnHighHz ? "selected" : ""}" type="button" data-ajn-motion="120"
            data-tip-title="Ultra (${ultraFpsLabel})"
            data-tip="${escapeHtml(ultraFpsTip)}">
            ${ultraFpsLabel}<span class="ajn-seg-sub">${ultraFpsSub}</span>
          </button>`}
        </div>
      </div>

      <div class="ajn-section">
        <div class="ajn-section-title">
          <span>Mix &amp; Match Fine-Tuning</span>
          <span class="ajn-badge">Instant Live Switch</span>
        </div>

        <div class="ajn-sub-label"><span>AI Upscaler</span>${aiEngine === "CUSTOM" ? '<span class="ajn-badge accent">Custom Slot 12</span>' : ""}</div>
        <div class="ajn-seg-row three">
          <button class="ajn-seg-btn ${aiEngine === "SUPERSAMPLE_6K" ? "selected" : ""}" type="button" data-ajn-engine="SUPERSAMPLE_6K"
            data-tip-title="Eye Candy 6K AI (24–60 fps)"
            data-tip="Dual-stage 6K neural pipeline (IllustrationJaNai V3 Denoise -> V3.1 Sharp at 5760x3240) downscaled cleanly to 4K for spotless cel surfaces and anti-aliased thin lines at 24, 48, or 60 fps.">Eye Candy 6K</button>
          <button class="ajn-seg-btn ${aiEngine === "DEEP_REMASTER_6K" ? "selected" : ""}" type="button" data-ajn-engine="DEEP_REMASTER_6K"
            data-tip-title="Deep Remaster 6K AI"
            data-tip="Restores soft detail using the full Deep Remaster process. Optional 2× motion runs after restoration.">Deep Remaster 6K</button>
          <button class="ajn-seg-btn ${aiEngine === "SHARP" ? "selected" : ""}" type="button" data-ajn-engine="SHARP"
            data-tip-title="V3.1 Sharp 4K AI"
            data-tip="Ultra-fast 4K neural upscaler built for every frame rate up to 120 fps.">Sharp 4K</button>
          <button class="ajn-seg-btn ${aiEngine === "NATURAL" ? "selected" : ""}" type="button" data-ajn-engine="NATURAL"
            data-tip-title="V3.1 Natural 4K AI"
            data-tip="Rebuilds 4K detail faithfully while preserving soft shading, painted backgrounds, and original line texture.">Natural 4K</button>
          <button class="ajn-seg-btn ${aiEngine === "OFF" ? "selected" : ""}" type="button" data-ajn-engine="OFF"
            data-tip-title="Shaders Only / AI Off"
            data-tip="Skips CUDA AI upscaling so ArtCNN GPU shaders or the raw video run directly. Motion smoothing still works here.">Off / Shaders</button>
        </div>

        <div class="ajn-sub-label"><span>Line &amp; Detail Polish</span></div>
        <div class="ajn-seg-row three">
          <button class="ajn-seg-btn ${shaderStyle === "KAI_GLOW" ? "selected" : ""}" type="button" data-ajn-shader="KAI_GLOW"
            data-tip-title="Kai Glow" data-tip="Smooths quiet patches of color and lets highlights spill gently into the surrounding picture.">Kai Glow</button>
          <button class="ajn-seg-btn ${shaderStyle === "KAI_INK" ? "selected" : ""}" type="button" data-ajn-shader="KAI_INK"
            data-tip-title="Kai Ink" data-tip="Adds weight to the linework while keeping the light from Kai Glow.">Kai Ink</button>
          <button class="ajn-seg-btn ${shaderStyle === "KAI_HQ" ? "selected" : ""}" type="button" data-ajn-shader="KAI_HQ"
            data-tip-title="Kai HQ" data-tip="Uses the original Anime4K HQ shaders directly on the video. Turns AI upscaling off.">Kai HQ</button>
          <button class="ajn-seg-btn ${shaderStyle === "EYE_CANDY" ? "selected" : ""}" type="button" data-ajn-shader="EYE_CANDY"
            data-tip-title="Eye Candy Polish"
            data-tip="Triple multi-scale whisper-thinning (zero thick ink darkening), edge-stopping 4K depth sculpting, and clean selective optical glow.">Eye Candy</button>
          <button class="ajn-seg-btn ${shaderStyle === "CRISP_SILK" ? "selected" : ""}" type="button" data-ajn-shader="CRISP_SILK"
            data-tip-title="Crisp Silk (Zero Glow)"
            data-tip="Triple multi-scale whisper-thinning and 4K sculpted depth with zero optical glow — razor-clean modern edges.">Crisp Silk</button>
          <button class="ajn-seg-btn ${shaderStyle === "ARTCNN" ? "selected" : ""}" type="button" data-ajn-shader="ARTCNN"
            data-tip-title="ArtCNN GPU Shaders"
            data-tip="Modern ArtCNN neural GPU upscaler + triple whisper-thinning, sculpted depth, and selective glow. Automatically turns CUDA AI off so it works on any GPU.">ArtCNN GPU</button>
          <button class="ajn-seg-btn ${shaderStyle === "NONE" ? "selected" : ""}" type="button" data-ajn-shader="NONE"
            data-tip-title="AI Only (Shaders Off)"
            data-tip="Pure neural upscaling only — leaves line thickness and shading 100% untouched.">AI Only</button>
        </div>

        <div class="ajn-sub-label"><span>Color &amp; Contrast Look</span></div>
        <div class="ajn-seg-row three">
          <button class="ajn-seg-btn ${colorLook === "KAI" ? "selected" : ""}" type="button" data-ajn-color="KAI"
            data-tip-title="Kai color" data-tip="Kai’s deeper shadows and richer color in SDR. With Highlight HDR only the color boost is applied.">Kai</button>
          <button class="ajn-seg-btn ${colorLook === "REFERENCE" ? "selected" : ""}" type="button" data-ajn-color="REFERENCE"
            data-tip-title="Reference Studio Color"
            data-tip="Zero color grading — displays exact original studio contrast, brightness, and saturation.">Reference</button>
          <button class="ajn-seg-btn ${colorLook === "CINEMA" ? "selected" : ""}" type="button" data-ajn-color="CINEMA"
            data-tip-title="Cinema OLED (Recommended)"
            data-tip="Perceptual OKLab 4K OLED mastering: deep sleek blacks, clean luminous midtones, richer color depth, and protected natural skin tones.">Cinema OLED</button>
          <button class="ajn-seg-btn ${colorLook === "DEEP_CONTRAST" ? "selected" : ""}" type="button" data-ajn-color="DEEP_CONTRAST"
            data-tip-title="Deep Contrast"
            data-tip="Adds a deeper moody shadow curve on top of Cinema OLED for dramatic stylized animation.">Deep Contrast</button>
          <button class="ajn-seg-btn ${colorLook === "VIVID_OLED" ? "selected" : ""}" type="button" data-ajn-color="VIVID_OLED"
            data-tip-title="Vivid OLED"
            data-tip="Perceptual OKLab high-vibrancy OLED mastering with jewel-toned shadow richness and natural skin protection.">Vivid OLED</button>
        </div>
      </div>

      <div class="ajn-section">
        <div class="ajn-section-title"><span>OLED Display &amp; Cleanup</span></div>

        <div class="ajn-sub-label"><span>OLED Tone Mode</span></div>
        <div class="ajn-seg-row three">
          <button class="ajn-seg-btn ${s.oledSdrMode === "ACCURATE_SDR" ? "selected" : ""}" type="button" data-ajn-oled="ACCURATE_SDR"
            data-tip-title="Accurate SDR"
            data-tip="Standard SDR video output without extra gamma or HDR expansion.">Accurate SDR</button>
          <button class="ajn-seg-btn ${s.oledSdrMode === "POWER22_SDR" ? "selected" : ""}" type="button" data-ajn-oled="POWER22_SDR"
            data-tip-title="Pure 2.2 Blacks (Recommended)"
            data-tip="Fixes Windows HDR's slightly washed-out gray shadows so OLED blacks stay deep and true without blowing out bright whites.">Pure 2.2 Blacks</button>
          <button class="ajn-seg-btn ${s.oledSdrMode === "HDR_EXPANSION" ? "selected" : ""}" type="button" data-ajn-oled="HDR_EXPANSION"
            data-tip-title="Highlight HDR (Specular Only)"
            data-tip="Highlight-only OLED HDR anchored to your Windows SDR white (${sdrWhiteNits > 0 ? sdrWhiteNits + " nits detected" : "auto"}): keeps faces and dialogue calm SDR while sunlight, fire, and neon glow in HDR.">Highlight HDR</button>
        </div>

        ${s.oledSdrMode === "HDR_EXPANSION" ? `
        ${!pureRef && transferState === "CONFIRMED_SDR" && sdrWhiteNits > 0 ? `<div class="ajn-row-hint">Matched to your display's ${sdrWhiteNits} nit Windows SDR white level.${effectivePeakNits > selectedPeakNits ? ` Effective ceiling raised to ${effectivePeakNits} nits to stay above SDR white.` : ""}</div>` : ""}
        <div class="ajn-row" data-tip-title="HDR Boost Brightness Ceiling" data-tip="Sets how bright HDR Boost stretches peak highlights above your Windows SDR white level. 350–450 nits fits True Black 400 cleanly without blowing out skies; raise to 600+ only in Peak 1000 mode.">
          <div class="ajn-row-label">Brightness Ceiling</div>
          <select class="ajn-select" data-ajn-select="oledPeakNits">
            ${peakOptions.map(o => `<option value="${o.nits}" ${selectedPeakNits === o.nits ? "selected" : ""}>${o.label}</option>`).join("")}
          </select>
        </div>
        <div class="ajn-row" data-tip-title="HDR Highlight Curve" data-tip="Spline gives the smoothest, most natural highlight roll-off without harsh clipping. BT.2446a is the classic broadcast SDR-to-HDR curve.">
          <div class="ajn-row-label">Highlight Curve</div>
          <select class="ajn-select" data-ajn-select="hdrToneMapper">
            <option value="spline" ${s.hdrExpansionToneMapper !== "bt.2446a" ? "selected" : ""}>Spline (Smooth · Rec)</option>
            <option value="bt.2446a" ${s.hdrExpansionToneMapper === "bt.2446a" ? "selected" : ""}>BT.2446a (Broadcast)</option>
          </select>
        </div>` : ""}

        ${shaderStyle === "KAI_HQ" ? "" : `<div class="ajn-row" data-tip-title="Chroma Edge Cleanup (4:2:0 Only)" data-tip="${aiOutputs444 ? "AnimeJaNai 4K AI already outputs full-resolution 16-bit 4:4:4 color, so chroma cleanup isn't needed while AI is on. Keep this on so it automatically cleans 4:2:0 edges if you switch AI Off." : "Active now on 4:2:0 video — uses sharp luma outlines to clean red/blue chroma bleeding along anime lines."}">
          <div>
            <div class="ajn-row-label">Chroma Edge Cleanup ${aiOutputs444 ? '<span class="ajn-badge ok" style="margin-left:4px;">4:4:4 Native</span>' : ""}</div>
            <div class="ajn-row-hint">${aiOutputs444 ? "AI already outputs full 4:4:4 color (auto-used when AI is off)" : "Active on 4:2:0 video — cleans color bleed along lines"}</div>
          </div>
          <button class="ajn-toggle" type="button" role="switch" aria-checked="${chromaCleanup ? "true" : "false"}" data-ajn-toggle="chromaCleanup"></button>
        </div>`}
        <div class="ajn-row" data-tip-title="Debanding" data-tip="Smooths out blocky stair-stepping in blue skies, sunsets, and dark gradient shadows common in compressed anime streams.">
          <div>
            <div class="ajn-row-label">Debanding</div>
            <div class="ajn-row-hint">Smooths gradient stair-stepping in skies &amp; shadows</div>
          </div>
          <button class="ajn-toggle" type="button" role="switch" aria-checked="${s.debandEnabled ? "true" : "false"}" data-ajn-toggle="deband"></button>
        </div>
        <div class="ajn-row" data-tip-title="Static Film Grain" data-tip="Adds subtle monochrome film grain at final display output (after all cleanup and line sharpening, so it never creates dark blotches). Keep off for pure liquid-smooth skin.">
          <div>
            <div class="ajn-row-label">Static Film Grain</div>
            <div class="ajn-row-hint">Optional subtle post-polish grain (off = pure glass skin)</div>
          </div>
          <button class="ajn-toggle" type="button" role="switch" aria-checked="${s.staticGrainEnabled ? "true" : "false"}" data-ajn-toggle="staticGrain"></button>
        </div>
      </div>` : `
      <div class="ajn-section">
        <div class="ajn-section-title"><span>Standard / RTX Video Pipeline</span></div>
        ${!s.runtimeReady ? (
          s.isNvidiaGpu !== false
            ? `<div class="ajn-hdr-banner">
                 <div><strong>AI Upscaling Engine not installed yet.</strong> Download the verified CUDA engine &amp; neural models (~320 MB) once to unlock Eye Candy 6K, Deep Remaster 6K, and RIFE motion smoothing.</div>
                 ${s.installPhase === "installing"
                   ? `<div class="ajn-row-hint" style="margin-top:6px;">${escapeHtml(s.installMessage || "Installing...")} (${Number(s.installProgress || 0)}%)</div>`
                   : `${s.installPhase === "failed" && s.installError ? `<div class="ajn-row-hint" style="color:#fca5a5;margin-top:4px;">${escapeHtml(s.installError)}</div>` : ""}
                      <button class="panel-button primary" type="button" data-ajn-action="installRuntime" style="margin-top:6px;"
                        data-tip-title="Install AI Upscaling Engine"
                        data-tip="Downloads and verifies the official CUDA inference engine, 4K/6K neural models, and RIFE motion models automatically.">
                        ${s.installPhase === "failed" ? "Retry AI Engine Install" : "Install AI Engine (~320 MB)"}
                      </button>`}
               </div>`
            : `<div class="ajn-row-hint">Running standard native playback. AnimeJaNai CUDA AI upscaling requires an NVIDIA RTX GPU.</div>`
        ) : `<div class="ajn-row-hint">Running native D3D11 HDR10 output. Switch to AnimeJaNai Ultra below for Eye Candy 6K, Deep Remaster 6K, perceptual OLED mastering, and RIFE motion smoothing.</div>`}
      </div>`}

      <details class="ajn-details" id="ajnDetailsPipeline" ${!isAjn || advancedOpen ? "open" : ""}>
        <summary>Pipeline &amp; Advanced Custom Slot</summary>
        <div class="ajn-details-body">
          <div class="ajn-row-hint">${escapeHtml(s.preferredGpu || st.vulkanDevice || "NVIDIA GPU")} · ${refreshHz} Hz</div>
          <div class="ajn-seg-row">
            <button class="ajn-seg-btn ${isAjn ? "selected" : ""}" type="button" data-ajn-pipeline="ANIME_JANAI" ${!s.runtimeReady ? "disabled" : ""}
              data-tip-title="AnimeJaNai Ultra Pipeline"
              data-tip="${s.runtimeReady ? "Uses CUDA + Vulkan for real-time 6K/4K AI anime upscaling, Eye Candy whisper-thin lines, OLED mastering, and RIFE motion smoothing." : "Install the AI Upscaling Engine above first (requires an NVIDIA RTX GPU)."}">AnimeJaNai Ultra</button>
            <button class="ajn-seg-btn ${!isAjn ? "selected" : ""}" type="button" data-ajn-pipeline="STANDARD_RTX"
              data-tip-title="Standard / RTX Pipeline"
              data-tip="Uses native Windows D3D11 HDR10 passthrough and NVIDIA RTX Video — best for live-action movies and native 4K HDR.">Standard / RTX</button>
          </div>
          ${seriesOverrideSection}

          ${isAjn ? `
          <div class="ajn-sub-label" style="margin-top:6px;"><span>Custom Slot 12</span></div>
          <div class="ajn-row" data-tip-title="Custom Upscale Model" data-tip="Choose the exact AnimeJaNai V3.1 neural network for Custom Slot 12.">
            <div class="ajn-row-label">Upscale Model</div>
            <select class="ajn-select" id="ajnCustomModel">
              <option value="2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16" ${s.customModel === "2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16" ? "selected" : ""}>V3.1 Sharp (Balanced)</option>
              <option value="2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16" ${s.customModel === "2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16" ? "selected" : ""}>V3.1 Natural (Balanced)</option>
              <option value="2x_IllustrationJaNai_V3denoise_SPAN_S_30k_fp16" ${s.customModel === "2x_IllustrationJaNai_V3denoise_SPAN_S_30k_fp16" ? "selected" : ""}>IllustrationJaNai V3 Denoise</option>
              <option value="2x_APISR_RRDB_GAN_fp16" ${s.customModel === "2x_APISR_RRDB_GAN_fp16" ? "selected" : ""}>APISR RRDB GAN (Classics)</option>
              <option value="2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16" ${s.customModel === "2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16" ? "selected" : ""}>V3.1 Sharp (Perf)</option>
              <option value="2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16" ${s.customModel === "2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16" ? "selected" : ""}>V3.1 Natural (Perf)</option>
            </select>
          </div>
          <div class="ajn-row" data-tip-title="TemporalFix" data-tip="Reads 7 neighboring frames to calm flickering/shimmering fine lines before upscaling. Off allows faster source-res high-FPS RIFE.">
            <div class="ajn-row-label">TemporalFix</div>
            <select class="ajn-select" id="ajnCustomTfix">
              <option value="off" ${customTfix === "off" ? "selected" : ""}>Off</option>
              <option value="s1" ${customTfix === "s1" ? "selected" : ""}>Strength 1 (Subtle)</option>
              <option value="s2" ${customTfix === "s2" ? "selected" : ""}>Strength 2 (Medium)</option>
              <option value="s3" ${customTfix === "s3" ? "selected" : ""}>Strength 3 (Strong)</option>
            </select>
          </div>
          <div class="ajn-row" data-tip-title="Custom RIFE 4.26 Heavy" data-tip="Pick any frame rate multiplier for Custom Slot 12.">
            <div class="ajn-row-label">RIFE v4.26 Heavy</div>
            <select class="ajn-select" id="ajnCustomRife">
              <option value="off" ${customRife === "off" ? "selected" : ""}>Off (24 fps)</option>
              <option value="2x" ${customRife === "2x" ? "selected" : ""}>2x (48 fps)</option>
              <option value="2.5x" ${customRife === "2.5x" ? "selected" : ""}>2.5x (60 fps)</option>
              <option value="3x" ${customRife === "3x" ? "selected" : ""}>3x (72 fps)</option>
              <option value="5x" ${customRife === "5x" ? "selected" : ""}>5x (120 fps)</option>
            </select>
          </div>
          <div class="ajn-row" data-tip-title="480p Two-Stage Upscale" data-tip="Runs older 480p anime through a dedicated SD restoration model first, then 2x HD V3.1 so classics approach 4K clarity.">
            <div class="ajn-row-label">480p 2-Stage SD -&gt; HD</div>
            <button class="ajn-toggle" type="button" role="switch" id="ajnCustomSd2" aria-checked="${s.sdTwoStageUpscale ? "true" : "false"}"></button>
          </div>
          <div class="ajn-order-note" id="ajnCustomOrderNote">${escapeHtml(customOrderNote)}</div>
          <button class="panel-button primary" type="button" data-ajn-action="applyCustomSlot"
            data-tip-title="Apply Custom Slot 12"
            data-tip="Saves and immediately activates your custom model, TemporalFix, and RIFE combination.">Apply Custom Slot 12</button>` : ""}
        </div>
      </details>

      <details class="ajn-details" id="ajnDetailsTelemetry" ${telemetryOpen ? "open" : ""}>
        <summary>Live Telemetry &amp; Stats HUD (Ctrl+Shift+J)</summary>
        <div class="ajn-details-body">
          <div class="ajn-row" data-tip-title="On-Screen Stats HUD" data-tip="Shows live resolution, frame rate, dropped frames, active Look, and GPU engine in the top-left corner while watching. Press Ctrl+Shift+J anytime.">
            <div class="ajn-row-label">Show Stats HUD Overlay</div>
            <button class="ajn-toggle" type="button" role="switch" aria-checked="${hudChecked ? "true" : "false"}" data-ajn-toggle="statsHud"></button>
          </div>
          <div class="ajn-stats-grid">
            <div><div class="ajn-stat-k">Resolution</div><div class="ajn-stat-v" id="ajnStatRes">${st.inW ? `${st.inW}x${st.inH} -> ${st.outW}x${st.outH}` : "—"}</div></div>
            <div><div class="ajn-stat-k">Format / HWDec</div><div class="ajn-stat-v" id="ajnStatFmt">${escapeHtml(`${st.outFormat || "—"} / ${st.hwdec || "—"}`)}</div></div>
            <div><div class="ajn-stat-k">Frame Rate</div><div class="ajn-stat-v" id="ajnStatFps">${st.vfFps ? `${Number(st.srcFps || 0).toFixed(2)} -> ${Number(st.vfFps || 0).toFixed(2)} fps` : "—"}</div></div>
            <div><div class="ajn-stat-k">Drops / Delayed</div><div class="ajn-stat-v" id="ajnStatDrops">${Number(st.frameDrops || 0)} / ${Number(st.delayedFrames || 0)}</div></div>
            <div><div class="ajn-stat-k">Source Color</div><div class="ajn-stat-v" id="ajnStatInColor">${escapeHtml(`${st.inGamma || "—"} / ${st.inPrimaries || "—"}`)}</div></div>
            <div><div class="ajn-stat-k">Target Output</div><div class="ajn-stat-v" id="ajnStatOutColor">${escapeHtml(`${st.targetGamma || "—"} / ${st.targetPrimaries || "—"}`)}</div></div>
          </div>
        </div>
      </details>
    `;
    body.scrollTop = savedScrollTop;
    lastDrawerStructuralKey = computeStructuralKey();
  };

  const bindEvents = () => {
    const body = els.body();
    if (!body || body.dataset.ajnBound === "1") return;
    body.dataset.ajnBound = "1";

    body.addEventListener("pointerover", event => {
      const tipEl = event.target.closest("[data-tip]");
      if (tipEl && body.contains(tipEl)) {
        setTipBar(tipEl.dataset.tipTitle || "", tipEl.dataset.tip || "");
      }
    });

    body.addEventListener("pointerleave", () => {
      setTipBar("", "");
    });

    body.addEventListener("focusin", event => {
      const tipEl = event.target.closest("[data-tip]");
      if (tipEl && body.contains(tipEl)) {
        setTipBar(tipEl.dataset.tipTitle || "", tipEl.dataset.tip || "");
      }
    });

    body.addEventListener("toggle", event => {
      const el = event.target;
      if (el && el.id === "ajnDetailsPipeline") advancedOpen = Boolean(el.open);
      else if (el && el.id === "ajnDetailsTelemetry") telemetryOpen = Boolean(el.open);
    }, true);

    body.addEventListener("click", event => {
      event.stopPropagation();
      const target = event.target.closest("button");
      if (!target) return;

      if (target.dataset.ajnLook) {
        const key = target.dataset.ajnLook;
        postCommand({ action: "selectLookPreset", key });
        const title = target.dataset.tipTitle || key;
        const suffix = (key === "deep_remaster_6k" || key === "deep_neutral_6k") ? " (24 fps)" : "";
        showToast(`Look: ${title}${suffix}`);
        return;
      }
      if (target.dataset.ajnMotion) {
        const mode = target.dataset.ajnMotion;
        const prevEngine = appState && appState.aiEngine;
        postCommand({ action: "setMotionMode", mode });
        if (prevEngine === "SUPERSAMPLE_6K" && mode === "120") {
          showToast(`Motion: ${target.dataset.tipTitle || mode} (switched to 4K Sharp AI)`);
        } else {
          showToast(`Motion: ${target.dataset.tipTitle || mode}`);
        }
        return;
      }
      if (target.dataset.ajnEngine) {
        const nextEngine = target.dataset.ajnEngine;
        const wasGpuOnly = appState && (appState.shaderStyle === "KAI_HQ" || appState.shaderStyle === "ARTCNN" || appState.shaderStyle === "ANIME4K");
        postCommand({ action: "setAiEngine", engine: nextEngine });
        if (nextEngine === "DEEP_REMASTER_6K") {
          showToast(wasGpuOnly ? "Deep Remaster 6K active (Eye Candy polish)" : "Deep Remaster 6K active");
        } else if (nextEngine === "SUPERSAMPLE_6K") {
          showToast(wasGpuOnly ? "Eye Candy 6K active (Eye Candy polish)" : "Eye Candy 6K active");
        } else if (wasGpuOnly && nextEngine !== "OFF") {
          showToast("Switched Line Polish to Eye Candy for AI upscaling");
        }
        return;
      }
      if (target.dataset.ajnShader) {
        const nextStyle = target.dataset.ajnShader;
        const hadAi = appState && appState.aiEngine && appState.aiEngine !== "OFF";
        postCommand({ action: "setShaderStyle", style: nextStyle });
        if (["ARTCNN", "KAI_HQ"].includes(nextStyle) && hadAi) {
          showToast(`${SHADER_LABELS[nextStyle]} active (AI upscaling off)`);
        }
        return;
      }
      if (target.dataset.ajnColor) {
        postCommand({ action: "setColorLook", look: target.dataset.ajnColor });
        return;
      }
      if (target.dataset.ajnSlot !== undefined) {
        const slot = Number(target.dataset.ajnSlot);
        postCommand({ action: "selectSlot", slot, allowHdrOverride: false });
        return;
      }
      if (target.dataset.ajnPipeline) {
        postCommand({ action: "switchPipeline", pipeline: target.dataset.ajnPipeline });
        return;
      }
      if (target.dataset.ajnOled) {
        postCommand({ action: "setOledSdrMode", mode: target.dataset.ajnOled });
        return;
      }
      if (target.dataset.ajnToggle) {
        const next = target.getAttribute("aria-checked") !== "true";
        const kind = target.dataset.ajnToggle;
        if (kind === "pureReference") postCommand({ action: "togglePureReference", enabled: next });
        else if (kind === "chromaCleanup") postCommand({ action: "setChromaCleanup", enabled: next });
        else if (kind === "deband") postCommand({ action: "setDeband", enabled: next });
        else if (kind === "staticGrain") postCommand({ action: "setStaticGrain", enabled: next });
        else if (kind === "statsHud") postCommand({ action: "toggleStatsHud", visible: next });
        return;
      }
      if (target.id === "ajnCustomSd2") {
        const next = target.getAttribute("aria-checked") !== "true";
        target.setAttribute("aria-checked", next ? "true" : "false");
        return;
      }
      if (target.dataset.ajnAction === "overrideHdrBypass") {
        postCommand({ action: "overrideHdrBypass", enabled: true });
        return;
      }
      if (target.dataset.ajnAction === "installRuntime") {
        postCommand({ action: "installRuntime" });
        showToast("Downloading AI Upscaling Engine...");
        return;
      }
      if (target.dataset.ajnAction === "applyCustomSlot") {
        const modelEl = document.getElementById("ajnCustomModel");
        const tfixEl = document.getElementById("ajnCustomTfix");
        const rifeEl = document.getElementById("ajnCustomRife");
        const sd2El = document.getElementById("ajnCustomSd2");
        postCommand({
          action: "updateCustomSlot",
          model: modelEl ? modelEl.value : "",
          temporalFix: tfixEl ? tfixEl.value : "s1",
          rifeFactor: rifeEl ? rifeEl.value : "2.5x",
          sdTwoStageUpscale: sd2El ? sd2El.getAttribute("aria-checked") === "true" : true,
        });
        showToast("Applied Custom Slot 12");
      }
    });

    body.addEventListener("change", event => {
      event.stopPropagation();
      const sel = event.target.closest("select");
      if (!sel) return;
      if (sel.id === "ajnCustomTfix" || sel.id === "ajnCustomRife") {
        const tfixEl = document.getElementById("ajnCustomTfix");
        const rifeEl = document.getElementById("ajnCustomRife");
        const noteEl = document.getElementById("ajnCustomOrderNote");
        if (noteEl && tfixEl && rifeEl) {
          noteEl.textContent = describeCustomOrder(tfixEl.value, rifeEl.value);
        }
        return;
      }
      const kind = sel.dataset.ajnSelect;
      if (kind === "seriesOverride") {
        postCommand({ action: "setSeriesOverride", pipeline: sel.value });
      } else if (kind === "oledPeakNits") {
        postCommand({ action: "setOledPeakNits", nits: Number(sel.value) });
      } else if (kind === "hdrToneMapper") {
        postCommand({ action: "setHdrToneMapper", mapper: sel.value });
      }
    });
  };

  window.animeJaNaiState = nextState => {
    appState = nextState || {};
    renderHud();
    if (drawerOpen) {
      const key = computeStructuralKey();
      if (key !== lastDrawerStructuralKey) renderDrawer();
      else updateDrawerTelemetryOnly();
    }
  };

  window.animeJaNaiStats = nextStats => {
    liveStats = nextStats || {};
    renderHud();
    if (drawerOpen) {
      const key = computeStructuralKey();
      const activeTag = document.activeElement && document.activeElement.tagName;
      if (key !== lastDrawerStructuralKey && activeTag !== "SELECT") {
        renderDrawer();
      } else {
        updateDrawerTelemetryOnly();
      }
    }
  };

  window.animeJaNaiToast = showToast;

  window.animeJaNaiUi = {
    onDrawerVisibilityChanged(open) {
      drawerOpen = Boolean(open);
      bindEvents();
      postCommand({ action: "setDrawerOpen", open: drawerOpen });
      if (drawerOpen) renderDrawer();
      else {
        lastDrawerStructuralKey = "";
        setTipBar("", "");
      }
    },
  };
})();
