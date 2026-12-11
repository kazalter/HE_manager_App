param(
    [string]$SdkRoot = "",
    [string]$KeyStore = "$env:USERPROFILE\.android\debug.keystore",
    [string]$BuildToolsVersion = "35.0.0",
    [string]$JavaHome = ""
)

# Creates only the three existing development-package verification APKs.
# No Gradle, ADB, registration, upload, new key generation, or production changes.
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $false
$expectedCertificate = "91958bd2dff6249c78748bbe00f257149f65de2dea425a4b598bff5531d2205c"
$projectRoot = Split-Path -Parent $PSScriptRoot
$outputDir = Join-Path $projectRoot "app\build\outputs\apk\adv-verification"
$packages = @("com.hemanager.mobile.qa", "com.hemanager.mobile.uitest", "com.hemanager.mobile.uitest.test")

function Invoke-CheckedTool([string]$Executable, [string[]]$ToolArguments) {
    $toolOutput = & $Executable @ToolArguments 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "$Executable failed ($LASTEXITCODE):`n$($toolOutput -join "`n")"
    }
    return @($toolOutput | ForEach-Object { $_.ToString() })
}

if (-not $SdkRoot) {
    $sdkCandidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "D:\Android\Sdk", "$env:LOCALAPPDATA\Android\Sdk")
    $SdkRoot = $sdkCandidates | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ "platforms\android-35\android.jar")) } | Select-Object -First 1
}
if (-not $SdkRoot) { throw "SDK 35 not found. Pass -SdkRoot pointing to the installed Android SDK." }
if (-not $JavaHome) {
    $javaCandidates = @($env:JAVA_HOME, "C:\Program Files\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr")
    $JavaHome = $javaCandidates | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ "bin\java.exe")) } | Select-Object -First 1
}
if (-not $JavaHome) { throw "Java not found. Pass -JavaHome pointing to an existing JDK." }
$java = Join-Path $JavaHome "bin\java.exe"
$buildTools = Join-Path $SdkRoot "build-tools\$BuildToolsVersion"
$aapt2 = Join-Path $buildTools "aapt2.exe"
$zipalign = Join-Path $buildTools "zipalign.exe"
$apksigner = Join-Path $buildTools "lib\apksigner.jar"
$androidJar = Join-Path $SdkRoot "platforms\android-35\android.jar"
foreach ($required in @($java, $aapt2, $zipalign, $apksigner, $androidJar, $KeyStore)) {
    if (-not (Test-Path -LiteralPath $required -PathType Leaf)) { throw "Required existing file is missing: $required" }
}
New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
$utf8 = [System.Text.UTF8Encoding]::new($false)
$records = [System.Collections.Generic.List[object]]::new()

foreach ($package in $packages) {
    $manifest = Join-Path $outputDir ".adv-$package-AndroidManifest.xml"
    $unsigned = Join-Path $outputDir ".adv-$package-unsigned.apk"
    $aligned = Join-Path $outputDir ".adv-$package-aligned.apk"
    $fileName = "$package-adv-verification.apk"
    $signed = Join-Path $outputDir $fileName
    try {
        $manifestText = @"
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="$package" android:versionCode="0" android:versionName="0.0-adv-verification">
    <uses-sdk android:minSdkVersion="23" android:targetSdkVersion="35" />
    <application android:label="HE Manager verification" android:hasCode="false" android:allowBackup="false" />
</manifest>
"@
        [System.IO.File]::WriteAllText($manifest, $manifestText, $utf8)
        $null = Invoke-CheckedTool $aapt2 @("link", "--manifest", $manifest, "-I", $androidJar, "-o", $unsigned)
        $null = Invoke-CheckedTool $zipalign @("-P", "16", "-f", "4", $unsigned, $aligned)
        # Standard local Android debug-key passwords; the existing private key stays in its keystore.
        $null = Invoke-CheckedTool $java @("-jar", $apksigner, "sign", "--ks", $KeyStore,
            "--ks-key-alias", "androiddebugkey", "--ks-pass", "pass:android", "--key-pass", "pass:android",
            "--v1-signing-enabled", "true", "--v2-signing-enabled", "true", "--v3-signing-enabled", "true",
            "--v4-signing-enabled", "false", "--out", $signed, $aligned)
        $certificateOutput = Invoke-CheckedTool $java @("-jar", $apksigner, "verify", "--verbose", "--print-certs", $signed)
        $fingerprint = [regex]::Match(($certificateOutput -join "`n"), "Signer #1 certificate SHA-256 digest:\s*([a-fA-F0-9]+)").Groups[1].Value.ToLowerInvariant()
        if ($fingerprint -ne $expectedCertificate) {
            Remove-Item -LiteralPath $signed -Force
            throw "Certificate mismatch for $package. Only the existing development certificate is allowed."
        }
        $null = Invoke-CheckedTool $zipalign @("-c", "-P", "16", "-v", "4", $signed)
        $badging = Invoke-CheckedTool $aapt2 @("dump", "badging", $signed)
        $actualPackage = ((Invoke-CheckedTool $aapt2 @("dump", "packagename", $signed)) -join "").Trim()
        if ($actualPackage -ne $package) { throw "Unexpected package name in $fileName`: $actualPackage" }
        $tree = (Invoke-CheckedTool $aapt2 @("dump", "xmltree", "--file", "AndroidManifest.xml", $signed)) -join "`n"
        if ($tree -match '(?m)^\s*E: (uses-permission[^\s(]*|permission[^\s(]*|activity|activity-alias|service|receiver|provider|instrumentation)(?:\s|\()') {
            throw "Verification APK unexpectedly declares a permission or component: $fileName"
        }
        if ($tree -notmatch 'android:hasCode[^\r\n]*=(?:false|\(type 0x12\)0x0)(?:\s|$)') {
            throw "Verification APK does not have hasCode=false: $fileName"
        }
        $archive = [System.IO.Compression.ZipFile]::OpenRead($signed)
        try {
            $entryNames = @($archive.Entries | ForEach-Object { $_.FullName })
            $unexpected = @($entryNames | Where-Object { $_ -ne "AndroidManifest.xml" -and $_ -ne "resources.arsc" -and $_ -notlike "META-INF/*" })
            if ($unexpected.Count) { throw "Unexpected payload in $fileName`: $($unexpected -join ', ')" }
        } finally { $archive.Dispose() }
        $sha256 = (Get-FileHash -LiteralPath $signed -Algorithm SHA256).Hash.ToLowerInvariant()
        $records.Add([pscustomobject]@{
            packageName = $package; fileName = $fileName; sha256 = $sha256
            sizeBytes = (Get-Item -LiteralPath $signed).Length; versionCode = 0; hasCode = $false
            permissions = @(); components = @(); certificateSha256 = $fingerprint
            aaptBadging = @($badging)
        })
        Write-Output "$fileName SHA256=$sha256 certificate=$fingerprint"
    } finally {
        # Remove only this script's three known temporary files; never delete a directory recursively.
        foreach ($temporary in @($manifest, $unsigned, $aligned)) {
            if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary -Force }
        }
    }
}

