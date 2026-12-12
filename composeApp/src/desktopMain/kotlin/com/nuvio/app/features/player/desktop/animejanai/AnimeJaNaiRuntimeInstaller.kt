package com.nuvio.app.features.player.desktop.animejanai

import com.nuvio.app.features.player.desktop.DesktopHostOs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

internal enum class AnimeJaNaiInstallPhase(val wireValue: String) {
    IDLE("idle"),
    INSTALLING("installing"),
    COMPLETED("completed"),
    FAILED("failed"),
}

internal data class AnimeJaNaiInstallState(
    val phase: AnimeJaNaiInstallPhase = AnimeJaNaiInstallPhase.IDLE,
    val message: String = "",
    val progress: Float = 0f,
    val errorMessage: String? = null,
)

internal object AnimeJaNaiRuntimeInstaller {
    private const val ANIME_JANAI_REPO_COMMIT = "fc00085c77a10f59111d89ef7289719c0e09d6f5"
    private const val AJI_VERSION = "v0.35.1"
    private const val AJI_SHA256 = "e113f45eb0d651941aa2c949f06954613dcc0a948227951467b9d54a8d47fed7"
    private const val CUDART_VERSION = "13.4.49"
    private const val CUDART_SHA256 = "e6663f3d3e8949eedc2d5ab92c7c5b9fa3f2a222086d91c42bfc5a38bf2b0225"
    private const val RIFE_TAG = "models-rife-fp16-2"
    private const val RIFE_ASSET = "rife-fp16-2.7z"
    private const val RIFE_SHA256 = "85fa8aa7408f82636f53a3179998e021708746ff85c7468ae11a0d3157af1451"

    private const val AJI_URL =
        "https://github.com/the-database/animejanai-inference/releases/download/$AJI_VERSION/aji-windows-x64.zip"
    private const val CUDART_URL =
        "https://developer.download.nvidia.com/compute/cuda/redist/cuda_cudart/windows-x86_64/cuda_cudart-windows-x86_64-$CUDART_VERSION-archive.zip"
    private const val RIFE_URL =
        "https://github.com/the-database/animejanai-inference/releases/download/$RIFE_TAG/$RIFE_ASSET"
    private const val RAW_ONNX_BASE =
        "https://raw.githubusercontent.com/the-database/mpv-AnimeJaNai/$ANIME_JANAI_REPO_COMMIT/BuildMpvUpscale2xAnimeJaNai/mpv-upscale-2x_animejanai/animejanai/onnx"

    private const val APISR_MODEL_FILE = "2x_APISR_RRDB_GAN_fp16.onnx"
    private const val APISR_MODEL_URL =
        "https://huggingface.co/Xenova/2x_APISR_RRDB_GAN_generator-onnx/resolve/main/onnx/model_fp16.onnx"
    internal const val APISR_MODEL_SHA256 =
        "658eb8808a80e4904f1e3c6845b1917cf1e88b6a0594e2013b583741a6f8aa79"

    private const val ILLUS_DENOISE_MODEL_FILE = "2x_IllustrationJaNai_V3denoise_SPAN_S_30k_fp16.onnx"
    private const val ILLUS_DENOISE_ZIP_URL =
        "https://github.com/the-database/MangaJaNai/releases/download/3.0.0/IllustrationJaNai_V3denoise_onnx.zip"
    private const val ILLUS_DENOISE_ZIP_SHA256 =
        "86d393d5c55a7ac0df986cd42e79a0351ecf89b370752f79d4fd0a9cf3f2aa58"
    internal const val ILLUS_DENOISE_MODEL_SHA256 =
        "cd0344ebae36281206827954b730e0f944ce961dbbe059a41a083014f3e7c03a"

