# Muse Space (Android — Kotlin)

Standalone Android app for managing **12 isolated Meta Muse (`muse.ai`) accounts** on your phone with **USA mobile VPN split-tunneling**, US timezone lock, quick video prompts, and live IP verification. 100% English, free, no ads.

## Key Features
- **True OS-Level Isolation:** 12 dedicated Android processes (`:slot_01` – `:slot_12`) using `WebView.setDataDirectorySuffix()` so cookies, `localStorage`, `IndexedDB`, and cache never mix between accounts.
- **Live USA VPN IP Check:** Tap the top IP banner (or inside any slot) to verify `US OK` before generating videos.
- **US Time Zone Lock:** Injects US timezone (`New York`, `Chicago`, `Denver`, or `Los Angeles`) per slot.
- **Quick Video Prompts:** Save reusable prompts and insert/copy them in 1 tap from inside any account.
- **Status Tracking:** Filter accounts by `All`, `Ready`, `Busy`, or `Limit Hit`.
- **Uploads, Downloads & OAuth Popups:** Supports gallery uploads, saving generated videos to `Downloads/`, and Meta/Google sign-in popups in the same isolated session.
- **Backup & Restore:** Copy/paste JSON backups via clipboard.

## Build APK Free with GitHub Actions (No Android Studio Needed)
1. Create a new repository on [GitHub](https://github.com/new) (e.g., `muse-space-android`).
2. Upload/push all files from this folder (including `.github/workflows/build-apk.yml`).
3. Open the **Actions** tab on GitHub — the **Build Muse Space APK** workflow runs automatically (~3 min).
4. Click the finished run → download **`MuseSpace-Android-APK`** → unzip → install `app-debug.apk` on your Android phone.

## Mobile USA VPN Split-Tunnel Setup
1. Open your VPN app on Android (Proton VPN, Windscribe, Surfshark, WireGuard, etc.).
2. Go to **Settings → Split Tunneling**.
3. Select **Include only selected apps** → pick **Muse Space**.
4. Connect to a **USA server** — your other apps stay on your normal IP.
