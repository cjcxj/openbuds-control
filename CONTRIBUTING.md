# Contributing

Please keep changes consistent with the [development contract](docs/DEVELOPMENT.md).

- Keep runtime features offline; do not add Internet permissions, telemetry or cloud SDKs.
- Use original illustrations rather than vendor artwork. Do not submit official APKs, decompiled application code, firmware, credentials or signing keys.
- Separate observed protocol behavior from assumptions and simulated tests. For hardware reports, include the model, Android version, transport and sanitized frames. Do not upload personal Bluetooth addresses, private recordings or signed download links.
- Preserve single-ear command submission. Do not claim that a firmware-rejected command succeeded; use the device's status report to confirm changes.
- Run `build.ps1` and `tests/run.ps1` for changes that affect compilation or protocol behavior. Hardware-specific changes need the relevant hardware evidence; emulator results alone are not hardware verification.

Contributions are submitted under the repository's MIT License. Compatibility and availability may differ by device firmware.

欢迎贡献：保持运行时零联网，使用原创示意图，提交已验证且脱敏的协议证据，并明确区分模拟测试与实机测试。不要提交官方安装包、反编译代码、固件或私钥。