    internal val PINNED_ONNX_MODELS: Map<String, String> = linkedMapOf(
        "2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16.onnx" to
            "b308e93c3dda3c4f9f968295b2b7b8d1c0583a711bca53a08d51134d9d1cbd5c",
        "2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16.onnx" to
            "7b804d87320f37b7269d6e27796046fbd975e95e2aa1f65d5557f52a36282716",
        "2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16.onnx" to
            "dde763c8202cfebac5ec030ea6644f3ee339ea35bbda8a76e257405399552f0f",
        "2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16.onnx" to
            "72246eded3aab52f8d1a71613c0a1d900734b358d1820b62eb36f1ed376e1cf4",
        "2x_AnimeJaNai_SD_V1beta34_Compact_1x3xHxW_dyn-HW_strong_fp16_op21_dynamo.onnx" to
            "ded46591ddfaeb22b3daaf84ad7b36838335aa3efca66acfa36177ce4ab21eb5",
        "temporalfix_s1_v1.1_op18_fp16.onnx" to
            "90deed0d4b672c918e112a760107455a9a1689db22b5b45311b23953ab3dd35f",
        "temporalfix_s2_v1_op18_fp16.onnx" to
            "9d6c7f6f3d63ebe5b4db0d715f9760c949d7dc1fe8142fce48ccfedcca62a477",
        "temporalfix_s3_v1_op18_fp16.onnx" to
            "671aa090c89fa048dd3051551fe34f081291a902713831afedafa17fb7dda333",
    )

    internal val PINNED_EXTRA_MODELS: Map<String, String> = linkedMapOf(
        APISR_MODEL_FILE to APISR_MODEL_SHA256,
        ILLUS_DENOISE_MODEL_FILE to ILLUS_DENOISE_MODEL_SHA256,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = AtomicBoolean(false)
    private val _state = MutableStateFlow(AnimeJaNaiInstallState())
    val state: StateFlow<AnimeJaNaiInstallState> = _state.asStateFlow()

    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build()
    }

    fun startInstall(
        runtimeRoot: File = AnimeJaNaiRuntimeProbe.runtimeRoot().toFile(),
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) {
            _state.value = AnimeJaNaiInstallState(
                phase = AnimeJaNaiInstallPhase.FAILED,
                errorMessage = "AnimeJaNai AI upscaling is only supported on Windows.",
            )
            onComplete?.invoke(false)
            return
        }
        if (!inFlight.compareAndSet(false, true)) return

