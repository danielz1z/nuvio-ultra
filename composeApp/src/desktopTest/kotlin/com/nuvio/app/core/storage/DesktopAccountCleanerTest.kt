package com.nuvio.app.core.storage

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsTaskHandle
import com.nuvio.app.features.player.SubtitleAddonRequest
import com.nuvio.app.features.streams.StreamSubtitle
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DesktopAccountCleanerTest {

    @Test
    fun allowlist_wipe_preserves_device_state_scrubs_downloads_and_rejects_stale_callbacks() {
        val tempRoot = Files.createTempDirectory("nuvio-cleaner-test")
        try {
            val registry = DesktopStorageRegistry(tempRoot)

            // 1. Populate preserved device/app-local stores
            val serverStore = registry.store("server_configuration")
            serverStore.putBoolean("custom_enabled", true)
            serverStore.putString("backend_url", "https://nuvio.blobs.id")

            val animeStore = registry.store("nuvio_animejanai")
            animeStore.putString("preset_slot", "4")
            animeStore.putString("precision", "fp8")

            val windowStore = registry.store("nuvio_window_state")
            windowStore.putString("mode", "maximized")

            val rendererStore = registry.store("nuvio_desktop_renderer")
            rendererStore.putString("backend", "vulkan")

            // 2. Create nested device asset files under rootDir
            val downloadedVideo = tempRoot.resolve("downloads/ep1.mkv")
            val subtitleFont = tempRoot.resolve("subtitle-fonts/font.ttf")
            val asrModel = tempRoot.resolve("audiosync/asr/model.bin")
            listOf(downloadedVideo, subtitleFont, asrModel).forEach { file ->
                Files.createDirectories(file.parent)
                Files.writeString(file, "asset-${file.fileName}")
            }

            // 3. Populate account/credential stores that MUST be wiped
            val authStore = registry.store("nuvio_auth")
            authStore.putString("anonymous_user_id", "anon-123")
            val profilesStore = registry.store("nuvio_profiles")
            profilesStore.putString("profiles", "[{\"id\":1}]")
            val addonsStore = registry.store("nuvio_addons")
            addonsStore.putString("addons_1", "[\"https://aiostreams.blobs.id/manifest.json\"]")
            val libraryStore = registry.store("nuvio_library")
            libraryStore.putString("library_1", "[{\"id\":\"tt123\"}]")
            val traktStore = registry.store("nuvio_trakt_auth")
            traktStore.putString("access_token_1", "secret-trakt-token")
            val mediaServerCreds = registry.store("server_credentials")
            mediaServerCreds.putString("token", "secret-plex-token")

            // 4. Populate real serialized DownloadItem entries across multiple profiles
            val downloadsStore = registry.store("nuvio_downloads")
            val completedProfile1 = sampleDownloadItem(
                id = "dl-completed-1",
                status = DownloadStatus.Completed,
                localFileUri = downloadedVideo.toUri().toString(),
                sourceUrl = "https://cdn.example.invalid/signed/ep1.mkv?token=topsecret1",
                authToken = "Bearer secret-auth-1",
                cookie = "session=secret-cookie-1",
            )
            val activeProfile1 = sampleDownloadItem(
                id = "dl-active-1",
                status = DownloadStatus.Downloading,
                localFileUri = null,
                sourceUrl = "https://cdn.example.invalid/signed/ep2.mkv?token=topsecret2",
                authToken = "Bearer secret-auth-2",
                cookie = "session=secret-cookie-2",
            )
            val completedProfile2 = sampleDownloadItem(
                id = "dl-completed-2",
                status = DownloadStatus.Completed,
                localFileUri = downloadedVideo.toUri().toString(),
                sourceUrl = "https://cdn.example.invalid/signed/p2.mkv?token=topsecret3",
                authToken = "Bearer secret-auth-3",
                cookie = "session=secret-cookie-3",
            )
            downloadsStore.putString(
                ProfileScopedKey.of("downloads", 1),
                DownloadsCodec.encodeItems(listOf(completedProfile1, activeProfile1)),
            )
            downloadsStore.putString(
                ProfileScopedKey.of("downloads", 2),
                DownloadsCodec.encodeItems(listOf(completedProfile2)),
            )

            // 5. Simulate an in-flight download callback that read pre-sign-out state and paused before writing
            val handleCancelled = AtomicBoolean(false)
            val preSignOutGeneration = DownloadsRepository.seedInMemoryForTest(
                items = listOf(completedProfile1, activeProfile1),
                handle = activeProfile1.id to object : DownloadsTaskHandle {
                    override fun cancel() {
                        handleCancelled.set(true)
                    }
                },
            )
            val callbackReadPreState = CountDownLatch(1)
            val allowCallbackWrite = CountDownLatch(1)
            val staleCallbackApplied = AtomicBoolean(true)

            val callbackThread = Thread {
                // Callback has already captured preSignOutGeneration & old item before sign-out runs
                callbackReadPreState.countDown()
                assertTrue(allowCallbackWrite.await(5, TimeUnit.SECONDS))
                val wrote = DownloadsRepository.applyMutationIfGenerationMatches(
                    expectedGeneration = preSignOutGeneration,
                    downloadId = activeProfile1.id,
                    savePayload = { payload ->
                        downloadsStore.putString(ProfileScopedKey.of("downloads", 1), payload)
                    },
                ) { current ->
                    current.copy(downloadedBytes = 123_456L)
                }
                staleCallbackApplied.set(wrote)
            }
            callbackThread.start()
            assertTrue(callbackReadPreState.await(5, TimeUnit.SECONDS))

            // 6. Execute sign-out cleanup against the disposable registry
            DownloadsRepository.scrubForAccountSignOut(
                loadForProfile = { profileId ->
                    downloadsStore.getString(ProfileScopedKey.of("downloads", profileId))
                },
                saveForProfile = { profileId, payload ->
                    downloadsStore.putString(ProfileScopedKey.of("downloads", profileId), payload)
                },
                removeForProfile = { profileId ->
                    downloadsStore.remove(ProfileScopedKey.of("downloads", profileId))
                },
            )
            PlatformLocalAccountDataCleaner.wipeRegistry(registry)

            // 7. Release the paused stale callback and wait for it to finish
            allowCallbackWrite.countDown()
            callbackThread.join(5_000L)
            assertFalse(callbackThread.isAlive, "Callback thread should have finished")
            assertTrue(handleCancelled.get(), "Active download handle must be cancelled on sign-out")
            assertFalse(staleCallbackApplied.get(), "Stale pre-sign-out callback write must be rejected")

            // 8. Verify singleton Store coherence on the original registry (no split caches)
            assertSame(serverStore, registry.store("server_configuration"))
            assertSame(animeStore, registry.store("nuvio_animejanai"))
            assertSame(authStore, registry.store("nuvio_auth"))
            assertNull(authStore.getString("anonymous_user_id"))
            assertNull(traktStore.getString("access_token_1"))

            // 9. Reopen a fresh registry over the same temp root and verify disk state
            val reopened = DesktopStorageRegistry(tempRoot)

            // Preserved settings match after reopen
            assertEquals(true, reopened.store("server_configuration").getBoolean("custom_enabled"))
            assertEquals("https://nuvio.blobs.id", reopened.store("server_configuration").getString("backend_url"))
            assertEquals("4", reopened.store("nuvio_animejanai").getString("preset_slot"))
            assertEquals("fp8", reopened.store("nuvio_animejanai").getString("precision"))
            assertEquals("maximized", reopened.store("nuvio_window_state").getString("mode"))
            assertEquals("vulkan", reopened.store("nuvio_desktop_renderer").getString("backend"))

            // Nested device asset files survived intact
            assertTrue(downloadedVideo.exists())
            assertTrue(subtitleFont.exists())
            assertTrue(asrModel.exists())

            // Account/credential files deleted & reopen empty
            listOf(
                "nuvio_auth",
                "nuvio_profiles",
                "nuvio_addons",
                "nuvio_library",
                "nuvio_trakt_auth",
                "server_credentials",
            ).forEach { name ->
                assertFalse(tempRoot.resolve("$name.properties").exists(), "$name.properties should be deleted")
            }
            assertNull(reopened.store("nuvio_auth").getString("anonymous_user_id"))
            assertNull(reopened.store("nuvio_trakt_auth").getString("access_token_1"))
            assertNull(reopened.store("server_credentials").getString("token"))

            // Scrubbed downloads decode cleanly across both profiles and retain playable localFileUri
            val reopenedDownloads = reopened.store("nuvio_downloads")
            val rawProfile1 = assertNotNull(reopenedDownloads.getString(ProfileScopedKey.of("downloads", 1)))
            val rawProfile2 = assertNotNull(reopenedDownloads.getString(ProfileScopedKey.of("downloads", 2)))
            listOf(rawProfile1, rawProfile2).forEach { raw ->
                assertFalse(raw.contains("topsecret"), "Signed sourceUrl must be scrubbed")
                assertFalse(raw.contains("secret-auth"), "Authorization header must be scrubbed")
                assertFalse(raw.contains("secret-cookie"), "Cookie header must be scrubbed")
                assertFalse(raw.contains("sub-secret"), "Credential-bearing subtitle URLs must be scrubbed")
            }

            val itemsProfile1 = DownloadsCodec.decodeItems(rawProfile1)
            assertEquals(1, itemsProfile1.size, "Active download must be removed and completed item preserved")
            val clean1 = itemsProfile1.single()
            assertEquals(completedProfile1.id, clean1.id)
            assertTrue(clean1.isPlayable)
            assertEquals(downloadedVideo.toUri().toString(), clean1.localFileUri)
            assertEquals("", clean1.sourceUrl)
            assertTrue(clean1.sourceHeaders.isEmpty())
            assertTrue(clean1.sourceResponseHeaders.isEmpty())
            assertTrue(clean1.subtitleRequests.isEmpty())
            assertTrue(clean1.sourceSubtitles.isEmpty())

            val itemsProfile2 = DownloadsCodec.decodeItems(rawProfile2)
            assertEquals(1, itemsProfile2.size)
            val clean2 = itemsProfile2.single()
            assertTrue(clean2.isPlayable)
            assertEquals("", clean2.sourceUrl)
            assertTrue(clean2.sourceHeaders.isEmpty())
            assertTrue(clean2.sourceResponseHeaders.isEmpty())
            assertTrue(clean2.subtitleRequests.isEmpty())
            assertTrue(clean2.sourceSubtitles.isEmpty())
        } finally {
            DownloadsRepository.clearLocalState()
            deleteRecursively(tempRoot)
        }
    }

    private fun sampleDownloadItem(
        id: String,
        status: DownloadStatus,
        localFileUri: String?,
        sourceUrl: String,
        authToken: String,
        cookie: String,
    ): DownloadItem = DownloadItem(
        id = id,
        contentType = "series",
        parentMetaId = "tt12345",
        parentMetaType = "series",
        videoId = "tt12345:1:1",
        title = "Frieren",
        seasonNumber = 1,
        episodeNumber = 1,
        episodeTitle = "The Journey's End",
        streamTitle = "1080p REMUX",
        providerName = "AIOStreams",
        sourceUrl = sourceUrl,
        sourceHeaders = mapOf("Authorization" to authToken, "Cookie" to cookie),
        sourceResponseHeaders = mapOf("Set-Cookie" to cookie),
        subtitleRequests = listOf(
            SubtitleAddonRequest(
                url = "https://subs.example.invalid/subtitles?key=sub-secret",
                addonId = "subsense",
                addonName = "Subsense",
            ),
        ),
        sourceSubtitles = listOf(
            StreamSubtitle(
                url = "https://subs.example.invalid/track.ass?token=sub-secret",
                language = "eng",
                name = "English",
                headers = mapOf("Authorization" to authToken),
            ),
        ),
        localFileUri = localFileUri,
        fileName = "ep1.mkv",
        status = status,
        downloadedBytes = 1024L,
        totalBytes = 1024L,
        createdAtEpochMs = 1_700_000_000_000L,
        updatedAtEpochMs = 1_700_000_000_000L,
    )

    private fun deleteRecursively(root: Path) {
        if (!root.exists()) return
        Files.walk(root).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { path ->
                runCatching { Files.deleteIfExists(path) }
            }
        }
    }
}
