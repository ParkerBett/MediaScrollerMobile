param(
    [switch]$InstallSdkPackages
)
$ErrorActionPreference = "Stop"

if (-not $env:JAVA_HOME) {
    Write-Error "JAVA_HOME is not set. Install a JDK 17 and set JAVA_HOME to its folder."
    exit 1
}
$java = Join-Path $env:JAVA_HOME "bin\java.exe"
if (-not (Test-Path $java)) {
    Write-Error "JAVA_HOME does not point to a valid JDK: $env:JAVA_HOME"
    exit 1
}
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk -or -not (Test-Path $sdk)) {
    Write-Error "Set ANDROID_HOME to your Android SDK folder."
    exit 1
}

$sdkmanager = Get-ChildItem -Path (Join-Path $sdk "cmdline-tools") -Filter sdkmanager.bat -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
if ($InstallSdkPackages) {
    if (-not $sdkmanager) {
        Write-Error "Android SDK command-line tools (sdkmanager) were not found under $sdk\cmdline-tools."
        exit 1
    }
    & $sdkmanager.FullName "platforms;android-35" "build-tools;35.0.0"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

$gradleVersion = "8.9"
$toolsDir = Join-Path $PSScriptRoot ".tools"
$gradleHome = Join-Path $toolsDir "gradle-$gradleVersion"
$gradleExe = Join-Path $gradleHome "bin\gradle.bat"
if (-not (Test-Path $gradleExe)) {
    New-Item -ItemType Directory -Force -Path $toolsDir | Out-Null
    $zip = Join-Path $toolsDir "gradle-$gradleVersion-bin.zip"
    Write-Host "Downloading Gradle $gradleVersion..."
    Invoke-WebRequest "https://services.gradle.org/distributions/gradle-$gradleVersion-bin.zip" -OutFile $zip
    Expand-Archive -Path $zip -DestinationPath $toolsDir -Force
    Remove-Item $zip -Force
}
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
& $gradleExe --no-daemon assembleDebug
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host ""
Write-Host "Build complete: app\build\outputs\apk\debug\app-debug.apk"
