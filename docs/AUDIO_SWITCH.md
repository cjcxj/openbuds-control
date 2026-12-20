# 官方旧版音频编码切换调查

核查日期：2026-12-20。目标：对照籁特易耳 Android 3.1.3、3.1.4、3.2.1，追踪 AAC/SBC、LDAC、LHDC 的界面入口和蓝牙发送流程。以下为静态分析与本机编码结果，未向耳机发送切换命令。

## 1. 版本真实性

| APK 内版本 | 构建号 | 大小（字节） | MD5 |
|---|---:|---:|---|
| 3.1.3 | 3038 | 99,289,764 | `b984a0a139248a37678c9270ae9bba0a` |
| 3.1.4 | 3055 | 122,570,744 | `cdcff795a0d99b8e018c2da1c7661dc2` |
| 3.2.1 | 4066 | 以原有本机参照 APK 为准 | 原参照文件 SHA-256 见下方 |

三个包均经 Android `apksigner verify --print-certs` 核验，证书 SHA-256 均为 `90edef89ecd4feae60615ca51f693d5cb7f650ec250e61e35f69ed6371c6a0a6`。

- 3.1.3 SHA-256：`cd26271f346237588489677c3275fdb9b57bbcbfd02e2ba817c4e18297cd6161`。
- 3.1.4 SHA-256：`619eef3ef9abefbd082a5542d1e7b2f4034a802fc4e88ca66a25c908da674c51`。
- 原有 3.2.1 参照 APK SHA-256：`c9095d60f6b3e517a7884527f606c566a55f3ec53cb27eb3bdae72412dcb3534`。