        scope.launch {
            val ok = try {
                installBlocking(runtimeRoot)
                true
            } catch (t: Throwable) {
                _state.value = AnimeJaNaiInstallState(
                    phase = AnimeJaNaiInstallPhase.FAILED,
                    message = "Install failed",
                    errorMessage = t.message ?: t.javaClass.simpleName,
                )
                false
            } finally {
                inFlight.set(false)
            }
            onComplete?.invoke(ok)
        }
    }

    internal fun installBlocking(runtimeRoot: File) {
        val inferenceDir = File(runtimeRoot, "inference").apply { mkdirs() }
        val onnxDir = File(runtimeRoot, "onnx").apply { mkdirs() }
        val rifeDir = File(runtimeRoot, "rife").apply { mkdirs() }
        val shadersDir = File(runtimeRoot, "shaders").apply { mkdirs() }
        val tempDir = File(runtimeRoot, "_install_tmp").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        // Weighted progress milestones across the 4 stages
        try {
            // Stage 1: libaji inference DLLs (0.00 -> 0.20)
            if (!File(inferenceDir, "aji.dll").isFile || !File(inferenceDir, "aji_cuda.dll").isFile) {
                val ajiZip = File(tempDir, "aji-windows-x64.zip")
                downloadAndVerify(
                    url = AJI_URL,
                    dest = ajiZip,
                    expectedSha256 = AJI_SHA256,
                    label = "Downloading AI inference engine",
                    baseProgress = 0.00f,
                    spanProgress = 0.16f,
                )
                publishInstalling("Extracting AI inference engine...", 0.18f)
                extractZipAll(ajiZip, inferenceDir)
                ajiZip.delete()
            } else {
                publishInstalling("AI inference engine already installed", 0.20f)
            }

            // Stage 2: NVIDIA CUDA runtime (0.20 -> 0.35)
            if (!File(inferenceDir, "cudart64_13.dll").isFile) {
                val cudartZip = File(tempDir, "cudart.zip")
                downloadAndVerify(
                    url = CUDART_URL,
                    dest = cudartZip,
                    expectedSha256 = CUDART_SHA256,
                    label = "Downloading NVIDIA CUDA runtime",
                    baseProgress = 0.20f,
                    spanProgress = 0.12f,
                )
                publishInstalling("Extracting CUDA runtime...", 0.33f)
                extractZipMatching(cudartZip, inferenceDir) { entryName ->
                    val leaf = entryName.substringAfterLast('/')
                    when (leaf) {
                        "cudart64_13.dll" -> "cudart64_13.dll"
                        "LICENSE" -> "CUDA_LICENSE.txt"
                        else -> null
                    }
                }
                if (!File(inferenceDir, "cudart64_13.dll").isFile) {
                    error("CUDA runtime archive did not contain cudart64_13.dll")
                }
                cudartZip.delete()
            } else {
                publishInstalling("CUDA runtime already installed", 0.35f)
            }

            // Stage 3: AnimeJaNai V3.1 + SD + TemporalFix + 6K Remaster ONNX models (0.35 -> 0.68)
            val modelEntries = PINNED_ONNX_MODELS.entries.toList()
            val perModelSpan = 0.22f / modelEntries.size.coerceAtLeast(1)
            modelEntries.forEachIndexed { idx, (fileName, expectedHash) ->
                val dest = File(onnxDir, fileName)
                val base = 0.35f + idx * perModelSpan
                if (dest.isFile && sha256Hex(dest).equals(expectedHash, ignoreCase = true)) {
                    publishInstalling("Verified model ${idx + 1}/${modelEntries.size}", base + perModelSpan)
                } else {
                    downloadAndVerify(
                        url = "$RAW_ONNX_BASE/$fileName",
                        dest = dest,
                        expectedSha256 = expectedHash,
                        label = "Downloading upscale model ${idx + 1}/${modelEntries.size}",
                        baseProgress = base,
                        spanProgress = perModelSpan,
                    )
                }
            }

            // Stage 3b: APISR Deep Remaster + IllustrationJaNai V3 Denoise 6K models (0.57 -> 0.68)
            val apisrDest = File(onnxDir, APISR_MODEL_FILE)
            if (apisrDest.isFile && sha256Hex(apisrDest).equals(APISR_MODEL_SHA256, ignoreCase = true)) {
                publishInstalling("Verified Deep Remaster 6K model", 0.61f)
            } else {
                downloadAndVerify(
                    url = APISR_MODEL_URL,
                    dest = apisrDest,
                    expectedSha256 = APISR_MODEL_SHA256,
                    label = "Downloading Deep Remaster 6K model",
                    baseProgress = 0.57f,
                    spanProgress = 0.04f,
                )
            }

            val illusDest = File(onnxDir, ILLUS_DENOISE_MODEL_FILE)
            if (illusDest.isFile && sha256Hex(illusDest).equals(ILLUS_DENOISE_MODEL_SHA256, ignoreCase = true)) {
                publishInstalling("Verified Eye Candy 6K model", 0.68f)
            } else {
                val illusZip = File(tempDir, "IllustrationJaNai_V3denoise_onnx.zip")
                downloadAndVerify(
                    url = ILLUS_DENOISE_ZIP_URL,
                    dest = illusZip,
                    expectedSha256 = ILLUS_DENOISE_ZIP_SHA256,
                    label = "Downloading Eye Candy 6K model",
                    baseProgress = 0.61f,
                    spanProgress = 0.06f,
                )
                publishInstalling("Extracting Eye Candy 6K model...", 0.67f)
                extractZipMatching(illusZip, onnxDir) { entryName ->
                    val leaf = entryName.substringAfterLast('/')
                    if (leaf.contains("SPAN_S_30k_fp16", ignoreCase = true) && leaf.endsWith(".onnx", ignoreCase = true)) {
                        ILLUS_DENOISE_MODEL_FILE
                    } else {
                        null
                    }
                }
                illusZip.delete()
                if (!illusDest.isFile || !sha256Hex(illusDest).equals(ILLUS_DENOISE_MODEL_SHA256, ignoreCase = true)) {
                    illusDest.delete()
                    error("Eye Candy 6K model extraction integrity check failed")
                }
            }

            // Stage 4: RIFE v4.26 Heavy motion models (0.68 -> 0.96)
            if (!File(rifeDir, "rife_v4.26_heavy.onnx").isFile) {
                val rifeArchive = File(tempDir, RIFE_ASSET)
                downloadAndVerify(
                    url = RIFE_URL,
                    dest = rifeArchive,
                    expectedSha256 = RIFE_SHA256,
                    label = "Downloading RIFE motion models",
                    baseProgress = 0.68f,
                    spanProgress = 0.22f,
                )
                publishInstalling("Extracting RIFE motion models...", 0.92f)
                extractArchiveWithWindowsTar(rifeArchive, rifeDir)
                rifeArchive.delete()
                if (!File(rifeDir, "rife_v4.26_heavy.onnx").isFile) {
                    error("RIFE archive extraction did not produce rife_v4.26_heavy.onnx")
                }
            } else {
                publishInstalling("RIFE motion models already installed", 0.96f)
            }

            // Stage 5: Bundled shaders & cache refresh (0.96 -> 1.00)
            publishInstalling("Syncing bundled Nuvio Ultra shaders...", 0.98f)
            AnimeJaNaiRuntimeProbe.invalidateCache()
            AnimeJaNaiRuntimeProbe.ensureBundledShadersExtracted(shadersDir)

            _state.value = AnimeJaNaiInstallState(
                phase = AnimeJaNaiInstallPhase.COMPLETED,
                message = "AI upscaling engine ready!",
                progress = 1f,
                errorMessage = null,
            )
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun publishInstalling(message: String, progress: Float) {
        _state.value = AnimeJaNaiInstallState(
            phase = AnimeJaNaiInstallPhase.INSTALLING,
            message = message,
            progress = progress.coerceIn(0f, 1f),
            errorMessage = null,
        )
    }

    private fun downloadAndVerify(
        url: String,
        dest: File,
        expectedSha256: String,
        label: String,
        baseProgress: Float,
        spanProgress: Float,
    ) {
        dest.parentFile?.mkdirs()
        val partFile = File(dest.parentFile, "${dest.name}.part")
        if (partFile.exists()) partFile.delete()

        publishInstalling("$label...", baseProgress)
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMinutes(5))
            .header("User-Agent", "NuvioUltra/1.0")
            .GET()
            .build()

        val resp = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream())
        if (resp.statusCode() !in 200..299) {
            resp.body().close()
            error("Download failed (HTTP ${resp.statusCode()}) for ${dest.name}")
        }

        val totalBytes = resp.headers().firstValueAsLong("content-length").orElse(-1L)
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        var lastEmitNs = 0L

        resp.body().use { input ->
            FileOutputStream(partFile).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    digest.update(buf, 0, read)
                    downloaded += read
                    val now = System.nanoTime()
                    if (now - lastEmitNs > 150_000_000L) {
                        lastEmitNs = now
                        val frac = if (totalBytes > 0) (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0.5f
                        val pct = if (totalBytes > 0) " (${(frac * 100).toInt()}%)" else " (${downloaded / (1024 * 1024)} MB)"
                        publishInstalling("$label$pct...", baseProgress + spanProgress * frac)
                    }
                }
            }
        }

        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
            partFile.delete()
            error("Integrity check failed for ${dest.name} (SHA-256 mismatch)")
        }

        Files.move(partFile.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    internal fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun extractZipAll(zipFile: File, outDir: File) {
        val canonicalOut = outDir.canonicalPath
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val target = File(outDir, entry.name)
                if (!target.canonicalPath.startsWith(canonicalOut + File.separator)) {
                    error("Unsafe zip entry path: ${entry.name}")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out -> zis.copyTo(out) }
                }
                zis.closeEntry()
            }
        }
    }

    internal fun extractZipMatching(
        zipFile: File,
        outDir: File,
        renameTarget: (entryName: String) -> String?,
    ) {
        val canonicalOut = outDir.canonicalPath
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val destName = renameTarget(entry.name.replace('\\', '/'))
                    if (destName != null) {
                        val target = File(outDir, destName)
                        if (!target.canonicalPath.startsWith(canonicalOut + File.separator)) {
                            error("Unsafe zip target path: $destName")
                        }
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out -> zis.copyTo(out) }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun extractArchiveWithWindowsTar(archiveFile: File, outDir: File) {
        outDir.mkdirs()
        val proc = ProcessBuilder("tar.exe", "-xf", archiveFile.absolutePath, "-C", outDir.absolutePath)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().use { it.readText().trim() }
        val finished = proc.waitFor(120, TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            error("Timed out extracting ${archiveFile.name}")
        }
        if (proc.exitValue() != 0) {
            error("Failed to extract ${archiveFile.name} via tar.exe (exit ${proc.exitValue()}): $output")
        }
    }
}
