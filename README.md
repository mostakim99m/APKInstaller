# APK Installer

Install APK, XAPK, APKM and APKS files in one tap — the right parts for your phone are picked for you.

<p align="center"><img src="docs/screenshot.png" alt="APK Installer" width="560"></p>

## Features

- Opens **APK, XAPK, APKM and APKS** files: from the app, your file manager, the browser or the share menu.
- Picks the parts of a split app that fit your phone (processor, screen and languages); tap **Parts for this phone** to choose them yourself.
- Copies the game data (OBB) of an XAPK to the right folder.
- Shows the details before installing: version, size, free space, sensitive permissions, and whether it fits this phone.
- Warns before you start if the signature does not match, a newer version is installed, or another app is in the way, and names that app.
- Optional **Install as Play Store** (off by default): Android lists the Play Store as the installer. No root needed; see below.
- Errors in plain words, with what to do about them.
- **Files** lists every installable file on the phone, with search, a filter for each type (with how many there are) and a choice of order; touch and hold a file to rename or delete it.
- **My apps** saves an installed app as an APK or APKS, uninstalls it, or shows its details: where it came from, permissions, signature and more.
- **History** of the last 100 installs.
- Follows your wallpaper colours (Android 12+) and light/dark theme.
- No internet permission — nothing leaves the phone.

## Install

1. Download the latest `APKInstaller-x.y.apk` from **[Releases](https://github.com/mostakim99m/APKInstaller/releases/latest)**.
2. Open it on your phone and allow *Install unknown apps* when asked. New versions install over the old one.

Requires Android 8.0 or newer.

## Install as Play Store

Turn it on in Settings. After each install the app shows whether Android really kept the mark.

| Phone | What it needs |
| --- | --- |
| Android 14 or newer | [Shizuku](https://shizuku.rikka.app/) running |
| Android 8 to 13 | Nothing for a single APK (newer security patches of Android 13 need Shizuku); Shizuku for apps in parts |

With Shizuku, Android's own question is skipped, so the **Install** button is the last step. The mark does not get past license checks or Play Integrity, and the Play Store updates the app only if its signature is the original one.

## Permissions

| Permission | Why |
| --- | --- |
| Install unknown apps | Needed for every install |
| All files access | Optional: finds the files on your phone and copies game data (OBB) |

Without all files access, use **Choose file** or open the file from your file manager.

## Known limits

- Android always asks before it installs an app, except through Shizuku.
- Some old APKM files are encrypted and open only in APKMirror's own app.
- APKS files made by bundletool work only when they hold a universal APK. APKS files saved by this app work.
- Some phones do not let any app write to `Android/obb`. The app itself is still installed then.
- Keep the app open while a large file is being installed.
- Where Google's developer verification is active, an app from an unverified developer needs Android's advanced flow or ADB.

## Building

Every push to `main` tests and builds the signed APK with GitHub Actions and publishes it under Releases (the last 5 are kept). To build manually: **Actions › Build APK › Run workflow**. Bump `versionName` in `app/build.gradle.kts` for a new version.

You can also upload a `.zip` of the updated project to the repo root (**Add file › Upload files**): it is unpacked into the repo, built and released automatically.

---

Developed by **Mostakim Alam**
