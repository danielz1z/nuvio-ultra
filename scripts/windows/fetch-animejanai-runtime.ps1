[CmdletBinding()]
param(
    [switch]$LibmpvOnly,
    [switch]$WithTensorRT,
    [switch]$Force,
    [string]$RuntimeRoot = "",
    [string]$LibmpvStageDir = ""
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

if ([string]::IsNullOrWhiteSpace($RuntimeRoot)) {
    $RuntimeRoot = Join-Path $env:LOCALAPPDATA "NuvioUltra\animejanai"
}
if ([string]::IsNullOrWhiteSpace($LibmpvStageDir)) {
    $repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
    $LibmpvStageDir = Join-Path $repoRoot "build\animejanai-libmpv"
}

# Pinned AnimeJaNai 3.13.0 component versions & SHA-256 hashes
$Pins = @{
    AnimeJaNaiVersion       = "3.13.0"
    AnimeJaNaiRepoCommit    = "fc00085c77a10f59111d89ef7289719c0e09d6f5"
    MpvForkVersion          = "2026-11-15-41868e1757-addons-43698509897"
    MpvForkBuildDate        = "20261115"
    MpvForkGitHash          = "41868e1757"
    MpvMetadataSha256       = "e4c506afa6bcd07ce0dc1ebf2b8b4772b76f4e7785a4dbf095950c15930ca65c"
    AjiVersion              = "v0.35.1"
    AjiSha256Win            = "e113f45eb0d651941aa2c949f06954613dcc0a948227951467b9d54a8d47fed7"
    CudartVersion           = "13.4.49"
    CudartSha256Win         = "e6663f3d3e8949eedc2d5ab92c7c5b9fa3f2a222086d91c42bfc5a38bf2b0225"
    RifeModelsVersion       = "models-rife-fp16-2"
    RifeModelsAsset         = "rife-fp16-2.7z"
    RifeModelsSha256        = "85fa8aa7408f82636f53a3179998e021708746ff85c7468ae11a0d3157af1451"
    AjiRuntimeVersion       = "v0.3.0"
    AjiRuntimeSha256Win     = "f25b32c9f02e8227a7c33b63e55c88d43de7ec8d1b876f9199169050f17b85b4"
    RuntimePackTag          = "runtime-2"
    RuntimeIndexSha256Win   = "5b6f0450ba4eed34d6e25dde072ce1298f083d91d142fd858495483e7711aea1"
}

$OnnxModels = [ordered]@{
    "2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16.onnx"                  = "b308e93c3dda3c4f9f968295b2b7b8d1c0583a711bca53a08d51134d9d1cbd5c"
    "2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16.onnx"               = "7b804d87320f37b7269d6e27796046fbd975e95e2aa1f65d5557f52a36282716"
    "2x_AnimeJaNai_HD_V3.1Sharp1_Balanced_SPANF3_b8f64_unshuffle_fp16.onnx"            = "dde763c8202cfebac5ec030ea6644f3ee339ea35bbda8a76e257405399552f0f"
    "2x_AnimeJaNai_HD_V3.1Sharp1_Performance_SPANF3_b5f48_unshuffle_fp16.onnx"         = "72246eded3aab52f8d1a71613c0a1d900734b358d1820b62eb36f1ed376e1cf4"
    "2x_AnimeJaNai_SD_V1beta34_Compact_1x3xHxW_dyn-HW_strong_fp16_op21_dynamo.onnx"    = "ded46591ddfaeb22b3daaf84ad7b36838335aa3efca66acfa36177ce4ab21eb5"
    "temporalfix_s1_v1.1_op18_fp16.onnx"                                               = "90deed0d4b672c918e112a760107455a9a1689db22b5b45311b23953ab3dd35f"
    "temporalfix_s2_v1_op18_fp16.onnx"                                                 = "9d6c7f6f3d63ebe5b4db0d715f9760c949d7dc1fe8142fce48ccfedcca62a477"
    "temporalfix_s3_v1_op18_fp16.onnx"                                                 = "671aa090c89fa048dd3051551fe34f081291a902713831afedafa17fb7dda333"
}

$Shaders = [ordered]@{
    "noise_static_luma.hook"   = "9544d7e0ce1b31648531ee616ff028a18a6c8ca3eeef690dfdd6ea98c0a2ba31"
    "noise_static_chroma.hook" = "cfc9c22d38b0195de5596ad681d501cf5fe2e62e24b2ce26f75ad870d198d748"
}

$InferenceDir = Join-Path $RuntimeRoot "inference"
$OnnxDir      = Join-Path $RuntimeRoot "onnx"
$RifeDir      = Join-Path $RuntimeRoot "rife"
$ShadersDir   = Join-Path $RuntimeRoot "shaders"
$CacheDir     = Join-Path $RuntimeRoot "_downloads"
$TempDir      = Join-Path $RuntimeRoot "_extract_tmp"

foreach ($dir in @($RuntimeRoot, $InferenceDir, $OnnxDir, $RifeDir, $ShadersDir, $CacheDir, $LibmpvStageDir)) {
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
}

function Get-Sha256Hex([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Assert-Sha256([string]$Path, [string]$Expected) {
    $actual = Get-Sha256Hex $Path
    if ($actual -ne $Expected.ToLowerInvariant()) {
        throw "SHA-256 mismatch for $(Split-Path -Leaf $Path)`n  expected: $Expected`n  actual:   $actual"
    }
    Write-Host "  [ok] sha256 verified: $(Split-Path -Leaf $Path)"
}

function Download-Verified([string]$Url, [string]$DestPath, [string]$ExpectedSha256) {
    if (-not $Force -and (Test-Path -LiteralPath $DestPath)) {
        if ($ExpectedSha256) {
            if ((Get-Sha256Hex $DestPath) -eq $ExpectedSha256.ToLowerInvariant()) {
                Write-Host "  [cached] $(Split-Path -Leaf $DestPath)"
                return
            }
            Write-Host "  [redownload] hash mismatch on cached $(Split-Path -Leaf $DestPath)"
        } else {
            Write-Host "  [cached] $(Split-Path -Leaf $DestPath)"
            return
        }
    }
    Write-Host "  [download] $Url"
    $tmp = "$DestPath.part"
    if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Force }
    & curl.exe -fL --retry 3 --retry-delay 2 --silent --show-error -o $tmp $Url
    if ($LASTEXITCODE -ne 0) {
        throw "curl failed ($LASTEXITCODE) downloading $Url"
    }
    Move-Item -LiteralPath $tmp -Destination $DestPath -Force
    if ($ExpectedSha256) {
        Assert-Sha256 $DestPath $ExpectedSha256
    }
}

function Find-SevenZip {
    $cmd = Get-Command 7z.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($candidate in @(
        "C:\Program Files\7-Zip\7z.exe",
        "C:\Program Files (x86)\7-Zip\7z.exe"
    )) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    return $null
}

function Extract-Archive([string]$ArchivePath, [string]$OutDir) {
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
    if ($ArchivePath -like "*.7z") {
        $sevenZip = Find-SevenZip
        if ($sevenZip) {
            & $sevenZip x -y "-o$OutDir" $ArchivePath | Out-Null
            if ($LASTEXITCODE -eq 0) { return }
            Write-Warning "7z.exe failed ($LASTEXITCODE) on $ArchivePath; falling back to tar.exe"
        }
    }
    & tar.exe -xf $ArchivePath -C $OutDir
    if ($LASTEXITCODE -ne 0) {
        throw "tar.exe failed ($LASTEXITCODE) extracting $ArchivePath"
    }
}

function Reset-TempDir {
    if (Test-Path -LiteralPath $TempDir) { Remove-Item -LiteralPath $TempDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $TempDir | Out-Null
}

Write-Host "=== 1. Staging forked libmpv-2.dll ($($Pins.MpvForkVersion)) ==="
$mpvReleaseBase = "https://github.com/the-database/mpv-winbuild/releases/download/$($Pins.MpvForkVersion)"
$mpvMetadataPath = Join-Path $CacheDir "mpv-addon-native-x86_64.json"
Download-Verified "$mpvReleaseBase/mpv-addon-native-x86_64.json" $mpvMetadataPath $Pins.MpvMetadataSha256
$mpvMetadata = Get-Content -LiteralPath $mpvMetadataPath -Raw | ConvertFrom-Json

$requiredNativeFiles = @{}
foreach ($prop in $mpvMetadata.files.PSObject.Properties) {
    $fileName = $prop.Name
    $fileHash = if ($prop.Value -is [string]) { $prop.Value } elseif ($prop.Value.PSObject.Properties["sha256"]) { $prop.Value.sha256 } else { $null }
    if ($fileName -like "*.dll") {
        $requiredNativeFiles[$fileName] = $fileHash
    }
}
if (-not $requiredNativeFiles.ContainsKey("libmpv-2.dll")) {
    throw "mpv-addon-native-x86_64.json did not list libmpv-2.dll"
}

$needMpvExtract = $Force.IsPresent
foreach ($dllName in $requiredNativeFiles.Keys) {
    $staged = Join-Path $LibmpvStageDir $dllName
    if (-not (Test-Path -LiteralPath $staged)) {
        $needMpvExtract = $true
        break
    }
    if ($requiredNativeFiles[$dllName] -and (Get-Sha256Hex $staged) -ne $requiredNativeFiles[$dllName].ToLowerInvariant()) {
        $needMpvExtract = $true
        break
    }
}

if ($needMpvExtract) {
    foreach ($prefix in @("mpv-dev", "mpv")) {
        $asset = "$prefix-x86_64-$($Pins.MpvForkBuildDate)-git-$($Pins.MpvForkGitHash).7z"
        $archive = Join-Path $CacheDir $asset
        Download-Verified "$mpvReleaseBase/$asset" $archive ""
        Reset-TempDir
        Write-Host "  [extract] $asset"
        Extract-Archive $archive $TempDir
        foreach ($dllName in $requiredNativeFiles.Keys) {
            $found = Get-ChildItem -LiteralPath $TempDir -Recurse -File -Filter $dllName | Select-Object -First 1
            if ($found) {
                $dest = Join-Path $LibmpvStageDir $dllName
                Copy-Item -LiteralPath $found.FullName -Destination $dest -Force
            }
        }
    }
    foreach ($dllName in $requiredNativeFiles.Keys) {
        $dest = Join-Path $LibmpvStageDir $dllName
        if (-not (Test-Path -LiteralPath $dest)) {
            throw "Missing expected native DLL after extraction: $dllName"
        }
        if ($requiredNativeFiles[$dllName]) {
            Assert-Sha256 $dest $requiredNativeFiles[$dllName]
        }
    }
} else {
    Write-Host "  [ok] Staged libmpv DLLs already verified in $LibmpvStageDir"
}

if ($LibmpvOnly) {
    if (Test-Path -LiteralPath $TempDir) {
        Remove-Item -LiteralPath $TempDir -Recurse -Force
    }
    Write-Host ""
    Write-Host "AnimeJaNai $($Pins.AnimeJaNaiVersion) libmpv fork staged cleanly!"
    Write-Host "  libmpv staged : $LibmpvStageDir"
    Write-Host "  DLLs          : $(($requiredNativeFiles.Keys | Sort-Object) -join ', ')"
    return
}

Write-Host "=== 2. Installing libaji ($($Pins.AjiVersion)) + CUDA runtime ($($Pins.CudartVersion)) ==="
$ajiZip = Join-Path $CacheDir "aji-windows-x64-$($Pins.AjiVersion).zip"
Download-Verified "https://github.com/the-database/animejanai-inference/releases/download/$($Pins.AjiVersion)/aji-windows-x64.zip" $ajiZip $Pins.AjiSha256Win
if ($Force -or -not (Test-Path -LiteralPath (Join-Path $InferenceDir "aji.dll")) -or -not (Test-Path -LiteralPath (Join-Path $InferenceDir "aji_cuda.dll"))) {
    Write-Host "  [extract] aji-windows-x64.zip -> $InferenceDir"
    Extract-Archive $ajiZip $InferenceDir
} else {
    Write-Host "  [ok] aji.dll + aji_cuda.dll already installed"
}

$cudartStem = "cuda_cudart-windows-x86_64-$($Pins.CudartVersion)-archive"
$cudartZip = Join-Path $CacheDir "$cudartStem.zip"
Download-Verified "https://developer.download.nvidia.com/compute/cuda/redist/cuda_cudart/windows-x86_64/$cudartStem.zip" $cudartZip $Pins.CudartSha256Win
if ($Force -or -not (Test-Path -LiteralPath (Join-Path $InferenceDir "cudart64_13.dll"))) {
    Reset-TempDir
    Write-Host "  [extract] cudart64_13.dll -> $InferenceDir"
    Extract-Archive $cudartZip $TempDir
    $cudartDll = Get-ChildItem -LiteralPath $TempDir -Recurse -File -Filter "cudart64_13.dll" | Select-Object -First 1
    if (-not $cudartDll) { throw "cudart64_13.dll not found in CUDA archive" }
    Copy-Item -LiteralPath $cudartDll.FullName -Destination (Join-Path $InferenceDir "cudart64_13.dll") -Force
    $cudaLic = Get-ChildItem -LiteralPath $TempDir -Recurse -File -Filter "LICENSE" | Select-Object -First 1
    if ($cudaLic) {
        Copy-Item -LiteralPath $cudaLic.FullName -Destination (Join-Path $InferenceDir "CUDA_LICENSE.txt") -Force
    }
} else {
    Write-Host "  [ok] cudart64_13.dll already installed"
}

Write-Host "=== 3. Installing AnimeJaNai V3.1 + SD + TemporalFix ONNX models ==="
$rawBase = "https://raw.githubusercontent.com/the-database/mpv-AnimeJaNai/$($Pins.AnimeJaNaiRepoCommit)/BuildMpvUpscale2xAnimeJaNai/mpv-upscale-2x_animejanai"
foreach ($name in $OnnxModels.Keys) {
    $dest = Join-Path $OnnxDir $name
    Download-Verified "$rawBase/animejanai/onnx/$name" $dest $OnnxModels[$name]
}

Write-Host "=== 4. Installing static grain shaders ==="
foreach ($name in $Shaders.Keys) {
    $dest = Join-Path $ShadersDir $name
    Download-Verified "$rawBase/portable_config/shaders/$name" $dest $Shaders[$name]
}

Write-Host "=== 5. Installing RIFE fp16 models ($($Pins.RifeModelsVersion)) ==="
$rifeArchive = Join-Path $CacheDir $Pins.RifeModelsAsset
Download-Verified "https://github.com/the-database/animejanai-inference/releases/download/$($Pins.RifeModelsVersion)/$($Pins.RifeModelsAsset)" $rifeArchive $Pins.RifeModelsSha256
$existingRife = @(Get-ChildItem -LiteralPath $RifeDir -Recurse -File -Filter "*.onnx" -ErrorAction SilentlyContinue)
if ($Force -or $existingRife.Count -lt 10) {
    Write-Host "  [extract] $($Pins.RifeModelsAsset) -> $RifeDir"
    Extract-Archive $rifeArchive $RifeDir
} else {
    Write-Host "  [ok] $($existingRife.Count) RIFE ONNX models already installed"
}

if ($WithTensorRT) {
    Write-Host "=== 6. Installing optional TensorRT shared runtime pack via aji-runtime ==="
    $ajiRtZip = Join-Path $CacheDir "aji-runtime-windows-x64-$($Pins.AjiRuntimeVersion).zip"
    Download-Verified "https://github.com/the-database/aji-runtime/releases/download/$($Pins.AjiRuntimeVersion)/aji-runtime-windows-x64.zip" $ajiRtZip $Pins.AjiRuntimeSha256Win
    Reset-TempDir
    Extract-Archive $ajiRtZip $TempDir
    $ajiRtExe = Get-ChildItem -LiteralPath $TempDir -Recurse -File -Filter "aji-runtime.exe" | Select-Object -First 1
    if (-not $ajiRtExe) { throw "aji-runtime.exe not found in archive" }
    $ajiRtDest = Join-Path $RuntimeRoot "aji-runtime.exe"
    Copy-Item -LiteralPath $ajiRtExe.FullName -Destination $ajiRtDest -Force
    $indexUrl = "https://github.com/the-database/animejanai-inference/releases/download/$($Pins.RuntimePackTag)/index-windows-x64.json"
    & $ajiRtDest ensure --index $indexUrl --index-sha256 $Pins.RuntimeIndexSha256Win --consumer $InferenceDir
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "aji-runtime ensure exited with $LASTEXITCODE (optional TRT pack)"
    }
}

if (Test-Path -LiteralPath $TempDir) {
    Remove-Item -LiteralPath $TempDir -Recurse -Force
}

$rifeFiles = @(Get-ChildItem -LiteralPath $RifeDir -Recurse -File -Filter "*.onnx" | Sort-Object Name)
$rife4262 = $rifeFiles | Where-Object { $_.Name -match "426|4\.26|4262" } | Select-Object -ExpandProperty Name

$manifest = [ordered]@{
    animeJaNaiVersion = $Pins.AnimeJaNaiVersion
    ajiVersion        = $Pins.AjiVersion
    mpvForkVersion    = $Pins.MpvForkVersion
    cudartVersion     = $Pins.CudartVersion
    rifeModelsVersion = $Pins.RifeModelsVersion
    runtimeRoot       = $RuntimeRoot
    libmpvStageDir    = $LibmpvStageDir
    stagedLibmpvDlls  = @($requiredNativeFiles.Keys | Sort-Object)
    onnxModelCount    = $OnnxModels.Count
    rifeModelCount    = $rifeFiles.Count
    rife426Matches    = @($rife4262)
    installedAtUtc    = (Get-Date).ToUniversalTime().ToString("o")
}
$manifestPath = Join-Path $RuntimeRoot "runtime-manifest.json"
$manifest | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $manifestPath -Encoding UTF8

Write-Host ""
Write-Host "AnimeJaNai $($Pins.AnimeJaNaiVersion) runtime ready!"
Write-Host "  libmpv staged : $LibmpvStageDir"
Write-Host "  runtime root  : $RuntimeRoot"
Write-Host "  ONNX models   : $($OnnxModels.Count)"
Write-Host "  RIFE models   : $($rifeFiles.Count) (4.26 matches: $($rife4262 -join ', '))"
