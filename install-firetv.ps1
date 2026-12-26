param(
    [Parameter(Mandatory = $false)]
    [string]$FireTvIp
)

$adb = "C:\Android\platform-tools\adb.exe"
$apkDir = Join-Path $PSScriptRoot "app\build\outputs\apk\debug"

if ($FireTvIp) {
    Write-Host "Verbinde mit Fire TV Stick ($FireTvIp:5555)..." -ForegroundColor Cyan
    & $adb connect "$FireTvIp`:5555"
}

$abi = (& $adb shell getprop ro.product.cpu.abi 2>$null).Trim()
Write-Host "Erkannte Fire-TV-Architektur: $abi" -ForegroundColor Cyan

$apk = if ($abi -eq "arm64-v8a") {
    Join-Path $apkDir "app-arm64-v8a-debug.apk"
} else {
    Join-Path $apkDir "app-armeabi-v7a-debug.apk"
}

if (-not (Test-Path $apk)) {
    Write-Error "APK nicht gefunden unter: $apk. Bitte zuerst bauen."
    exit 1
}

Write-Host "Installiere $apk auf Fire TV..." -ForegroundColor Cyan
& $adb install -r $apk
if ($LASTEXITCODE -eq 0) {
    Write-Host "Fertig! Starte BetterFlix auf dem Fire TV..." -ForegroundColor Green
    & $adb shell monkey -p com.betterflix.tv -c android.intent.category.LEANBACK_LAUNCHER 1 | Out-Null
}
