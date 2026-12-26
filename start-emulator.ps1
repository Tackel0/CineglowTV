$env:ANDROID_HOME = "C:\Android"
$env:ANDROID_SDK_ROOT = "C:\Android"
$adb = "C:\Android\platform-tools\adb.exe"
$apk = Join-Path $PSScriptRoot "app\build\outputs\apk\debug\app-x86_64-debug.apk"

Write-Host "Starte Android TV Emulator (CineglowTV_Emulator)..." -ForegroundColor Cyan
Start-Process "C:\Android\emulator\emulator.exe" -ArgumentList "-avd CineglowTV_Emulator -gpu auto -no-boot-anim"

Write-Host "Warte bis Android TV hochgefahren ist..." -ForegroundColor Cyan
& $adb wait-for-device
while (((& $adb shell getprop sys.boot_completed 2>$null) -join "").Trim() -ne "1") {
    Start-Sleep -Seconds 2
}

if (Test-Path $apk) {
    Write-Host "Installiere CineglowTV x86_64 APK..." -ForegroundColor Cyan
    & $adb install -r $apk
    & $adb shell am start -n com.betterflix.tv/.MainActivity
    Write-Host "CineglowTV läuft im Android TV Emulator! Steuerung: Pfeiltasten + Enter + Esc." -ForegroundColor Green
}
