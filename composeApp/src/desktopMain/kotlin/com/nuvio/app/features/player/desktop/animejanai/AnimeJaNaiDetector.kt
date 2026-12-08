package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.features.player.DesktopAnimePlaybackContext

internal data class AnimeJaNaiRouteDecision(
    val pipeline: DesktopVideoPipeline,
    val reason: String,
    val isSeriesOverride: Boolean = false,
)

internal object AnimeJaNaiDetector {
    private val HDR_OR_DOLBY_VISION_REGEX = Regex("""(?i)\b(hdr|hdr10\+?|dv|dolby\s*vision|hlg)\b""")

    fun resolvePipeline(
        settings: AnimeJaNaiSettingsState,
        runtimeReady: Boolean,
        context: DesktopAnimePlaybackContext?,
        manualSessionOverride: DesktopVideoPipeline? = null,
    ): AnimeJaNaiRouteDecision {
        if (!runtimeReady) {
            return AnimeJaNaiRouteDecision(DesktopVideoPipeline.STANDARD_RTX, "AnimeJaNai runtime not installed")
        }

        if (manualSessionOverride != null) {
            return AnimeJaNaiRouteDecision(manualSessionOverride, "Manual session override")
        }

        val seriesKey = context?.seriesKey?.takeIf(String::isNotBlank)
        if (seriesKey != null) {
            settings.perSeriesOverrides[seriesKey]?.let { overridePipeline ->
                return AnimeJaNaiRouteDecision(
                    pipeline = overridePipeline,
                    reason = "Per-series override",
                    isSeriesOverride = true,
                )
            }
        }

        when (settings.routingMode) {
            AnimeJaNaiRoutingMode.ALWAYS_ANIME_JANAI -> {
                return AnimeJaNaiRouteDecision(DesktopVideoPipeline.ANIME_JANAI, "Routing set to Always AnimeJaNai")
            }
            AnimeJaNaiRoutingMode.STANDARD_RTX_ONLY -> {
                return AnimeJaNaiRouteDecision(DesktopVideoPipeline.STANDARD_RTX, "Routing set to Standard / RTX Only")
            }
            AnimeJaNaiRoutingMode.AUTO -> Unit
        }

        if (context == null) {
            return AnimeJaNaiRouteDecision(DesktopVideoPipeline.STANDARD_RTX, "No media metadata")
        }

        val streamMetadataText = buildString {
            context.streamFilename?.let { appendLine(it) }
            context.streamName?.let { appendLine(it) }
            context.streamDescription?.let { appendLine(it) }
            append(context.contentTitle.orEmpty())
        }
        if (HDR_OR_DOLBY_VISION_REGEX.containsMatchIn(streamMetadataText)) {
            return AnimeJaNaiRouteDecision(DesktopVideoPipeline.STANDARD_RTX, "HDR / Dolby Vision metadata detected")
        }

        val ids = listOfNotNull(context.videoId, context.parentMetaId)
        val hasAnimeId = ids.any { id ->
            id.startsWith("kitsu:", ignoreCase = true) ||
                id.startsWith("mal:", ignoreCase = true) ||
                id.startsWith("anilist:", ignoreCase = true)
        }
        if (hasAnimeId) {
            return AnimeJaNaiRouteDecision(DesktopVideoPipeline.ANIME_JANAI, "Anime catalog ID")
        }

        if (context.genres.any { it.equals("anime", ignoreCase = true) }) {
            return AnimeJaNaiRouteDecision(DesktopVideoPipeline.ANIME_JANAI, "Anime genre")
        }

        val isAnimationFromJapan = context.genres.any { it.equals("animation", ignoreCase = true) } &&
            isJapan(context.country)
        if (isAnimationFromJapan) {
            return AnimeJaNaiRouteDecision(DesktopVideoPipeline.ANIME_JANAI, "Japanese animation metadata")
        }

        return AnimeJaNaiRouteDecision(DesktopVideoPipeline.STANDARD_RTX, "Live-action / non-anime content")
    }

    private fun isJapan(country: String?): Boolean =
        country?.split(',')?.any { token ->
            val value = token.trim()
            value.equals("japan", ignoreCase = true) || value.equals("jp", ignoreCase = true)
        } == true
}
