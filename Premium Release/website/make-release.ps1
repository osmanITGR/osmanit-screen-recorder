# Fills this folder with a release that is ready to upload to cPanel.
#
#   powershell -ExecutionPolicy Bypass -File "F:\Screen Recorder\Premium Release\website\make-release.ps1"
#
# It builds the signed premium APK, copies it in under the right name, hashes it, and writes that hash and
# version into update.json and index.html. Nothing is left for you to paste by hand, so the three places that
# have to agree about one build cannot drift apart.
#
# Add -SkipBuild to use the APK already in app/build/outputs, e.g. when you just built it in Android Studio.
#
# SAVE THIS FILE AS UTF-8 **WITH BOM**. Windows PowerShell 5.1 reads a .ps1 without a BOM as ANSI, which
# mangles the Bengali text below and breaks the script with parse errors.

#
# Add -Mandatory to make this build compulsory: every copy older than it is stopped at an "update required"
# page until it updates. Without it, the floor already in update.json is carried over unchanged. Only copies
# from 1.3.0 on know about the floor; older ones never read it.

param(
    [switch]$SkipBuild,
    [switch]$Mandatory
)

$ErrorActionPreference = 'Stop'

$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$root = Resolve-Path (Join-Path $here '..\..')
$gradleFile = Join-Path $root 'app\build.gradle.kts'
$builtApk = Join-Path $root 'app\build\outputs\apk\premium\release\app-premium-release.apk'

# --- version, straight from the build file so it can't disagree with the APK -------------------------------
$gradle = Get-Content $gradleFile -Raw
$versionCode = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value
$versionName = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
if (-not $versionCode -or -not $versionName) { throw "Could not read versionCode/versionName from $gradleFile" }
Write-Host "Version $versionName (code $versionCode)" -ForegroundColor Cyan

# --- build -------------------------------------------------------------------------------------------------
# Outside Android Studio nothing tells Gradle where Java and the SDK are, so point it at Studio's own copies.
function Find-FirstPath([string[]]$candidates) {
    $candidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}
if (-not $SkipBuild) {
    if (-not $env:JAVA_HOME -or -not (Test-Path $env:JAVA_HOME)) {
        $jdk = Find-FirstPath @(
            "$env:ProgramFiles\Android\Android Studio\jbr",
            "$env:LOCALAPPDATA\Programs\Android Studio\jbr",
            "$env:ProgramFiles\Android\Android Studio\jre"
        )
        if (-not $jdk) { throw "No Java found. Install Android Studio, or set JAVA_HOME to a JDK 17+." }
        $env:JAVA_HOME = $jdk
    }
    if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
        # local.properties is tried first; a byte-order mark at its start is stripped so sdk.dir still reads
        $sdkFromProps = $null
        $propsFile = Join-Path $root 'local.properties'
        if (Test-Path $propsFile) {
            $line = (Get-Content $propsFile -Encoding UTF8) | ForEach-Object { $_.TrimStart([char]0xFEFF) } |
                Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -First 1
            if ($line) { $sdkFromProps = ($line -replace '^\s*sdk\.dir\s*=\s*', '') -replace '\\(.)', '$1' }
        }
        $sdk = Find-FirstPath @($sdkFromProps, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")
        if (-not $sdk) { throw "No Android SDK found. Set ANDROID_HOME, or sdk.dir in local.properties." }
        $env:ANDROID_HOME = $sdk
    }
    Write-Host "Java: $env:JAVA_HOME" -ForegroundColor DarkGray
    Write-Host "SDK:  $env:ANDROID_HOME" -ForegroundColor DarkGray

    Write-Host "Building the signed premium release. R8 takes a few minutes." -ForegroundColor Cyan
    Push-Location $root
    try {
        & (Join-Path $root 'gradlew.bat') ':app:assemblePremiumRelease'
        if ($LASTEXITCODE -ne 0) { throw "The Gradle build failed with exit code $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
}
if (-not (Test-Path $builtApk)) { throw "No APK at $builtApk. Build it, or drop -SkipBuild." }

# --- copy in, under the name the site serves ---------------------------------------------------------------
$apkName = "ScreenRecorder-Premium-$versionName.apk"
$target = Join-Path $here $apkName
Copy-Item $builtApk $target -Force

$hash = (Get-FileHash -Algorithm SHA256 $target).Hash.ToLower()
$sizeMb = [math]::Round((Get-Item $target).Length / 1MB, 1)
Write-Host "$apkName  $sizeMb MB" -ForegroundColor Green
Write-Host "SHA-256 $hash" -ForegroundColor Green

# --- update.json: rewritten whole, so a stale field can't survive ------------------------------------------
$notesFile = Join-Path $here 'notes.txt'
$notes = if (Test-Path $notesFile) {
    (Get-Content $notesFile -Raw -Encoding UTF8).Trim()
} else {
    'নতুন সংস্করণ এসেছে।'
}

# The oldest version still allowed to run. Raised only on purpose (-Mandatory), never by accident.
$manifestPath = Join-Path $here 'update.json'
$minVersionCode = 0
if (Test-Path $manifestPath) {
    $previous = Get-Content $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($previous.minVersionCode) { $minVersionCode = [int]$previous.minVersionCode }
}
if ($Mandatory) { $minVersionCode = [int]$versionCode }
Write-Host "Oldest version allowed to run: code $minVersionCode" -ForegroundColor Cyan

$manifest = [ordered]@{
    versionCode    = [int]$versionCode
    versionName    = $versionName
    minVersionCode = $minVersionCode
    apkUrl         = "https://www.osmanit.online/screenrecorder/$apkName"
    sha256         = $hash
    notes          = $notes
}
$json = ($manifest | ConvertTo-Json -Depth 3) + "`n"
# The app reads this over the wire; keep it plain UTF-8 with no byte-order mark
[System.IO.File]::WriteAllText((Join-Path $here 'update.json'), $json, (New-Object System.Text.UTF8Encoding $false))

# --- index.html: the three lines that describe the download ------------------------------------------------
$pagePath = Join-Path $here 'index.html'
$page = [System.IO.File]::ReadAllText($pagePath)
$page = [regex]::Replace($page, 'href="ScreenRecorder-Premium-[^"]*\.apk"', "href=""$apkName""")
$page = [regex]::Replace($page, '(?<=<p class="meta">)[^<]*', "সংস্করণ $versionName · $sizeMb MB · Android 7.0 বা নতুন")
$page = [regex]::Replace($page, '(?<=<p class="hash">SHA-256: )[^<]*', $hash)
[System.IO.File]::WriteAllText($pagePath, $page, (New-Object System.Text.UTF8Encoding $false))

Write-Host ""
Write-Host "This folder is ready to upload to public_html/screenrecorder/ :" -ForegroundColor Cyan
Get-ChildItem $here -Force -File |
    Where-Object { $_.Name -notin @('make-release.ps1', 'README.md', 'notes.txt') } |
    Select-Object Name, @{ n = 'Size'; e = { "{0:N0} KB" -f ($_.Length / 1KB) } } |
    Format-Table -AutoSize

Write-Host "Upload the APK first, then update.json, so nobody is told about a build that isn't there yet." -ForegroundColor Yellow
Write-Host "Then check: https://www.osmanit.online/screenrecorder/update.json" -ForegroundColor Yellow
