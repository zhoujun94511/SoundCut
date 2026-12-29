<#
.SYNOPSIS
  SoundCut Android Keystore & APK Signing Tool (Windows PowerShell 5.1 / PowerShell 7).

.DESCRIPTION
  Actions:
    - init   : Generates release.jks (RSA 2048, 10000d validity) + keystore.properties using JDK keytool.
               Refuses to overwrite an existing keystore unless -Force is passed.
    - sign   : Runs Android SDK zipalign (4-byte alignment) + apksigner (V1/V2/V3) on an unsigned APK.
    - verify : Runs Android SDK apksigner verify --verbose --print-certs on an APK.

.EXAMPLE
  .\scripts\sign_keystore.ps1 -Action init
  .\scripts\sign_keystore.ps1 -Action verify -Apk dist\android\SoundCut-release.apk
  .\scripts\sign_keystore.ps1 -Action sign -Apk app\build\outputs\apk\release\unsigned.apk -OutApk dist\signed.apk
#>
[CmdletBinding()]
param(
    [ValidateSet("init", "sign", "verify")]
    [string]$Action = "init",
    [string]$KeystoreFile = "release.jks",
    [string]$Alias = "soundcut",
    [string]$StorePassword = "",
    [string]$KeyPassword = "",
    [string]$DName = "CN=SoundCut Audio Studio, OU=Mobile Engineering, O=SoundCut, L=Shanghai, ST=Shanghai, C=CN",
    [string]$Apk = "",
    [string]$OutApk = "",
    [switch]$Force
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

function Write-Ok([string]$Msg)   { Write-Host "  [OK]   $Msg" -ForegroundColor Green }
function Write-Info([string]$Msg) { Write-Host "  [INFO] $Msg" -ForegroundColor Cyan }
function Write-Warn([string]$Msg) { Write-Host "  [WARN] $Msg" -ForegroundColor Yellow }

function Find-Keytool() {
    $candidates = @()
    if ($env:JAVA_HOME) {
        $candidates += (Join-Path $env:JAVA_HOME "bin\keytool.exe")
        $candidates += (Join-Path $env:JAVA_HOME "bin/keytool")
    }
    $cmd = Get-Command "keytool" -ErrorAction SilentlyContinue
    if ($cmd) { $candidates += $cmd.Source }
    $candidates += @(
        "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe",
        "C:\Program Files\Java\jdk-21\bin\keytool.exe",
        "C:\Program Files\Java\jdk-17\bin\keytool.exe"
    )
    foreach ($c in $candidates) {
        if ($c -and (Test-Path $c)) { return $c }
    }
    throw "JDK keytool not found. Please set JAVA_HOME or ensure keytool is on PATH."
}

function Find-AndroidSdkRoot() {
    $localProps = Join-Path $ProjectRoot "local.properties"
    if (Test-Path $localProps) {
        foreach ($line in (Get-Content $localProps)) {
            if ($line -match "^\s*sdk\.dir\s*=\s*(.+)$") {
                $raw = $Matches[1].Trim().Replace("\:", ":").Replace("\\", "\")
                if (Test-Path $raw) { return $raw }
            }
        }
    }
    foreach ($cand in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA "Android\Sdk"))) {
        if ($cand -and (Test-Path $cand)) { return $cand }
    }
    throw "Android SDK not found. Set ANDROID_HOME or configure sdk.dir in local.properties."
}

function Find-BuildTool([string]$ToolBaseName) {
    $sdk = Find-AndroidSdkRoot
    $btRoot = Join-Path $sdk "build-tools"
    if (-not (Test-Path $btRoot)) {
        throw "Android SDK build-tools directory not found under $sdk"
    }
    $versions = Get-ChildItem $btRoot -Directory | Sort-Object Name -Descending
    foreach ($v in $versions) {
        foreach ($ext in @(".bat", ".exe", "")) {
            $p = Join-Path $v.FullName ($ToolBaseName + $ext)
            if (Test-Path $p) { return $p }
        }
    }
    throw "Tool '$ToolBaseName' not found in $btRoot"
}