3.1.3 来自[安粉丝旧版页面](https://www.anfensi.com/down/429943.html)，3.1.4 来自[精品下载旧版页面](https://www.j9p.com/azrj/608476.html)。两个文件的 MD5 与页面一致。另一个标为 3.1.4 的[下载页面](https://www.ddooo.com/softdown/80756.htm)实际返回了 3.2.1（4066），因此未将其当作旧版证据。下载包与分析产物位于本机临时目录，未复制进本项目。

## 2. 3.1.3 与 3.1.4 的入口

3.1.3 的命令与视图配置仅有 `ring`、`amber`、`joy`、`era`、`ringUltra` 五个键，没有 StarRing 2 的 `ring2` 配置。该版本不适合作为 StarRing 2 音频命令的直接参照。

3.1.4 增加 `ringUltra_2`、`ring2`、`joyUltra`。`device/config_view.dart` 的 `ring2` 和 `joyUltra` 音频列表仅包含 `AudioType.normal` 与 `AudioType.ldac`，界面对应 AAC/SBC 与 LDAC。共用命令函数中存在 LHDC、LC3 等分支，不代表这些型号开放相应能力。

3.1.4 的操作路径：

1. `pages/device/status.dart` 显示高品质音频选项面板，附带“打开/关闭 LDAC 时，设备将重启以应用设置”的提示。
2. 点选项调用 `DeviceStatus.changeAudioMode`（`device/device.dart`，`0x59618c`）。
3. 经 `toOnPressed(true, callback)`（`0x4f96ac`）检查应用连接状态；此函数内没有读取双耳电量或充电标志。
4. 回调（`0x596200`）比较目标与当前模式，相同时不再发送；不同时先更新本机模式字段，再调用当前 `DeviceCmdConfig` 的音频函数。
5. `ring2` 的音频函数为 `device/config_cmd.dart` 中的闭包 `0x4b8588`，拼接 V2 数据后加入 `ConnectManager.sendMsg` 队列。

该旧版属于先更新 UI 再发命令。界面显示目标编码，不能单独证明耳机已重启、已接受命令，或手机实际协商到目标编码。

## 3. StarRing 2 的 V2 命令

3.1.4 的对象池有以下常量：`[02,2B,00]`、`[02,2B,01]`、`[02,2B,02]`。首字节是后续命令体长度；它不是额外的授权字节。

`buildAndSendRsCommonV2Data`（`0x4b6aac`）加上 `FF`、固定序号 `00`、加和校验和 `AA`。`SUtils.checkSum`（`0x4b6c48`）对完整待封装数据求和并取低一字节。

| 编码 | 命令体 | 3.1.4 完整帧 | StarRing 2 旧版界面 |
|---|---|---|---|
| AAC/SBC | `2B 00` | `FF 00 02 2B 00 2C AA` | 有 |
| LDAC | `2B 01` | `FF 00 02 2B 01 2D AA` | 有 |
| LHDC | `2B 02` | `FF 00 02 2B 02 2E AA` | 无；共用函数存在分支 |

本项目 `ProtocolCodec(Profile.RSV2).setCodec(...)` 的首次调用逐字节生成上述三个帧。本机用 JShell 针对已编译的生产类核对。公开仓库只记录调查结论，不包含专有 APK 或其反编译产物。

3.2.1 的 `RsCommonV2Sender.setAudioAacSbc`（`0x6659ec`）、`setAudioLdac`（`0x66570c`）、`setAudioLhdc`（`0x657fc0`）仍使用同一命令体。区别在 `transform`（`0x61dac8`）：序号从 0 开始递增并在 255 后回绕。本项目保留这种序号与 ACK 关联方式。序号差异值得进一步实机对照，现有证据不能证明固定为 00 会使耳机接受原先拒绝的命令。

## 4. 3.2.1 的双耳检查与重启

3.2.1 的音频入口通过 `DeviceOptionPanelItemByCommand`（`device_option_panel.dart`，点击闭包 `0x6c8890`）检查连接，再按入口配置调用 `CommonUtil.checkWws`（`0x5bc9c4`）。对于真无线设备，它检查左右电量是否仍为缺失值 `-`，以及左右充电状态是否允许操作；失败时提示保持双耳连接并取出充电仓。

随后 `DeviceAudioPanelItem.showAudioChange`（`0x6c5958`）显示确认框。确认回调 `0x6c6544` 调用具体编码闭包，再经 `RCommander.setAudio*` → `_sendTransformed`（`0x5a7bb4`）→ `ConnectManager.write`（`0x5a7d20`）进入普通蓝牙控制队列。

在已追踪的 3.1.4、3.2.1 音频发送路径中，没有发现先发认证命令、另发一个专用重启命令、或调用 Android `setCodecConfigPreference` 的步骤。切换命令由耳机固件处理，重启后的音频编码仍由手机与耳机协商。

3.1.4 的 `SDialogSwitchBar` 点击处理会在调用模式回调后用 160 ms 定时器关闭弹窗；这是弹窗行为，不是等待耳机重启的握手。旧版传输函数在 SPP 分支后还会执行 BLE 发送函数，但 `BleManager.sendMsg` 会检查特征是否存在；不能仅凭这段调用关系断言实际双通道都发出了命令。

## 5. 云端激活与单耳 ACK 04

3.1.3、3.1.4 的应用对象池中未发现 `activateLDAC`、`btMacAddress`、`LDACActivate` 路径。3.2.1 的 `showAudioChange` 在相应编码选择时调用异步 `TrackingService.pushAudioLDACMsg`，但该界面函数没有等待其返回。跟踪函数先查询激活状态，必要时上报型号和地址；这段已分析的逻辑没有给音频命令附加令牌或不同数据。

因此目前支持的结论是：

- 编码命令值与原版一致，不存在已证实的“遗漏云端解锁字节”。
- 3.1.4 对 StarRing 2 只展示 AAC/SBC 和 LDAC，LHDC 不属于该型号的已证实官方界面能力。
- 单耳发送得到 `ACK 04`，表示本项目未把该回执作为成功；厂商没有提供此码的可核验定义。不能直接断言它就是单耳限制、云激活失败或 CRC 错误。
- 实机判断应同时看命令 ACK、耳机是否断开重启、重连后 `2B` 状态回报及 Android 实际音频编码。下一次对照应优先验证双耳出仓时的 AAC/SBC ↔ LDAC，并记录完整收发及状态，随后才比较单耳和序号因素。
