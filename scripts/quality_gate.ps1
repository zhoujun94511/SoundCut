# SoundCut Offline Quality Gate Script
# Verifies: Privacy manifest boundary, Debug APK, Signed Release APK (V1+V2+V3 apksigner check),
# JVM unit tests (including validateLocaleCatalog i18n gate), Android Lint, and Release APK < 4.0 MB size budget.

$ErrorActionPreference = "Stop"
$BuildScript = Join-Path $PSScriptRoot "build_android.ps1"

& $BuildScript -BuildType debug
if ($LASTEXITCODE -ne 0) { throw "Debug build failed" }

& $BuildScript -BuildType release -AutoInitKeystore -RunTests
if ($LASTEXITCODE -ne 0) { throw "Signed Release build / unit tests / lint failed" }

Write-Host "All SoundCut Quality Gates (Debug + Signed Release + Unit Tests + Lint + apksigner + Size) PASSED." -ForegroundColor Green
