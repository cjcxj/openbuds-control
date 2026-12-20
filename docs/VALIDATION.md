# Validation / 验证记录

## Scope

This repository contains the offline OpenBuds Control **2.1.2** source tree. The launcher name and Android package are aligned as **OpenBuds Control** / `io.github.cjcxj.openbudscontrol`. The earlier 2.0.0 package (`com.lightyear.nativecontrol`) remains a separate historical release; 2.1.x does not overwrite it or migrate its private data. Version 2.1.1 made noise-mode and EQ taps update the local selected state immediately; version 2.1.2 delays the automatic RSV2 state readback for noise mode (`0x09`) and EQ (`0x2A`) to 2200 ms after the command/ACK so the headset has time to finish switching before the app actively queries and confirms the new state. This source tree does not contain proprietary reference APKs, decompiled output, vendor firmware, official product illustrations or vendor SDK binaries.

## Checks

The current source has eight standalone Java test groups: `CommandTest`, `DeviceCatalogTest`, `ExtraTest`, `HistoryTest`, `LanguageTest`, `LegacyTest`, `OpusTest` and `SoundTest`. `CodecAudit` is run separately by `tests/audit_check.py` and checks encoded command frames and parser results.

Publication checks rerun by the main agent on **2026-12-20**:

| Check | Result |
|---|---|
| `build.ps1` | Passed; Java compilation, resource linking, DEX, alignment and signing |
| APK v2 / v3 signatures | Both verified |
| `tests/run.ps1` | All eight Java test groups passed, 2,534 checks |
| Protocol audit | `frames=10 codec_outputs=231 parse_results=10`, passed |
| Java source version | `--release 11` using JDK 21 |
| APK application ID / launcher | `io.github.cjcxj.openbudscontrol` / **OpenBuds Control** |
| APK version | 2.1.2, versionCode 5, Android target 35 |
| APK size | 184,797 bytes |
| APK SHA-256 | `0af60d8f0f8186093ab46702313345e407edef76e03615af744d1aabe509ef8d` |

Counts per group: Command 551; DeviceCatalog 704; Extra 104; History 72 (also exercising 1,000 duplicate updates); Language 262; Legacy 706; Opus 70; Sound 65. Hardware observations below are separate from these tests.

The final local 2.1.2 build's SHA-256 is `0af60d8f0f8186093ab46702313345e407edef76e03615af744d1aabe509ef8d` (also shown in the table). APK metadata and local signing keys mean a later rebuild may produce a different digest. The source repository does not store the signed APK or any signing key. Source paths, tests, APK output and validation tools all use the `io.github.cjcxj.openbudscontrol` namespace.

The production APK uses local Android Views, Bluetooth transports and platform audio APIs. The publication verifier checks the tracked source list, Markdown links, excluded artifacts and APK contents. A successful static test is not proof that a physical headset implements every documented control.

## Existing device and UI observations

- Real StarRing 2 verification of 2.1.2 (2026-12-20, `io.github.cjcxj.openbudscontrol` versionCode 5 installed over ADB after hash-matched deployment): tapping ????? logged `TX ???? ??? ? FF 03 02 09 04 11 AA`, then `ACK 00`; the delayed active query was sent about 2.2 s later and the headset reported `09 04` (`????????`), with ????? remaining selected in the UI. The earlier 2.1.1 test had sent the query about 650 ms after ACK and received the stale `09 02` (off), which overwrote the optimistic UI.
- Earlier physical StarRing 2 observations include single-ear ANC/EQ commands receiving `ACK 00` and codec-change commands receiving `ACK 04`. The exact vendor definition of `04` remains unknown. The user also observed that official 3.1.4 did not resolve single-ear codec switching.
- The offline/vector edition has been installed on a physical Android phone. Installation and matching file hashes confirm deployment, not all hardware behavior.
- The offline edition's home, gallery, detail and About pages were opened on a dedicated API 30 emulator. Cold start was 807 ms and the crash buffer was empty. The [home](screen-open-home.png), [gallery](screen-open-gallery.png), [detail](screen-open-detail.png) and [About](screen-open-me.png) screenshots show the original Canvas artwork.
- Bluetooth role switching, actual negotiated codec, per-model gesture behavior and headset-recording support still require the corresponding hardware. Emulator tests use synthetic transport when applicable.
- The old OTA-dependent instrumentation harness is not included in this source release; it has not been migrated to the offline edition. No removed-feature test results are counted as current tests.

## Reproduction

Set `JAVA_HOME` and `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) to locally installed toolchains, with Python on PATH. Then run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tests/run.ps1
python tools/package_release.py
```

The packaging step uses Git's tracked file list and writes a source-only ZIP under `out/`. Build outputs and signing keys are ignored by Git.