$metadata = [ordered]@{
    purpose = "仅供官方平台应用验证上传，不能当安装包安装"
    generatedAtUtc = [DateTime]::UtcNow.ToString("o")
    guide = "https://open.oppomobile.com/documentation/page/info?id=13895"
    androidApi = 35; buildTools = $BuildToolsVersion
    expectedDevelopmentCertificateSha256 = $expectedCertificate
    packages = @($records)
}
[System.IO.File]::WriteAllText((Join-Path $outputDir "verification-packages.json"), ($metadata | ConvertTo-Json -Depth 8), $utf8)
$readme = @"
# 仅供官方平台应用验证上传，不能当安装包安装

这些 APK 只是现有开发安装包的包名与签名验证材料，不是可使用的 HE Manager 应用。
versionCode=0；hasCode=false；无代码、无权限、无组件，无源码、无私钥副本。
三个 APK 均使用现有本机 Android debug 证书，公钥证书 SHA-256：
$expectedCertificate

当前没有已实名开发者账号。下一步由用户本人注册并完成实名认证，再按官方流程分别上传三个对应包名空包：
https://open.oppomobile.com/documentation/page/info?id=13895
本脚本没有注册、实名、上传、安装、生成新密钥或更改生产签名。

包名、文件名、APK SHA-256、证书 SHA-256 和 aapt 检查结果见 verification-packages.json。
"@
[System.IO.File]::WriteAllText((Join-Path $outputDir "README.md"), $readme, $utf8)
Write-Output "Verification-only materials: $outputDir"
