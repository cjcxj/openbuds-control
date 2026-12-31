# OpenBuds Control 开发与发布契约

## 1. 当前范围

项目为非官方、MIT 开源的 Android 蓝牙耳机互操作工具。应用名 `OpenBuds Control`，包名 `io.github.cjcxj.openbudscontrol`（2.1.0 起；旧 2.0.0 的 `com.lightyear.nativecontrol` 为独立历史包），APK 输出 `out/openbuds-control-<VersionName>.apk`（见 §13），Java 11 源码，Android SDK 35，minSdk 26。应用完全离线，使用 Android 原生 View，无网络权限、厂商 SDK、厂商渲染图、固件下载或刷写、账号服务。品牌和型号名称仅说明兼容设备。

## 2. 页面与视觉

`MainActivity` 管理连接、协议状态、生命周期与主线程派发。`Dashboard(Activity, Runnable)` 管理四个底部页面及子页回退。每个页面构造一次，`view()` 挂载一次。颜色由 `Studio` 提供，浅雾蓝背景、白色圆角卡片、深蓝渐变；支持深色模式。`EarbudArt.icon(Context, DeviceCatalog.Entry, int)` 为自绘 Canvas 轮廓，配色取 `paletteColors` 与 `paletteNames`，没有图片文件依赖。

## 3. 蓝牙与命令

`BleLink` 保留 GATT 服务发现、MTU、CCCD、分片队列、写回调与看门狗；`SppLink` 保留 RFCOMM 建连、单独读线程和串行写入。`DeviceCatalog` 按名称及硬件编号匹配型号与 UUID。`ProtocolCodec`/`ProtocolParser` 支持 F8、RS Common、ZT、RS Common V2；`LegacyReceiver` 实现旧协议解析。`CommandLedger` 将 V2 ACK 与会话序号关联，非零码不推断具体厂商含义，设置以设备状态回报为准。所有日常操作允许单耳发命令，编码切换是否成功由硬件决定。手动断开取消自动重连。

## 4. 触控与本地偏好

`DeviceOptions(Activity, BiConsumer<byte[], String>)`；`View view()`；`void update(ProtocolCodec, ProtocolParser.State, String name, String address)`；`void message(int type, byte[] value)`。

`ExtraCommands` 按型号生成有依据的触控、提示音和扩展指令。未知能力不猜测命令。昵称、配色按设备地址保存在应用私有偏好，索引读取时收敛范围。同名不同设备分别存储。`HistoryPage(Activity, BiConsumer<String,String>, Consumer<String>, Runnable)` 与 `HistoryStore` 只在连接成功后记录历史，提供删除与 9 个图鉴入口，覆盖 11 个硬件版本。

## 5. 声景与录音

`SoundPage(Activity)`、`View view()`、`void result(int,int,Intent)`、`void close()`；`SoundLibrary` 提供七种本地合成声音、队列及收藏；`SoundEngine` 管理焦点、播放、混音与断开暂停；支持 SAF 导入和睡眠定时。

`RecordPage(Activity)`、`View view()`、`void result(int,int,Intent)`、`void permission(int)`、`void close()`、`void pause()`、`void link(ProtocolCodec,BiConsumer<byte[],String>,String)`、`void message(int,byte[])`。录音权限按需申请。`OpusTransfer` 校验 E0/E1/E3/E4 推送与乱序分片，`OpusFiles` 封装 Ogg，`WavExport` 使用平台 MediaCodec 转换。文件保持本地，导出由用户选择位置，删除需确认。未实现主动拉取或删除耳机端文件。

## 6. 关于、隐私与语言

`AboutPage(Activity)`、`View view()`、`void close()`，显示版本、非官方声明、配对帮助、MIT 许可。`Languages` 与 `Translations` 提供五种语言的静态及动态文案，用户输入与设备名称不自动翻译。部分提示仍可能保留中文。应用没有遥测、云账号或 HTTP 客户端。蓝牙地址、日志和录音不上传。

