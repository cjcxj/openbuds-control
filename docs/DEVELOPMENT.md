# OpenBuds Control 开发与发布契约

## 1. 当前范围

项目为非官方、MIT 开源的 Android 蓝牙耳机互操作工具。应用名 `OpenBuds Control`，包名 `io.github.cjcxj.openbudscontrol`（2.1.0 起；旧 2.0.0 的 `com.lightyear.nativecontrol` 为独立历史包），APK 输出 `out/openbuds-control.apk`，Java 11 源码，Android SDK 35，minSdk 26。应用完全离线，使用 Android 原生 View，无网络权限、厂商 SDK、厂商渲染图、固件下载或刷写、账号服务。品牌和型号名称仅说明兼容设备。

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
