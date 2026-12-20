# OpenBuds Control

A lightweight, **offline-only**, open-source Android companion app for compatible Bluetooth earbuds and headphones (written in pure Java using native Android Views).

Repository / 仓库：**https://github.com/cjcxj/openbuds-control**

**No `INTERNET` permission. No vendor SDKs. No official product renders. No tracking.**

| Device / 设备 | About / 关于 |
|---|---|
| ![Device page](docs/screen-open-home.png) | ![About page](docs/screen-open-me.png) |

[Model gallery](docs/screen-open-gallery.png) · [Model detail](docs/screen-open-detail.png)

> **Disclaimer / 非官方声明**
>
> This is an **unofficial, community-driven interoperability project** licensed under the [MIT License](LICENSE).
> It is **not affiliated with, endorsed by, or authorized by** any audio hardware manufacturer or brand (including Lightyear / ROSESELSA). All brand and model names are used solely to identify compatible devices.
>
> 本项目为基于 [MIT License](LICENSE) 开源的**非官方第三方蓝牙耳机控制工具**，与任何耳机厂商或品牌方（包括籁特易耳 / Lightyear / ROSESELSA）均无隶属、合作或授权关系。文中提及的品牌与型号名称仅用于说明兼容设备。

---

## Features / 功能特性

- **Zero Network / 零联网**: `android.permission.INTERNET` is completely removed. All features run strictly on-device.
- **Direct Single-Ear Control / 单耳直控**: Control ANC, transparency, wind-noise reduction, EQ presets, and codec selection even when only one earbud is connected (hardware may still reject specific changes such as codec switching with `ACK 04`).
- **Auto-Connect & Fallback / 自动连接与链路回退**: Prefers connected audio profile devices, supports BLE and Classic Bluetooth SPP (where supported by hardware), and remembers recent devices locally.
- **Touch & Preferences / 触控与个性化**: Per-ear gesture mapping, ANC cycle order, prompt tone level, headset voice language, in-ear detection, game mode, find-my-earbuds, local nickname, and color swatch selection.
- **Local Soundscapes / 本地声景**: 7 procedurally synthesized ambient sounds (rain, surf, stream, wind, birds, fire, white noise), favorites, queue editing, mixing, sleep timer, and local audio import (SAF).
- **Local Recording / 本地录音**: Phone microphone recording (AAC/M4A), plus receiving device-pushed V2 Opus recordings (Ogg Opus packaging + WAV conversion) with local import, playback, export, and deletion.
- **Original Vector Art / 自绘矢量示意图**: Replaces all vendor product images with lightweight Canvas-drawn silhouettes (in-ear, semi-in-ear, clip, ear-hook, over-ear) and color swatches.
- **UI & Languages / 界面与多语言**: Persistent Dark Mode and 5 UI languages (简体中文, 繁體中文, English, 日本語, 한국어).

---

## Compatibility / 兼容协议与已知限制

Supported protocols: **F8** (BLE), **RS Common** (BLE), **ZT** (BLE / SPP), and **RS Common V2** (BLE / SPP).

Known limitations:
- Firmware updates / OTA flashing are intentionally excluded; please use the official vendor app for firmware upgrades.
- On some models, switching audio codecs (AAC/SBC, LDAC, LHDC) with only one earbud connected may return `ACK 04` from the headset firmware.
- Remote active pull and deletion of headset-stored recordings are not implemented.
- Model-dependent controls are not equally verified on every listed device. Some messages, especially newly added About-page text, may remain Chinese in other UI languages. See [validation](docs/VALIDATION.md) and [audio-switch investigation](docs/AUDIO_SWITCH.md).

The app package remains `com.lightyear.nativecontrol` for compatibility with existing installations. The launcher name is **OpenBuds Control**, not the vendor's official app name.

---

## Build & Test / 本地构建与测试

Requirements:
- JDK 21 recommended (Java source targets `--release 11`)
- Android SDK 35 & Build Tools 36.1.0
- Python 3 (for APK packaging helper)

Set `JAVA_HOME` to your JDK directory and `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) to your Android SDK directory. Add Python to PATH. `build.ps1` also accepts `-SdkRoot`, `-JdkHome`, and `-PythonPath` overrides. No vendor APK or SDK is needed to build.

```powershell
# Build signed APK (outputs to out/leiteyre-native.apk)
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1

# Run offline Java unit tests and codec audit
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\run.ps1

# Verify tracked source files and generate an offline source ZIP
python .\tools\package_release.py
```

The build uses your local Android debug key, or generates a local fallback. Signing keys and build output are not committed. Installing over an existing build requires the same signing certificate. For testing on a dedicated emulator, `tools/screen.py` optionally uses Pillow for screenshots; it is not an application runtime dependency.

构建使用本机 debug 密钥，密钥与构建产物不入仓库；覆盖已有安装需签名证书一致。源码包由已跟踪文件生成，不包含官方安装包、固件或历史测试素材。

---

## Privacy / 隐私说明

- **No network access**: Zero analytics, zero crash reporting, zero cloud accounts.
- **Local storage only**: Nicknames, color preferences, history, soundscapes, and recordings are stored strictly in the app's private directory and exported only via the Android Storage Access Framework (SAF).

See [privacy details](docs/PRIVACY.md) for permissions, system document providers and deletion.

---

## License / 开源许可

Released under the [MIT License](LICENSE).

[Third-party notices](THIRD_PARTY_NOTICES.md) · [Contributing](CONTRIBUTING.md) · [Development](docs/DEVELOPMENT.md)