function New-RandomSecret([int]$Length = 24) {
    $chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    $bytes = New-Object byte[] $Length
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $rng.Dispose()
    $sb = New-Object System.Text.StringBuilder
    foreach ($b in $bytes) {
        [void]$sb.Append($chars[$b % $chars.Length])
    }
    return $sb.ToString()
}

function Read-SigningConfig() {
    $ksPropsFile = Join-Path $ProjectRoot "keystore.properties"
    $props = @{}
    if (Test-Path $ksPropsFile) {
        foreach ($line in (Get-Content $ksPropsFile)) {
            if ($line -match "^\s*#" -or $line -notmatch "=") { continue }
            $idx = $line.IndexOf("=")
            $k = $line.Substring(0, $idx).Trim()
            $v = $line.Substring($idx + 1).Trim()
            $props[$k] = $v
        }
    }
    $sf = if ($env:ANDROID_KEYSTORE_PATH) { $env:ANDROID_KEYSTORE_PATH } elseif ($props.ContainsKey("storeFile")) { $props["storeFile"] } else { $KeystoreFile }
    $sp = if ($env:ANDROID_KEYSTORE_PASSWORD) { $env:ANDROID_KEYSTORE_PASSWORD } elseif ($StorePassword) { $StorePassword } elseif ($props.ContainsKey("storePassword")) { $props["storePassword"] } else { "" }
    $al = if ($env:ANDROID_KEY_ALIAS) { $env:ANDROID_KEY_ALIAS } elseif ($props.ContainsKey("keyAlias")) { $props["keyAlias"] } else { $Alias }
    $kp = if ($env:ANDROID_KEY_PASSWORD) { $env:ANDROID_KEY_PASSWORD } elseif ($KeyPassword) { $KeyPassword } elseif ($props.ContainsKey("keyPassword")) { $props["keyPassword"] } else { $sp }

    $resolvedStore = if ([System.IO.Path]::IsPathRooted($sf)) { $sf } else { Join-Path $ProjectRoot $sf }
    return [PSCustomObject]@{
        StoreFile     = $resolvedStore
        StoreRel      = $sf
        StorePassword = $sp
        KeyAlias      = $al
        KeyPassword   = $kp
    }
}