## 7. 验证

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tests/run.ps1
python tools/package_release.py
```

构建脚本使用 `ANDROID_HOME`/`ANDROID_SDK_ROOT`、`JAVA_HOME` 或 PATH 发现工具链，可通过既有参数覆盖。`tests/run.ps1` 使用环境或 PATH，运行协议审计及八组纯 Java 检查。构建使用本机 debug 签名，正式发行签名由维护者独立管理，私钥不入仓库。历史真机测试仅验证了部分 StarRing 2 控制与回执，其他型号、编码切换及录音硬件行为不声称全部实测。自绘版模拟器截图在 `screen-open-*.png`。

## 8. GitHub 发布准备契约 · 2026-12-20

本轮不更改生产命令、包名或 UI 接口。主控负责文档、Git 初始化、暂存文件审查、远端创建与推送。保留本机历史文件，使用 `.gitignore` 白名单阻止旧资源、旧日志、旧回放、APK/固件、私钥、构建输出进入源码仓库。

模块 A 仅修改 `build.ps1` 与 `tests/run.ps1`：删除机器专属默认路径，保留构建参数及输出名，支持环境变量与 PATH，确保缺少工具时明确失败；不改生产源码。执行构建及全量单元测试验证。生成的日志由主控脱敏后整理，不包含在该模块修改范围内。

模块 B 仅修改 `tools/package_release.py`：替换历史联网版本的打包检查，以 `git ls-files -z` 列出的已跟踪源码为唯一归档清单；校验 MIT、README、manifest 无网络权限、无固件/SDK/厂商素材与私钥，无已知私人 MAC、IP 或机器路径；检查相对 Markdown 链接存在。校验当前 APK 无厂商 SDK/图片/测试 DEX/本机路径；源码 ZIP 排除 APK，放入 `out/openbuds-control-source.zip`。不联网、不修改 Git 索引或 GitHub。无跟踪清单时明确失败，拒绝 Python `-O` 禁用断言模式。

各模块由新子代理在明确文件范围内实现，主控核对实际产物和验证结果。历史的 `tests/replay` 当前依赖已移除的 OTA 类型，不作为本版可执行测试发布；待独立迁移后再纳入。

## 9. 品牌命名统一契约 · 2026-12-20

将应用显示名、包名、源码包路径、APK 文件名校验统一为 **OpenBuds Control**：

- 显示名保持 `OpenBuds Control`；Android package / Application ID 改为 `io.github.cjcxj.openbudscontrol`（GitHub `cjcxj/openbuds-control` 命名空间）。
- Java 源码目录由 `src/com/lightyear/nativecontrol` 移为 `src/io/github/cjcxj/openbudscontrol`；`package`、`import`、测试入口及协议审计路径全部改为 `io.github.cjcxj.openbudscontrol`。
- 版本升为 **2.1.0**（`VersionCode=3`）；APK 及校验文件输出为 `out/openbuds-control.apk` 和 `out/openbuds-control.apk.sha256`。`build.ps1` 默认参数、AAPT2 生成的 `R.java` 路径、签名入口同步变更。
- `AndroidManifest.xml`、`tests/run.ps1`、`tests/audit_check.py`、`tools/screen.py`、`tools/package_release.py` 的包名、路径和错误信息同步更新。`package_release.py` 仍只打包 Git 已跟踪文件，校验新包名 APK 与源码。
- 旧版 `com.lightyear.nativecontrol` 2.0.0 与 GitHub `v2.0.0` 保留作历史；新包名是独立安装项，不会覆盖旧包，也不自动迁移旧应用私有数据。
- 验证：主控运行 `build.ps1`、`tests/run.ps1`、`python tools/package_release.py --check-only`/`package_release.py`；确认 APK badging 为 `io.github.cjcxj.openbudscontrol`、`versionCode=3`、`versionName=2.1.0`，签名/哈希一致，并更新 README 中英文、`docs/VALIDATION.md` 及 GitHub Release。

模块 A（包结构）：仅修改 `src/**`（含目录迁移）、`tests/*.java`、`tests/run.ps1`、`tests/audit_check.py`。完成全量替换，清理旧目录，执行独立单元与协议审计验证。

模块 B（构建/工具）：仅修改 `AndroidManifest.xml`、`build.ps1`、`tools/screen.py`、`tools/package_release.py`。更新包名、输出文件名、R 生成路径、版本默认值和校验常量；执行 Python 语法及 PowerShell 语法检查，主控集成构建。

## 10. 噪声控制与 EQ 点击反馈修复契约 · 2026-12-20

问题：StarRing 2（RS Common V2）点击噪声模式后耳机发出切换提示，但 App 选中状态不变。`MainActivity.doMode()` 的 RSV2 分支只发命令，不更新本地 `state.mode`，界面只依赖 `0x09` 状态回报；耳机没有给出可解析回报时选择框不会移动。官方 3.2.1 `noise_bar.dart` 的噪声闭包（`0x6c12fc`、`0x6c2b34` 后段 `0x6c2d9c`）与 `eq_bar.dart` 的 EQ 闭包（`0x6beb0c` 后段 `0x6bec3c`）都在发送命令后立即更新设备控制器状态。

修复：修改 `src/io/github/cjcxj/openbudscontrol/MainActivity.java` 的 `doMode(String key)` 与 `doEq(String key)`，所有协议（包括 RSV2）在生成有效命令后均立即写入 `state.mode = key` / `state.eq = key`，再调用 `refreshUi()`，并在注释中说明即时 UI 状态更新；后续解析到的设备状态回报仍覆盖本地值，既有 ACK 提示与回读流程不变。保留单耳直控、命令字节和包名不变。

版本：修复作为 **2.1.1**（`VersionCode=4`，`VersionName=2.1.1`）构建，APK 仍为 `out/openbuds-control.apk`。更新 `build.ps1` 默认版本参数、中英文 README 的版本说明及 `docs/VALIDATION.md`，重新构建、运行八组测试与协议审计、运行 `tools/package_release.py`，提交推送并发布 GitHub Release `v2.1.1`。

子任务仅允许修改 `src/io/github/cjcxj/openbudscontrol/MainActivity.java` 和 `build.ps1`：完成上述两处状态更新、必要的简洁注释和版本默认值；执行 `build.ps1` 与 `tests/run.ps1` 校验，汇报实际结果。

验收：子任务完成并移除两处 RSV2 例外条件，`doMode()`/`doEq()` 现在对所有协议先更新本地选中状态再刷新界面；主控复核差异并执行构建、八组测试及发布打包校验后同步 `docs/VALIDATION.md` 与 `v2.1.1` Release。

## 11. 模式/EQ 自动回读时机修复契约 · 2026-12-20

现象：2.1.1 点击噪声模式后界面先更新，但约一秒内又回到旧选项。真机 `Leit...` 日志（`LeiteyreNative`）显示：12:47:17.283 发送抗风噪命令 `FF 03 02 09 04 11 AA`，17.341 收到 `ACK 00`，17.992 自动发送 `FA 01 ... 09 ...` 查询，18.095 设备回报 `09 02`（仍为“关闭”），将本地即时更新的 `state.mode` 覆盖。查询在耳机提示/切换尚未完成前过早发出；原版 3.2.1 发送后不立即查询，由上层即时保存选择。

修复：对 RSV2 中类型 `0x09`（噪声模式）与 `0x2A`（EQ）命令，自动回读延迟从 650 ms 调整为 **2200 ms**，待耳机切换完成后再主动查询并让设备状态校正；其他按钮/开关/强度命令仍使用 650 ms，拒绝 ACK 时仍使用较短回读尽快恢复真实状态。`MainActivity.enqueue()` 与 `message()` 的成功 ACK 分支均按命令类型选择延迟；保留 `syncSoon()` 的 650 ms 默认行为并增加 `syncSoon(long)`，增加类型常量与 `readbackDelay(int)` 辅助。不得修改命令字节、手动刷新、连接初始化查询、单耳直控或包名。

版本：作为 **2.1.2**（`VersionCode=5`，`VersionName=2.1.2`）构建，APK 仍为 `out/openbuds-control.apk`。主控更新中英文 README、`docs/VALIDATION.md`、重新执行构建/八组测试/协议审计/发布打包，提交推送并发布 GitHub Release `v2.1.2`。

子任务仅允许修改 `src/io/github/cjcxj/openbudscontrol/MainActivity.java` 与 `build.ps1`：实现上述延迟回读与版本默认值；执行 `build.ps1` 与 `tests/run.ps1` 并汇报结果。

验收：2.1.2 真机验证约 2.2 秒后收到 `09 04`（抗风噪），ACK 为 `00`，界面选中状态保持正确。

## 12. StarRing Ultra 2026（ZT）上报解析修复契约 · 2026-12-31

问题：StarRing Ultra 2026（ZT）连接后几乎全部状态未回报——首页电量、噪声模式、音频编码、EQ、强度与个性化页字段均显示“—”或“未回报”。

根因：官方 3.2.1 的 RoseLink/ZT 协议中，ZT 下行 App→耳机命令帧头是 `08 EE 00 00 00`，而耳机→App 的真实上报帧头是 `09 FF 00 00 01`。两者帧结构相同：字节 5..6 为 type（u16 BE），字节 7..8 为总长度 u16 LE（含帧头与校验字节），字节 9 起为 payload，最后一个字节是前面所有字节累加和 mod 256。官方 `ZTReceiver._process` 按 type 分发；`_handleANCData` 的 10 字节样例 `0001000020`、`0100000020` 等由 `09 FF 00 00 01` 加负载与校验值 0x20 组成。原 `LegacyReceiver.zt()` 只接受 `08 EE` 帧头，导致所有真实上报被丢弃，界面收不到状态。

修复契约：
1. `LegacyReceiver.zt()` 同时接受 `08 EE` 与 `09 FF` 两种 5 字节帧头；不足 9 字节时中断并保留尾部字节等待下一包；长度 `<10` 或超过上限时 `h += 2` 继续扫描；长度大于剩余字节时 `break` 保留半包；校验通过后按 `type = u16 BE(字节 5..6)`、`payload = 字节 h+9 起 size-10 字节` 解析，未知 type 记录原始消息。
2. `LegacyReceiver.ztMessage()` 按官方 handler 解析：
   - `0101`：需要 `n≥7`；左/右电量取 `p+2`/`p+3`，仅接受 1..100，否则置 `-1`；左右充电标志取 `p+4!=0`、`p+5!=0`；仓电量取 `p+6`，仅当 `caseValue!=0xFF` 且至少一侧在充电时更新为有效值，否则保留上次值。
   - `0103`：清除左右电量与充电标志（`left=-1`、`right=-1`、`leftCharging=false`、`rightCharging=false`）；仓电量按首字节 `batteryLevel(v)` 更新（有效 1..100，否则 `-1`）。
   - `0605`：需要 `n≥4`，仅取 `p..p+3` 的低 nibble，任一 nibble 大于 1 视为无效并返回 null；`mask |= nibble << i`。
   - `0801`：用完整字节 `b[p]&0xff` 映射：0=aac、1=ldac、2=lhdc、3=LDAC+LHDC，其他值忽略。
   - 其他 type：`0201`（EQ 预设）、`0401`（触控映射 8 个 nibble）、`0602`（噪声模式 flags）、`0603`（游戏模式，低 nibble 0=开）、`0604`/`0607`（通透/降噪强度，1+2*v）、`0802`（双设备，低 nibble 1=开）、`0a01`（触控，低 nibble 0=开）、`0c01`（入耳检测，低 nibble 0=开）、`0d01`（固件版本取 p..p+2 低 nibble 拼接，重复回报保留较小值）、`0e03`（提示音等级 low+1）、`0e06`（单字节取 low，否则取完整字节）；越界值忽略。
3. `ProtocolCodec` 补齐 ZT 查询并修正帧内容（按 Ultra 的 `ZtRingUltraSender`，非 ZT 的既有帧不变）：
   - `getAncLevel()`=`08 EE 00 00 00 06 07 0A 00 0D`，`getAncTransLevel()`=`08 EE 00 00 00 06 04 0A 00 0A`，`getDingLevel()`=`08 EE 00 00 00 0E 03 0A 00 11`；新增 `getConnectMul()`=`08 EE 00 00 00 08 02 0A 00 0A`，`getAudioLdac()`=`08 EE 00 00 00 08 01 0A 00 09`，`getAncList()`=`08 EE 00 00 00 06 05 0A 00 0B`，`getKey()`=`08 EE 00 00 00 04 01 0A 00 05`；非 ZT 仍返回 null（或既有逻辑）；`getBattery()`=`08 EE 00 00 00 01 03 0A 00 04`。
   - `initQueries()` 对 ZT 返回官方顺序 14 条：getInfo、getEq、getAnc、getGameMode、getConnectMul、getEarDetection、getAudioLdac、getDingLevel、getKey、getTouch、getAncLevel、getAncTransLevel、getAncList、getVersion；不含 getBattery。
   - `setEq()` 对 ZT 按 `ZtRingUltraSender` 写入：hifi=`08 EE 00 00 00 02 81 0B 00 00 84`，pop=`08 EE 00 00 00 02 81 0B 00 01 85`，rock=`08 EE 00 00 00 02 81 0B 00 02 86`，light=`08 EE 00 00 00 02 81 0B 00 03 87`；回报解析保持原逻辑。
4. `MainActivity.scheduleInitQueries()` 删除 `isUltra()` 追加的 7 条重复查询，统一使用 `initQueries()`；F8 等逻辑不变。
5. `DeviceOptions` 的“重新读取耳机设置”：ZT 使用 `commands.codec.initQueries()` 发送全部 14 条并跳过 null；RS/RSV2/F8 维持原逻辑。ZT 语音语言默认 0（中文）并本地刷新；`ExtraCommands` 增加 `void remember(Option option, int choice)`，对支持项保存选择并本地更新；`DeviceOptions.chooseSetting` 对 ZT 语音语言调用 `remember` 后刷新（`showValues()`），不再永久显示“未回报”。

版本：作为 **2.1.3**（`VersionCode=6`，`VersionName=2.1.3`）构建，APK 输出 `out/openbuds-control-<VersionName>.apk`（见 §13）。主控更新中英文 README、`docs/VALIDATION.md`，执行构建、八组测试、协议审计与发布打包，提交推送并发布 GitHub Release `v2.1.3`。

子任务 worker 仅允许修改：`src/io/github/cjcxj/openbudscontrol/LegacyReceiver.java`、`ProtocolCodec.java`、`MainActivity.java`、`DeviceOptions.java`、`ExtraCommands.java`、`tests/LegacyTest.java`、`CommandTest.java`、`ExtraTest.java`、`CodecAudit.java`、`tests/audit_check.py`、`build.ps1`。验收记录：
- `LegacyTest` 增加真实 `09 FF 00 00 01` 上报帧、双帧头兼容、尾部 `09/FF` 半包保留、`08 EE` 兼容，以及 `0101` 电量/充电/仓电量条件、`0103` 清除、`0605` 低 nibble、`0801` 编码值等边界测试。
- `CommandTest` 覆盖 ZT 全部查询帧、`initQueries()` 14 条顺序与 `setEq` 写入映射。
- `ExtraTest` 覆盖 ZT 语音语言默认值与 `remember`。
- `audit_check.py` 与 `CodecAudit.java` 更新 ZT getter 期望、`setEq` 期望，加入真实 `09 FF` 上报帧 split 解析样例与 `0103` 后 left/right=-1 断言。
- 主控运行 `build.ps1`（默认 `VersionCode=6`、`VersionName=2.1.3`）与 `tests/run.ps1`，完成发布。

## 13. 发布资产文件名带版本号契约 · 2026-12-31

从 2.1.3 起 GitHub Release 与本地构建产物文件名统一带版本号，避免下载后与旧版本混淆：
- APK：`out/openbuds-control-<VersionName>.apk`（例如 2.1.3 → `openbuds-control-2.1.3.apk`）。
- 校验文件：`out/openbuds-control-<VersionName>.apk.sha256`，内容为 `<sha256>  openbuds-control-<VersionName>.apk`。
- 源码归档：`out/openbuds-control-<VersionName>-source.zip`。
- `build.ps1` 用 `$VersionName` 生成上述 APK 与校验文件名；版本参数默认值保持 2.1.3 / VersionCode 6。
- `tools/package_release.py` 从 `build.ps1` 默认参数解析 `[string]$VersionName`，据此校验 APK 与校验文件并生成带版本号的源码归档；所有错误信息、帮助文字与输出路径同步动态文件名；仍不联网、不修改 Git 索引，`--check-only` 不写 zip。
- 中英文 README 更新输出路径示例与版本说明；`docs/VALIDATION.md` 由主控记录。v2.1.3 Release 已有资产由主控通过 GitHub API 重命名为带版本号名称（APK 与源码归档字节、哈希不变；校验文件内容更新为带版本号文件名），后续版本沿用新脚本。

子任务仅允许修改 `build.ps1`、`tools/package_release.py`、`README.md`、`README.en.md`：实现上述带版本号输出与解析；运行 `build.ps1`、`tests/run.ps1`、`python tools/package_release.py --check-only` 并汇报结果。
