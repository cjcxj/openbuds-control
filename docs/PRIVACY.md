# Privacy / 隐私说明

OpenBuds Control is an offline Android companion tool. It has no `INTERNET` permission, analytics, cloud account, advertising SDK or automatic crash upload.

本应用为纯本地蓝牙耳机控制工具，没有网络权限、统计分析、云账号、广告 SDK 或自动崩溃上传。

## Permissions / 权限

- **Bluetooth / nearby devices:** find compatible devices, connect and exchange control/status messages. Device names and Bluetooth addresses are used locally to identify the target and maintain connection history.
- **Location on Android 8–11:** requested because those Android versions require it for BLE scanning. The app does not obtain GPS coordinates or upload location.
- **Microphone:** requested when starting a phone recording. You may deny it and continue using Bluetooth control, soundscapes and existing local recordings.
- **System file picker (SAF):** used only when you import or export a file. A chosen document provider may be cloud-backed; that provider operates under its own permissions and privacy terms. The app itself does not connect to an Internet service.

蓝牙权限用于扫描与控制耳机；旧 Android 的定位权限用于 BLE 扫描，不读取 GPS；麦克风权限仅在手机录音时使用；导入导出通过系统文件选择器操作。系统提供的云盘文件来源由该文件提供者自行处理，本应用没有联网能力。

## Stored information / 本机存储

Connection history, device addresses, nicknames, colors, language/theme choices, soundscape queues and favorites, imported audio and recordings are stored in the app's private storage. Settings/logs may contain identifiers or names you supplied. Review and redact those identifiers before voluntarily sharing diagnostics on GitHub.

连接记录、蓝牙地址、昵称与配色、语言与主题、声音收藏和队列、导入音频和录音均保存在应用私有目录。主动在 GitHub 提交诊断时，请先删去私人设备地址、姓名或录音内容。

## Deletion / 删除

Delete a recent device from the connection page to remove its local history and appearance settings. Delete recordings from the recording page; exported copies remain at the location you selected. Android's app-storage reset or uninstallation removes app-private data. Automatic Android backup is disabled in the manifest.

在连接页删除设备记录，在录音页删除本地录音；导出到其他位置的文件需自行删除。清除应用存储或卸载会移除私有数据，应用已禁用自动备份。
