# OpenBuds Control

[简体中文](README.md) | **English**

A lightweight, offline-only Android companion app for compatible wireless earbuds and headphones, written in Java using native Android Views.

**No Internet permission · No vendor SDKs · Original vector illustrations · No tracking**

Repository: **https://github.com/cjcxj/openbuds-control**

Download: [GitHub Releases](https://github.com/cjcxj/openbuds-control/releases/latest)

> **Unofficial project**
>
> This is an unofficial, open-source interoperability tool released under the [MIT License](LICENSE). It is not affiliated with, endorsed by, or authorized by any audio hardware manufacturer or brand, including Lightyear / LEITEYRE / ROSESELSA. Brand and model names are used solely to identify compatible devices.

## Screenshots

| Device | Me / About |
|---|---|
| ![Device page](docs/screen-open-home.png) | ![Me and About page](docs/screen-open-me.png) |

[Model gallery](docs/screen-open-gallery.png) · [Model detail](docs/screen-open-detail.png)

## Features

- **Offline operation:** no `android.permission.INTERNET`, cloud accounts, advertising SDKs, analytics or automatic crash uploads.
- **Single-ear command submission:** the app allows ANC, transparency, wind-noise reduction, EQ and codec-change commands when only one earbud is connected. Acceptance still depends on the headset firmware; codec changes may be rejected.
- **Auto-connect and fallback:** prefers connected audio-profile devices, supports BLE and Classic Bluetooth SPP where configured for the model, and stores recent connections locally.
- **Gestures and headset settings:** model-dependent per-ear gestures, ANC cycling, prompt levels, headset voice language, in-ear detection, game mode and earbud finding; local nicknames and color selection.
- **Local soundscapes:** seven procedurally synthesized sounds—rain, surf, stream, wind, birds, fire and white noise—with favorites, queue editing, mixing, a sleep timer and imports through Android's document picker.
- **Recording and file management:** phone-microphone AAC/M4A recording; receives device-pushed V2 Opus recordings from compatible headsets, packages Ogg Opus and converts to WAV; local import, playback, export and deletion.
- **Original illustrations:** Canvas-drawn generic in-ear, semi-in-ear, clip-on, ear-hook and over-ear silhouettes, without official product renders.
- **Themes and languages:** persistent dark mode and five UI languages: Simplified Chinese, Traditional Chinese, English, Japanese and Korean.
- **Immediate tap feedback:** noise modes and EQ presets update the local selected state immediately when tapped. After the headset prompt has time to complete, the app actively reads back device state to confirm it and avoids an early stale report overwriting the selection. Codec changes continue to wait for the device report.

## Compatibility and limitations

| Protocol | Control transport |
|---|---|
| F8 | BLE |
| RS Common | BLE |
| ZT | BLE / SPP |
| RS Common V2 | BLE / SPP |

Controls are shown according to the model. Matching a protocol family does not mean every device or firmware supports the same commands.

- Firmware downloads and OTA flashing are excluded. Use the official vendor app for firmware upgrades.
- Some headsets return `ACK 04` when changing AAC/SBC, LDAC or LHDC with only one earbud connected. The exact vendor definition of this code remains unknown; both earbuds may need to be online to change codecs. Continuing with one earbud after a successful two-earbud switch is a different operation.
- Active retrieval and remote deletion of recordings stored on the headset are not implemented.
- Not every listed model has the same level of hardware verification. Some messages, particularly new About-page text, may remain Chinese in other UI languages.

See the [validation record](docs/VALIDATION.md) and [official-app audio-switch investigation](docs/AUDIO_SWITCH.md). The investigation document is in Chinese.

Version **2.1.3** keeps the unified **OpenBuds Control** name and package `io.github.cjcxj.openbudscontrol`; release asset filenames include the version, currently `openbuds-control-2.1.3.apk`, `openbuds-control-2.1.3.apk.sha256` and `openbuds-control-2.1.3-source.zip`. Version 2.1.3 fixes parsing of the StarRing Ultra 2026 (ZT) report header `09 FF 00 00 01` and aligns ZT initial queries, EQ mapping and full re-read with official 3.2.1, so battery, noise mode, audio codec, EQ, levels, touch mappings, prompt tone and multipoint state are reported normally. It differs from both the official app (`cn.lightyeartech.android`) and the earlier 2.0.0 package (`com.lightyear.nativecontrol`). Installing a new version does not overwrite the 2.0.0 package or automatically migrate its private data such as nicknames, colors, history or recordings; note those settings before uninstalling the older version if you need them.

## Getting started

1. Pair and connect a compatible headset in Android's Bluetooth settings.
2. Open the app and grant Bluetooth / nearby-device permissions when prompted. BLE scanning on Android 8–11 also requires location permission.
3. Auto-connect is enabled by default. If it does not connect, use the plus button on the device page to open the connection page, then select a paired device or scan.
4. Change modes, codecs and EQ on the device page; configure gestures and other settings on the settings page. Confirm results through the device's reported state. Manual disconnection cancels automatic reconnection.
5. Local soundscapes and existing recordings do not require a connected headset. Microphone permission is needed only when starting a phone recording.

Disconnect other apps that occupy the headset's control channel before testing controls.

## Build and test

Requirements: Windows PowerShell, a JDK (21 recommended; Java sources target `--release 11`), Android SDK 35, Build Tools 36.1.0 and Python 3 on PATH. The app requires Android 8.0 or later (API 26).

Set `JAVA_HOME` to your JDK directory and `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) to your Android SDK directory. `build.ps1` also accepts `-SdkRoot`, `-JdkHome` and `-PythonPath` overrides. No vendor APK or SDK is required to build.

```powershell
# Build the signed APK at out/openbuds-control-2.1.3.apk (filename follows the version)
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1

# Run eight offline Java test groups and the protocol audit
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\run.ps1

# Verify tracked sources and generate out/openbuds-control-2.1.3-source.zip (filename follows the version)
python .\tools\package_release.py
```

The build uses your local Android debug key or generates a local fallback. Signing keys and build output are not committed; updating an existing installation requires the same signing certificate. The source archive uses Git's tracked files and excludes proprietary APKs, firmware and historical assets.

`tools/screen.py` can capture screenshots on a dedicated emulator and additionally requires Pillow. This is a development-tool dependency, not an application runtime dependency.

## Privacy

Device addresses, nicknames, colors, connection history, themes, sound queues and recordings stay in app-private storage and are not uploaded. Imports and exports are initiated by the user through Android's document picker. Cloud-backed document providers operate under their own permissions and privacy terms; the app itself does not access the Internet.

See the [privacy details](docs/PRIVACY.md) for permission purposes and data deletion.

## License and contributions

Source code and original illustrations are released under the [MIT License](LICENSE).

[Third-party notices](THIRD_PARTY_NOTICES.md) · [Contributing](CONTRIBUTING.md) · [Development contract](docs/DEVELOPMENT.md)
