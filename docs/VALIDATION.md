# Validation / 验证记录

## Scope

This repository contains the offline OpenBuds Control **2.1.1** source tree. The launcher name and Android package are aligned as **OpenBuds Control** / `io.github.cjcxj.openbudscontrol`. The earlier 2.0.0 package (`com.lightyear.nativecontrol`) remains a separate historical release; 2.1.x does not overwrite it or migrate its private data. Version 2.1.1 fixes noise-mode and EQ tapping so the local selected state updates immediately for RSV2 while later device reports can still correct it. This source tree does not contain proprietary reference APKs, decompiled output, vendor firmware, official product illustrations or vendor SDK binaries.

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
| APK version | 2.1.1, versionCode 4, Android target 35 |
| APK size | 180,701 bytes |
| APK SHA-256 | `4eae62325870863e751dafdb435bb0200d2a19a908eac760fce6da17f018a425` |

Counts per group: Command 551; DeviceCatalog 704; Extra 104; History 72 (also exercising 1,000 duplicate updates); Language 262; Legacy 706; Opus 70; Sound 65. Hardware observations below are separate from these tests.

The final local 2.1.1 build's SHA-256 is `4eae62325870863e751dafdb435bb0200d2a19a908eac760fce6da17f018a425` (also shown in the table). APK metadata and local signing keys mean a later rebuild may produce a different digest. The source repository does not store the signed APK or any signing key. Source paths, tests, APK output and validation tools all use the `io.github.cjcxj.openbudscontrol` namespace.

The production APK uses local Android Views, Bluetooth transports and platform audio APIs. The publication verifier checks the tracked source list, Markdown links, excluded artifacts and APK contents. A successful static test is not proof that a physical headset implements every documented control.

## Existing device and UI observations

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
