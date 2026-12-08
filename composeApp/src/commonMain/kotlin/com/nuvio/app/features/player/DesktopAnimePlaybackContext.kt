package com.nuvio.app.features.player

import androidx.compose.runtime.compositionLocalOf

internal data class DesktopAnimePlaybackContext(
    val parentMetaId: String? = null,
    val parentMetaType: String? = null,
    val videoId: String? = null,
    val streamFilename: String? = null,
    val streamName: String? = null,
    val streamDescription: String? = null,
    val contentTitle: String? = null,
    val genres: List<String> = emptyList(),
    val country: String? = null,
    val onRequestStatePreservingReload: ((onBeforeReload: () -> Unit) -> Unit)? = null,
) {
    val seriesKey: String?
        get() = parentMetaId?.takeIf(String::isNotBlank) ?: videoId?.takeIf(String::isNotBlank)
}

internal val LocalDesktopAnimeContext = compositionLocalOf<DesktopAnimePlaybackContext?> { null }
