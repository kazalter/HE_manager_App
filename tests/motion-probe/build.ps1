# Create an unsigned instrumentation APK under the ignored project build directory.
# Sign locally with apksigner before installing on the verified tablet.
param([Parameter(Mandatory)][string]$Sdk)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$tools = Join-Path $Sdk 'build-tools/35.0.0'
$platform = Join-Path $Sdk 'platforms/android-35/android.jar'
$output = Join-Path $PSScriptRoot '../../build/motion-v3/probe'
New-Item -ItemType Directory -Force "$output/classes" | Out-Null
javac --release 17 -cp $platform -d "$output/classes" "$PSScriptRoot/Login.java"
& "$tools/d8.bat" --lib $platform --min-api 23 --output $output "$output/classes/com/hemanager/motionaudit/Login.class"
& "$tools/aapt.exe" package -f -I $platform -M "$PSScriptRoot/AndroidManifest.xml" -F "$output/probe-raw.apk"
Push-Location $output
try {
    & "$tools/aapt.exe" add probe-raw.apk classes.dex
    & "$tools/zipalign.exe" -f 4 probe-raw.apk probe-unsigned.apk
    & "$tools/aapt.exe" dump badging probe-unsigned.apk | Select-String '^package:'
} finally {
    Pop-Location
}
