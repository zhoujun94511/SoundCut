<#
.SYNOPSIS
  SoundCut Android One-Click Build, Packaging & Signing Script (Windows PowerShell 5.1 / 7).

.EXAMPLE
  .\scripts\build_android.ps1 -BuildType release -AutoInitKeystore -RunTests
  .\scripts\build_android.ps1 -BuildType debug -Install
  .\scripts\build_android.ps1 -BuildType release -Format aab -AppId com.soundcut.app
#>
[CmdletBinding()]
param(
    [ValidateSet("debug", "release")]
    [string]$BuildType = "release",
    [ValidateSet("apk", "aab")]
    [string]$Format = "apk",
    [string]$AppId = "",
    [string]$Serial = "",
    [switch]$AutoInitKeystore,
    [switch]$RunTests,
    [switch]$Install,
    [switch]$Online
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$DistDir     = Join-Path $ProjectRoot "dist\android"
$SignScript  = Join-Path $PSScriptRoot "sign_keystore.ps1"

function Write-Ok([string]$Msg)   { Write-Host "  [OK]   $Msg" -ForegroundColor Green }
function Write-Info([string]$Msg) { Write-Host "  [INFO] $Msg" -ForegroundColor Cyan }
function Write-Warn([string]$Msg) { Write-Host "  [WARN] $Msg" -ForegroundColor Yellow }
function Write-Err([string]$Msg)  { Write-Host "  [ERR]  $Msg" -ForegroundColor Red }

Write-Host "============================================================" -ForegroundColor DarkCyan
Write-Host "  SoundCut Android Packaging Pipeline ($BuildType / $Format)" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor DarkCyan

# 1. Resolve GRADLE_USER_HOME & gradlew.bat (local-first)
if (-not $env:GRADLE_USER_HOME) {
    $env:GRADLE_USER_HOME = Join-Path $env:USERPROFILE ".gradle"
}
$gradlewBat = Join-Path $ProjectRoot "gradlew.bat"
if (Test-Path $gradlewBat) {
    $gradleExe = $gradlewBat
} elseif (Get-Command "gradle" -ErrorAction SilentlyContinue) {
    $gradleExe = (Get-Command "gradle").Source
} else {
    throw "Neither gradlew.bat nor gradle found."
}
Write-Ok "Gradle: $gradleExe (GRADLE_USER_HOME=$($env:GRADLE_USER_HOME))"

# 2. Ensure local.properties points to a valid local Android SDK (auto-repair stale cross-OS paths)
$localProps = Join-Path $ProjectRoot "local.properties"
if (Test-Path $localProps) {
    $lpRaw = Get-Content $localProps -Raw -ErrorAction SilentlyContinue
    if ($lpRaw -match "/Users/|/Library/") {
        Write-Warn "Removing stale macOS local.properties..."
        Remove-Item $localProps -Force
    }
}
if (-not (Test-Path $localProps)) {
    $sdkCandidates = @(
        $env:ANDROID_HOME,
        $env:ANDROID_SDK_ROOT,
        (Join-Path $env:LOCALAPPDATA "Android\Sdk")
    ) | Where-Object { $_ -and (Test-Path $_) }
    $sdkDir = $sdkCandidates | Select-Object -First 1
    if ($sdkDir) {
        $escapedSdk = $sdkDir.Replace("\", "\\").Replace(":", "\:")
        $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
        [System.IO.File]::WriteAllText($localProps, "sdk.dir=$escapedSdk`n", $utf8NoBom)
        Write-Ok "Auto-generated local.properties -> $sdkDir"
    }
}

# 3. Manifest zero-sensitive-permission privacy boundary check
$manifestPath = Join-Path $ProjectRoot "app\src\main\AndroidManifest.xml"
$manifestText = Get-Content $manifestPath -Raw
foreach ($forbidden in @("android.permission.INTERNET", "MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO")) {
    if ($manifestText -match $forbidden) {
        throw "Privacy gate violation: forbidden permission '$forbidden' found in AndroidManifest.xml"
    }
}
Write-Ok "Privacy gate: Zero network / broad storage permissions"

# 4. Ensure Release signing config is present before invoking Gradle
if ($BuildType -eq "release") {
    $ksProps = Join-Path $ProjectRoot "keystore.properties"
    $hasEnvSigning = $env:ANDROID_KEYSTORE_PATH -and $env:ANDROID_KEYSTORE_PASSWORD -and $env:ANDROID_KEY_ALIAS -and $env:ANDROID_KEY_PASSWORD
    if ((-not (Test-Path $ksProps)) -and (-not $hasEnvSigning)) {
        if ($AutoInitKeystore) {
            Write-Info "Initializing local release keystore via sign_keystore.ps1..."
            & $SignScript -Action init
        } else {
            throw "Release signing config missing. Pass -AutoInitKeystore, run '.\scripts\sign_keystore.ps1 -Action init', or configure keystore.properties."
        }
    }
}

# 5. Assemble Gradle tasks (prefer --offline first, controlled fallback if cache misses)
$gradleArgs = @()
if ($RunTests) {
    $gradleArgs += @(":app:testDebugUnitTest", ":app:lintDebug")
}
$capType = if ($BuildType -eq "release") { "Release" } else { "Debug" }
$taskName = if ($Format -eq "aab") { ":app:bundle$capType" } else { ":app:assemble$capType" }
$gradleArgs += $taskName

if ($AppId) {
    $gradleArgs += "-PSOUNDCUT_APP_ID=$AppId"
    Write-Ok "Injected applicationId: $AppId"
}

if ($BuildType -eq "debug" -and $Format -eq "apk") {
    # Remove old incremental debug APK so zip packaging emits a freshly compacted archive
    Remove-Item -Force (Join-Path $ProjectRoot "app\build\outputs\apk\debug\app-debug.apk") -ErrorAction SilentlyContinue
}

Push-Location $ProjectRoot
try {
    if (-not $Online) {
        $offlineArgs = $gradleArgs + @("--offline")
        Write-Info "Running offline: $gradleExe $($offlineArgs -join ' ')"
        $offlineOut = @()
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            & $gradleExe @offlineArgs 2>&1 | ForEach-Object {
                $line = $_.ToString()
                Write-Host $line
                $offlineOut += $line
            }
            $offlineExit = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $prevEap
        }
        if ($offlineExit -ne 0) {
            $joined = $offlineOut -join "`n"
            $cacheMissing = $joined -match "No cached version of|available for offline mode|Could not resolve all|Could not download|Failed to resolve"
            if ($cacheMissing) {
                Write-Warn "Offline dependency cache miss detected; retrying online..."
                & $gradleExe @gradleArgs
                if ($LASTEXITCODE -ne 0) {
                    throw "Gradle online retry failed (ExitCode=$LASTEXITCODE)"
                }
            } else {
                throw "Gradle offline build/verification failed (ExitCode=$offlineExit)."
            }
        }
    } else {
        Write-Info "Running: $gradleExe $($gradleArgs -join ' ')"
        & $gradleExe @gradleArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle build failed (ExitCode=$LASTEXITCODE)"
        }
    }
} finally {
    Pop-Location
}

