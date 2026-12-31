# OpenBuds Control

**简体中文** | [English](README.en.md)

轻量、纯本地的 Android 开源蓝牙耳机控制工具，使用 Java 和 Android 原生 View 实现，适用于兼容的无线耳机与头戴式耳机。

**零网络权限 · 无厂商 SDK · 自绘矢量示意图 · 无跟踪统计**

仓库：**https://github.com/cjcxj/openbuds-control**

下载：[GitHub Releases](https://github.com/cjcxj/openbuds-control/releases/latest)

> **非官方声明**
>
> 本项目是采用 [MIT License](LICENSE) 的非官方开源互操作工具，与任何耳机厂商或品牌方（包括籁特易耳 / Lightyear / ROSESELSA）无隶属、合作或授权关系，也不代表厂商背书。品牌与型号名称仅用于说明兼容设备。

## 界面预览

| 设备首页 | 我的 / 关于 |
|---|---|
| ![设备首页](docs/screen-open-home.png) | ![我的与关于](docs/screen-open-me.png) |

[型号图鉴](docs/screen-open-gallery.png) · [型号详情](docs/screen-open-detail.png)

## 功能特性

- **纯本地运行**：不声明 `android.permission.INTERNET`，没有云账号、广告 SDK、统计分析或自动崩溃上传。
- **单耳直控**：应用允许仅连接一只耳机时发送降噪、通透、抗风噪、EQ 和编码切换命令。实际是否生效仍取决于耳机固件，编码切换可能被拒绝。
- **自动连接与链路回退**：优先选择已连接的音频设备，按型号支持 BLE 和经典蓝牙 SPP，并在本机保存最近连接记录。
- **触控与耳机设置**：按型号提供左右耳手势、降噪轮换、提示音、耳机语音语言、入耳检测、游戏模式及查找耳机；支持本机昵称和配色选择。
- **本地声景**：七种程序合成声音（雨、海浪、溪流、风、鸟鸣、炉火、白噪声），支持收藏、队列编辑、混音、睡眠定时和系统文件选择器导入。
- **录音与文件管理**：手机麦克风录制 AAC/M4A；接收兼容耳机主动推送的 V2 Opus 录音，封装 Ogg Opus 并转换 WAV；支持本地导入、播放、导出和删除。
- **原创示意图**：通过 Canvas 绘制入耳式、半入耳式、耳夹式、耳挂式和头戴式通用轮廓，不使用官方产品渲染图。
- **主题与语言**：持久化深色模式，提供简体中文、繁体中文、英语、日语、韩语五种界面语言。
- **即时点击反馈**：降噪模式与 EQ 预设点击后会立即更新本机选中状态；等待耳机提示和切换完成后再主动回读设备状态校正显示，避免读到旧模式。编码切换仍以设备回报为准。

## 兼容范围与限制

| 协议 | 控制链路 |
|---|---|
| F8 | BLE |
| RS Common | BLE |
| ZT | BLE / SPP |
| RS Common V2 | BLE / SPP |

功能按具体型号显示，协议族匹配不代表所有设备或固件都支持同样的控制。

- 不包含固件下载或 OTA 刷写，请使用厂商官方 App 升级耳机固件。
- 部分耳机单耳切换 AAC/SBC、LDAC、LHDC 时可能返回 `ACK 04`；该码的准确厂商定义尚未确认，可能需要双耳在线才能切换。双耳切换后单耳继续使用与单耳发起切换是不同操作。
- 未实现主动拉取或删除耳机端保存的录音。
- 并非所有列出的型号都完成了同等程度的实机验证；部分提示，尤其关于页的新文案，在非中文语言下仍可能保留中文。

详见[验证记录](docs/VALIDATION.md)与[官方旧版音频切换调查](docs/AUDIO_SWITCH.md)。

当前 **2.1.3** 沿用已统一的 **OpenBuds Control** 应用名、包名 `io.github.cjcxj.openbudscontrol`；发布资产文件名带版本号，当前为 `openbuds-control-2.1.3.apk`、`openbuds-control-2.1.3.apk.sha256` 与 `openbuds-control-2.1.3-source.zip`。2.1.3 修复 StarRing Ultra 2026（ZT）真实上报帧头 `09 FF 00 00 01` 的解析，并按官方 3.2.1 补齐 ZT 初始化查询、EQ 映射与完整重读，使电量、噪声模式、音频编码、EQ、强度、触控映射、提示音和双设备状态正常回报。它与官方 App（`cn.lightyeartech.android`）以及 2.0.0 的旧包名 `com.lightyear.nativecontrol` 都不同。安装新版本不会覆盖旧的 2.0.0，也不会自动迁移旧应用的昵称、配色、历史或录音等私有数据；如需保留，请先在旧版记录原值，再自行卸载旧版。

## 使用方法

1. 在 Android 系统蓝牙设置中配对并连接兼容耳机。
2. 打开应用，按提示授予蓝牙 / 附近设备权限。Android 8–11 的 BLE 搜索还需要定位权限。
3. 默认启用自动连接；若未连上，从设备页的加号进入连接页，选择已配对设备或扫描设备。
4. 在设备页切换模式、编码与音效，在设置页调整触控等功能。以耳机状态回报确认结果；手动断开会取消自动重连。
5. 本地声景和已有录音不要求连接耳机；只有启动手机录音时才需要麦克风权限。

测试控制时，先断开其他占用耳机控制通道的 App。

## 构建与测试

需要 Windows PowerShell、JDK（推荐 21，Java 源码目标为 `--release 11`）、Android SDK 35、Build Tools 36.1.0 和 PATH 中的 Python 3。应用最低支持 Android 8.0（API 26）。

将 `JAVA_HOME` 指向 JDK，将 `ANDROID_HOME`（或 `ANDROID_SDK_ROOT`）指向 Android SDK。`build.ps1` 也支持 `-SdkRoot`、`-JdkHome`、`-PythonPath` 参数覆盖。构建不需要厂商 APK 或 SDK。

```powershell
# 构建签名 APK，输出到 out/openbuds-control-2.1.3.apk（文件名随版本号变化）
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1

# 运行八组离线 Java 测试与协议审计
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\run.ps1

# 校验已跟踪源码并生成 out/openbuds-control-2.1.3-source.zip（文件名随版本号变化）
python .\tools\package_release.py
```

构建使用本机 Android debug 密钥，或生成本地备用密钥。密钥和构建产物不入仓库，覆盖安装已有版本需要相同签名证书。源码归档使用 Git 已跟踪文件，不包含官方 APK、固件或历史素材。

`tools/screen.py` 可在专用模拟器上截图，需额外安装 Pillow；这是开发工具依赖，不是 App 运行依赖。

## 隐私

设备地址、昵称、配色、连接历史、主题、声音队列和录音保存在应用私有存储中，不上传。用户通过 Android 系统文件选择器主动导入、导出文件。系统云盘文件提供者按照自身权限和隐私条款运行，应用本身不访问互联网。

详见[隐私说明](docs/PRIVACY.md)，包含权限用途与数据删除方法。

## 许可与贡献

源码及原创示意图采用 [MIT License](LICENSE)。

[第三方说明](THIRD_PARTY_NOTICES.md) · [贡献指南](CONTRIBUTING.md) · [开发契约](docs/DEVELOPMENT.md)
