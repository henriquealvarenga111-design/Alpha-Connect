# Build script for FN-B48 Companion APK
# Uses JDK 17 + Android SDK located inside this folder

$ErrorActionPreference = "Stop"

$root = "C:\Users\wantu\Desktop\AndroidFN-B48"
$env:JAVA_HOME = "$root\jdk-17.0.2"
$env:PATH = "$env:JAVA_HOME\bin;$root\android-sdk\cmdline-tools\latest\bin;$env:PATH"
$env:ANDROID_HOME = "$root\android-sdk"

Write-Host "== FN-B48 Companion Build ==" -ForegroundColor Cyan

# Use gradle wrapper (downloads gradle 8.9 automatically on first run)
Set-Location $root

if (!(Test-Path "$root\gradlew.bat")) {
    # Create minimal gradlew.bat if missing
    Write-Host "gradlew.bat nao encontrado - gerando wrapper..."
}

& "$root\gradlew.bat" assembleRelease --no-daemon

Write-Host "== Build concluido ==" -ForegroundColor Green
Get-ChildItem "$root\app\build\outputs\apk" -Recurse -Filter "*.apk" | Select-Object FullName, Length
