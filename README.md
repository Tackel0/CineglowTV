# BetterFlix — Fire TV & Tablet Streaming Browser + 4K / Dolby Atmos Player

**BetterFlix** ist eine native **Fire-TV- & Android-Tablet-App** auf Basis von **Mozilla GeckoView (Firefox-Engine)** und **AndroidX Media3 (ExoPlayer)**.

## Features
- **„Weiter schauen“ & „Nächste Folge“:** Zuletzt geschaute Serien & Filme stehen immer ganz oben auf der Startseite mit Fortschrittsbalken, Restzeit, Resume an der exakten Position und **„Nächste Folge“**-Button. Im Player erscheint in den letzten 45 Sekunden (und am Folgenende) ein Netflix-artiger **10s-Countdown zur nächsten Folge** (automatisch erkannt über DOM-Links oder `EpisodeParser` für `S01E03`, `1x03`, `Staffel 1 Folge 3`, `episode-4` usw.).
- **Fire TV & Tablet Support:**
  - **Fire TV Stick:** D-Pad-gesteuerter virtueller Mauszeiger mit Auto-Scroll, flüssige Fokus-Zoom-Animationen auf allen Kacheln & Buttons, `MENÜ`/`PLAY`/`ZURÜCK`-Tasten sauber integriert.
  - **Android Tablets:** Freie Drehung (Hoch- & Querformat), automatische Touch-Erkennung (blendet D-Pad-Cursor auf Touch-Geräten aus), antippbare Browser-Toolbar und Touch-Seekbar im Player.
- **QR-Code Handy-Companion:** Lokaler Webserver (Port `8787`). QR-Code mit dem Handy scannen → Websites, direkte 4K-/Atmos-Streams oder externe Untertitel (`.srt`/`.vtt`) hinzufügen, priorisieren oder direkt starten.
- **Mozilla GeckoView + Adblocker:** Eingebaute **BetterFlix Shield WebExtension** (Werbe-/Tracker-/Popup-Blocker + Stream- & Untertitel-Erkennung inkl. HTTP-Header) + **1-Klick uBlock Origin** in den Einstellungen.
- **Nativer Media3 (ExoPlayer) Player:** 4K UHD / HDR10 / Dolby Vision, **Dolby Atmos (`E-AC-3 JOC`), AC3 & DTS HDMI-Passthrough**, Audio-/Untertitel-Präferenzen und Live-Spurwechsel.

## Installation (Fire TV Stick & Tablet)
- **Fire TV Stick (via ADB):**
  ```powershell
  .\install-firetv.ps1 -FireTvIp 192.168.1.XX
  ```
- **Android Tablet:** Einfach die passende APK direkt auf das Tablet kopieren und installieren:
  - Moderne 64-Bit Tablets (Samsung Galaxy Tab, Xiaomi Pad, Pixel Tablet, Fire HD neuer): `app\build\outputs\apk\debug\app-arm64-v8a-debug.apk`
  - Ältere 32-Bit Fire TV Sticks / Tablets: `app\build\outputs\apk\debug\app-armeabi-v7a-debug.apk`

## Neu bauen
```powershell
$env:JAVA_HOME = "C:\Android\jdk-17"
$env:ANDROID_HOME = "C:\Android"
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```
