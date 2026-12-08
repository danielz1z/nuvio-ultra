package com.nuvio.app.core.storage

internal actual object PlatformLocalAccountDataCleaner {
    internal val accountStoreNames = listOf(
        "nuvio_auth",
        "nuvio_profiles",
        "nuvio_avatars",
        "nuvio_profile_pin_cache",
        "nuvio_member_access",
        "server_credentials",
        "nuvio_addons",
        "nuvio_plugins",
        "nuvio_library",
        "nuvio_library_display_settings",
        "nuvio_home_catalog_settings",
        "nuvio_collections",
        "nuvio_collection_mobile_settings",
        "nuvio_watched",
        "nuvio_watch_progress",
        "nuvio_continue_watching_preferences",
        "nuvio_continue_watching_enrichment",
        "nuvio_discover_selection",
        "nuvio_search_history",
        "nuvio_custom_poster_url",
        "episode_shuffle",
        "nuvio_resume_prompt",
        "nuvio_binge_group_cache",
        "nuvio_stream_link_cache",
        "nuvio_episode_release_notifications",
        "nuvio_trakt_auth",
        "nuvio_trakt_library",
        "nuvio_trakt_settings",
        "nuvio_trakt_comments",
        "nuvio_simkl_auth",
        "nuvio_simkl_sync",
        "nuvio_mdblist_auth",
        "nuvio_mdblist_settings",
        "nuvio_mdblist_sync",
        "nuvio_tmdb_settings",
        "nuvio_debrid_settings",
        "nuvio_stream_badge_settings",
        "torrent_settings",
        "nuvio_player_settings",
        "nuvio_player_track_preferences",
        "nuvio_theme_settings",
        "nuvio_poster_card_style",
        "nuvio_card_depth_style",
        "nuvio_meta_screen_settings",
        "nuvio_season_view_mode",
        "nuvio_discord_rich_presence",
    )

    internal fun wipeRegistry(registry: DesktopStorageRegistry) {
        registry.wipeStores(accountStoreNames)
    }

    actual fun wipe() {
        wipeRegistry(DesktopStorage.defaultRegistry)
    }
}