switch ($Action) {
    "init" {
        $ksPath = if ([System.IO.Path]::IsPathRooted($KeystoreFile)) { $KeystoreFile } else { Join-Path $ProjectRoot $KeystoreFile }
        $propsPath = Join-Path $ProjectRoot "keystore.properties"

        if (((Test-Path $ksPath) -or (Test-Path $propsPath)) -and (-not $Force)) {
            throw "Refusing to initialize: existing keystore or keystore.properties detected ($ksPath / $propsPath). Pass -Force to overwrite."
        }

        $keytool = Find-Keytool
        $sp = if ($StorePassword) { $StorePassword } else { New-RandomSecret 24 }
        $kp = if ($KeyPassword) { $KeyPassword } else { $sp }

        if ((Test-Path $ksPath) -and $Force) {
            Remove-Item -Force $ksPath
        }

        if (-not (Test-Path $ksPath)) {
            Write-Info "Generating RSA-2048 release keystore via: $keytool"
            $env:SC_KEYTOOL_STOREPASS = $sp
            $env:SC_KEYTOOL_KEYPASS = $kp
            try {
                & $keytool -genkeypair -v `
                    -keystore $ksPath `
                    -storetype PKCS12 `
                    -alias $Alias `
                    -keyalg RSA `
                    -keysize 2048 `
                    -validity 10000 `
                    -storepass:env SC_KEYTOOL_STOREPASS `
                    -keypass:env SC_KEYTOOL_KEYPASS `
                    -dname $DName | Out-Null
                if ($LASTEXITCODE -ne 0 -or -not (Test-Path $ksPath)) {
                    throw "keytool failed to generate keystore at $ksPath"
                }
            } finally {
                Remove-Item Env:SC_KEYTOOL_STOREPASS -ErrorAction SilentlyContinue
                Remove-Item Env:SC_KEYTOOL_KEYPASS -ErrorAction SilentlyContinue
            }
        }

        $relStore = if ($ksPath.StartsWith($ProjectRoot)) {
            $ksPath.Substring($ProjectRoot.Length).TrimStart('\', '/').Replace('\', '/')
        } else {
            $ksPath.Replace('\', '/')
        }

        $content = @(
            "# Local Release signing config generated by scripts/sign_keystore.ps1 (git-ignored; DO NOT COMMIT)",
            "storeFile=$relStore",
            "storePassword=$sp",
            "keyAlias=$Alias",
            "keyPassword=$kp",
            "# Optional production applicationId override:",
            "# applicationId=com.soundcut.app"
        ) -join "`n"

        $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
        [System.IO.File]::WriteAllText($propsPath, "$content`n", $utf8NoBom)

        Write-Ok "Generated keystore : $ksPath"
        Write-Ok "Wrote properties   : $propsPath"
        Write-Ok "Key alias          : $Alias"
    }

    "sign" {
        if (-not $Apk -or -not (Test-Path $Apk)) {
            throw "Please specify an existing input APK via -Apk <path>."
        }
        $cfg = Read-SigningConfig
        if (-not (Test-Path $cfg.StoreFile) -or -not $cfg.StorePassword) {
            throw "Missing keystore or password. Run '.\scripts\sign_keystore.ps1 -Action init' first."
        }
        $zipalign = Find-BuildTool "zipalign"
        $apksigner = Find-BuildTool "apksigner"

        $resolvedIn = (Resolve-Path $Apk).Path
        $targetOut = if ($OutApk) {
            $OutApk
        } else {
            $dir = Split-Path -Parent $resolvedIn
            $base = [System.IO.Path]::GetFileNameWithoutExtension($resolvedIn) -replace "-unsigned$", ""
            Join-Path $dir "${base}-signed.apk"
        }
        $alignedTmp = "${targetOut}.aligned.tmp"
        Remove-Item -Force $alignedTmp -ErrorAction SilentlyContinue

        Write-Info "Aligning APK (4-byte boundary) via zipalign..."
        & $zipalign -f -p 4 $resolvedIn $alignedTmp
        if ($LASTEXITCODE -ne 0) { throw "zipalign failed (exit=$LASTEXITCODE)" }

        Write-Info "Signing APK (V1 + V2 + V3) via apksigner..."
        $env:SC_APKSIGNER_STOREPASS = $cfg.StorePassword
        $env:SC_APKSIGNER_KEYPASS = $cfg.KeyPassword
        try {
            & $apksigner sign `
                --ks $cfg.StoreFile `
                --ks-key-alias $cfg.KeyAlias `
                --ks-pass "env:SC_APKSIGNER_STOREPASS" `
                --key-pass "env:SC_APKSIGNER_KEYPASS" `
                --v1-signing-enabled true `
                --v2-signing-enabled true `
                --v3-signing-enabled true `
                --out $targetOut `
                $alignedTmp
            $signRc = $LASTEXITCODE
        } finally {
            Remove-Item Env:SC_APKSIGNER_STOREPASS -ErrorAction SilentlyContinue
            Remove-Item Env:SC_APKSIGNER_KEYPASS -ErrorAction SilentlyContinue
            Remove-Item -Force $alignedTmp -ErrorAction SilentlyContinue
        }
        if ($signRc -ne 0) { throw "apksigner sign failed (exit=$signRc)" }

        & $apksigner verify --verbose $targetOut | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "apksigner verification failed on $targetOut" }
        Write-Ok "Signed & verified APK: $targetOut"
    }

    "verify" {
        if (-not $Apk -or -not (Test-Path $Apk)) {
            throw "Please specify an existing APK via -Apk <path>."
        }
        $apksigner = Find-BuildTool "apksigner"
        $resolvedApk = (Resolve-Path $Apk).Path
        Write-Info "Verifying APK signature: $resolvedApk"
        $out = & $apksigner verify --verbose --print-certs $resolvedApk 2>&1
        if ($LASTEXITCODE -ne 0) {
            $out | ForEach-Object { Write-Host $_ -ForegroundColor Red }
            throw "APK signature verification FAILED."
        }
        foreach ($line in $out) {
            if ($line -match "Verified using|Signer #1 certificate SHA-256|Signer #1 certificate DN") {
                Write-Ok "$line"
            }
        }
    }
}
