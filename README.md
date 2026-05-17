# coloros-lockscreen-lyrics-hook

LSPosed module for enabling lock-screen lyrics on ColorOS for selected third-party players.

## What It Does

- Bypasses Oplus media package gating in `system_server`
- Injects `lyricInfo` dynamically from `SystemUI`
- Preserves album art by avoiding `MediaMetadata` reconstruction
- Supports a configurable package whitelist through the built-in `LRC Hook Config` app
- Falls back to local `.lrc` files when the player does not expose lyrics in metadata

## How It Works

The module uses three hook layers:

1. `android` (`system_server`)
   - Forces target packages through Oplus media white/blacklist checks
2. `com.android.systemui`
   - Exposes `lyricInfo` to the lock-screen lyric pipeline
   - Forces a usable lyric entrance value for configured target packages
3. Target player processes
   - Observes playback metadata for logging
   - Does not rewrite the original `MediaMetadata`

## Project Layout

```text
.
├── AndroidManifest.xml
├── assets/
│   └── xposed_init
├── build.sh
└── src/com/test/lyrichook/
    ├── MainHook.java
    ├── SettingsActivity.java
    └── TargetPackageStore.java
```

## Package Whitelist UI

The module includes a launcher activity named `LRC Hook Config`.

You can use it to:

- Add package names manually
- Pick from installed launchable apps
- Remove individual entries
- Clear the whitelist

The whitelist file is stored at:

```text
/sdcard/Android/media/com.test.lyrichook/targets.txt
```

Adding a package in the app does not automatically grant LSPosed scope. You still need to check the same package manually in LSPosed.

## Lyrics Sources

The module prefers these sources in order:

1. Existing metadata keys such as `lyricInfo` or `ucar.media.metadata.LYRICS_WHOLE`
2. Local `.lrc` files

Default local search paths:

- `/sdcard/Lyrics`
- `/sdcard/Download/Lyrics`

Supported naming patterns:

- `Artist - Title.lrc`
- `Title - Artist.lrc`
- `Title.lrc`
- `Artist/Title.lrc`

## Build

This project uses plain `javac` + `D8` + `aapt2`.

The build script accepts environment overrides and validates its inputs before compiling.

Required dependencies:

- `ANDROID_JAR` (default: `/tmp/android.jar`)
- `XPOSED_API` (default: `/tmp/xposed-api-stub.jar`)
- `R8_JAR` (default: `/tmp/r8.jar`)
- `AAPT2` (default: `/tmp/build-tools/android-16/aapt2`)

Optional dependency:

- `KEYSTORE` (default: `/tmp/debug.keystore`; generated automatically if missing)

The packaged APK now declares:

- `minSdkVersion=31`
- `targetSdkVersion=35`
- `versionCode=1`
- `versionName=0.1.0`

Build:

```bash
./build.sh
```

Output:

```text
./lrc-hook.apk
```

## Install

```bash
adb push lrc-hook.apk /data/local/tmp/
adb shell pm install -r /data/local/tmp/lrc-hook.apk
```

Then enable the module in LSPosed and select these scopes:

- `com.android.systemui`
- `android`
- Any player packages added in `LRC Hook Config`

After changing the whitelist, restart the target player process before testing.

## Notes

- This repository contains the module implementation only.
- The long-form reverse-engineering and debugging log is intentionally kept outside the public repository.
