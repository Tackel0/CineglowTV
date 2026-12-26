# CineglowTV (BetterFlix) — Fire TV & Tablet Media Hub, Browser & 4K / Dolby Atmos Player

**CineglowTV** kombiniert alle beliebten Funktionen eines modernen TV-/Tablet-Streaming-Hubs (wie CloudStream) mit einer extrem intuitiven **Fire-TV- & Android-Tablet-Bedienung**, **Mozilla GeckoView (inkl. echtem uBlock Origin)** und einem nativen **AndroidX Media3 4K / Dolby Atmos Player**.

## Features (`v2.0.0`)
- **Intuitives 5-Tab Cinema-Layout:** Linke TV-Navigationsleiste auf Fire TV & Querformat-Tablets, Bottom-Bar im Hochformat (`Start`, `Suchen`, `Bibliothek`, `Addons/QR`, `Optionen`) mit Hero-Banner & flüssigen Fokus-Zoom-Animationen.
- **Weiter schauen & Nächste Folge:** Zuletzt geschaute Serien & Filme direkt im Hero-Banner und oben auf der Startseite mit Fortschrittsbalken, Restzeit, exaktem Resume und Netflix-artigem **10s-Countdown zur nächsten Folge** (DOM-Link-Erkennung + `EpisodeParser`).
- **Bibliothek & Merkliste:** Filme, Serien & Websites merken und nach *Am Schauen*, *Merkliste*, *Gesehen* & *Verlauf* filtern.
- **Stremio / HTTP-Addons (`manifest.json`) & Globale Suche:** Füge beliebige Stremio-kompatible Addons per TV oder Smartphone-QR hinzu, durchsuche Kataloge mit Detail-, Staffel- & Episodenseite, oder starte die werbefreie **TV-Suche & Quellen-Erkennung** direkt auf jeder gespeicherten Streaming-Website.
- **Echtes uBlock Origin + BetterFlix Shield:** Auto-Installation von **uBlock Origin** beim Start (via `PromptDelegate`) + sicheres Popunder-/Overlay-Blocking, kompatibel mit Cross-Origin-Embed-Video-Playern (`PermissionDelegate`, `ACCEPT_NON_TRACKERS`, `suspendMediaWhenInactive(false)`).
- **CloudStream-Grade Media3 Player (4K / Dolby Atmos):**
  - 4K UHD / HDR10 / Dolby Vision & **Dolby Atmos (`E-AC-3 JOC`), AC3, DTS HDMI-Passthrough**
  - CookieJar + Header-Interceptor + explizite MIME-Typen für extensionless HLS/DASH/CDN-Streams
  - **Audio-Boost** (`LoudnessEnhancer` bis `+15 dB`), **Seitenverhältnis** (`Anpassen`/`Zoom`/`Strecken`), **Wiedergabegeschwindigkeit** (`0.5x`–`2.0x`), **Intro überspringen** (`+85s`), **Untertitel-Stile & -Größe**, **Quellen-Wechsler** & **Tablet-Sperre**.
- **QR-Code Handy-Companion (Port `8787`):** Websites, Stremio-Addons, direkte 4K/Atmos-Streams & Untertitel (`.srt`/`.vtt`) bequem per Smartphone hinzufügen.

## Installation
- **Fire TV Stick (ADB Sideload):**
  ```powershell
  .\install-firetv.ps1 -FireTvIp 192.168.1.XX
  ```
- **Windows PC Android TV Emulator (zum lokalen Testen):**
  ```powershell
  .\start-emulator.ps1
  ```
- **Android Tablet / Downloader App:** Lade einfach die passende APK aus den [GitHub Releases](https://github.com/Tackel0/CineglowTV/releases) herunter (`arm64-v8a` für moderne 64-Bit-Geräte, `armeabi-v7a` für ältere 32-Bit Fire TV Sticks, `x86_64` für PC-Emulatoren).