# 6. Locate built artifact, archive to dist\android\, verify signature & size gate
$searchDir = if ($Format -eq "aab") {
    Join-Path $ProjectRoot "app\build\outputs\bundle\$BuildType"
} else {
    Join-Path $ProjectRoot "app\build\outputs\apk\$BuildType"
}
$artifact = Get-ChildItem -Path $searchDir -Filter "*.$Format" -File -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1

if (-not $artifact) {
    throw "Build finished but no .$Format artifact found in $searchDir"
}

New-Item -ItemType Directory -Path $DistDir -Force | Out-Null
$stamp = Get-Date -Format "yyyyMMdd_HHmm"
$destName = if ($BuildType -eq "release" -and $artifact.Name -like "SoundCut_v*") {
    $artifact.Name
} else {
    "SoundCut_${BuildType}_$stamp.$Format"
}
$destPath = Join-Path $DistDir $destName
Copy-Item -Path $artifact.FullName -Destination $destPath -Force

$sizeMB = [math]::Round($artifact.Length / 1MB, 2)
$sha256 = (Get-FileHash -Path $destPath -Algorithm SHA256).Hash.ToLower()

if ($BuildType -eq "release" -and $Format -eq "apk" -and $sizeMB -gt 4.0) {
    throw "Release APK exceeded 4.0 MB size budget ($sizeMB MB)"
}

if ($Format -eq "apk") {
    & $SignScript -Action verify -Apk $destPath
}

Write-Host ""
Write-Ok "Build & Packaging Succeeded!"
Write-Ok "Source Artifact : $($artifact.FullName)"
Write-Ok "Dist Archive    : $destPath"
Write-Ok "Size            : $sizeMB MB"
Write-Ok "SHA-256         : $sha256"

# 7. Optional ADB install & launch on connected device
if ($Install) {
    if ($Format -ne "apk") {
        Write-Warn "-Install only supports APK format (current: AAB); skipped."
    } else {
        $adbCandidates = @(
            (Get-Command "adb" -ErrorAction SilentlyContinue | ForEach-Object { $_.Source }),
            (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe")
        ) | Where-Object { $_ -and (Test-Path $_) }
        $adbExe = $adbCandidates | Select-Object -First 1
        if (-not $adbExe) {
            Write-Warn "adb not found; install manually: $destPath"
        } else {
            $adbBase = if ($Serial) { @("-s", $Serial) } else { @() }
            Write-Info "Installing via ADB ($adbExe)..."
            & $adbExe @adbBase install -r $destPath
            if ($LASTEXITCODE -eq 0) {
                $pkg = if ($AppId) { $AppId } else { "com.soundcut.app" }
                & $adbExe @adbBase shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$pkg/com.soundcut.app.MainActivity" >$null 2>&1
                Write-Ok "Installed and launched SoundCut on device!"
            } else {
                Write-Warn "adb install failed (ensure USB debugging & install via USB are authorized on device)."
            }
        }
    }
}
