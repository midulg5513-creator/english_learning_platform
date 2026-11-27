$ErrorActionPreference = "Stop"

$projectRoot = Split-Path -Parent $PSScriptRoot
$sdkRoot = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "D:\Android\Sdk" }
$avdHome = if ($env:ANDROID_AVD_HOME) { $env:ANDROID_AVD_HOME } else { "D:\Android\Avd" }
$avdName = "Pixel_Tablet_API_35"
$adb = Join-Path $sdkRoot "platform-tools\adb.exe"
$emulator = Join-Path $sdkRoot "emulator\emulator.exe"
$apk = Join-Path $projectRoot "app\build\outputs\apk\debug\app-debug.apk"

if (-not (Test-Path $adb)) { throw "adb was not found: $adb" }
if (-not (Test-Path $emulator)) { throw "Android Emulator was not found: $emulator" }
if (-not (Test-Path $apk)) {
    throw "APK was not found. Run .\gradlew.bat :app:assembleDebug first."
}

$env:ANDROID_HOME = $sdkRoot
$env:ANDROID_SDK_ROOT = $sdkRoot
$env:ANDROID_AVD_HOME = $avdHome

& $adb start-server | Out-Null
$device = (& $adb devices) | Select-String "emulator-"
if (-not $device) {
    Start-Process -FilePath $emulator -ArgumentList @(
        "-avd", $avdName,
        "-no-snapshot",
        "-no-boot-anim",
        "-gpu", "swiftshader_indirect",
        "-memory", "4096"
    ) | Out-Null
}

& $adb wait-for-device
$bootCompleted = ""
for ($attempt = 0; $attempt -lt 90; $attempt++) {
    $bootCompleted = (& $adb shell getprop sys.boot_completed 2>$null).Trim()
    if ($bootCompleted -eq "1") { break }
    Start-Sleep -Seconds 2
}
if ($bootCompleted -ne "1") { throw "The emulator did not finish booting." }

& $adb install -r $apk
& $adb shell monkey -p study.english 1 | Out-Null
Write-Host "English Study is running on Pixel Tablet API 35."
