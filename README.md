# LAN Camera

用 Windows 电脑遥控 Android 手机拍照。把手机对准要拍的内容，在电脑上按 **Ctrl + Alt + P**，照片就会通过局域网传到电脑。等手机显示「电脑已保存」，就可以在支持图片的编辑器里按 **Ctrl + V** 粘贴。

适合把手机固定在桌面支架上，连续拍摄笔记、书页或实物。电脑会保存每张照片的原始 JPEG，也可以单独关闭剪贴板复制。

## 从源码运行

仓库提供 Android 和 Windows 两端的源码。首次使用需要在手机上安装自己构建的 APK。

### Windows 接收端

安装 Python 3.10 或更高版本，保留 Python 启动器 `py` 和 Tkinter。双击 [start.bat](start.bat) 即可安装依赖并打开接收窗口。也可以在项目根目录运行以下命令。

```powershell
py -m pip install Pillow qrcode
py windows.py
```

如果 Windows 防火墙弹出提示，允许程序在可信的专用网络上通信。窗口会显示配对二维码、电脑地址和本次连接码。

### Android 相机端

手机需要 Android 6.0（API 23）或更高版本和后置摄像头。构建环境使用 JDK 17、Android SDK Platform 35、Build Tools 34.0.0 和 Gradle 8.9。

用 Android Studio 打开 [android](android/) 目录，在 Gradle 设置中选择本地安装的 Gradle 8.9。项目未附带 Gradle Wrapper。同步完成后，连接已启用 USB 调试的手机，选择设备并点击 **Run**。

如果已配置好 Android SDK、Gradle 和 ADB，也可以在项目根目录运行以下命令。

```powershell
gradle -p android assembleDebug
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## 配对和拍照

1. 让手机和电脑接入同一个可信局域网。安装完成后可以拔掉 USB 线。
2. 打开手机上的 LAN Camera，允许使用相机。用应用内取景框对准电脑窗口里的二维码，等待手机显示「已连接」。也可以手动输入完整地址和连接码，再点「连接」。
3. 在电脑端点「选择文件夹」指定保存位置。默认目录为 `%USERPROFILE%\Pictures\LANCamera`。只想保存文件时，取消勾选「同时复制到剪贴板」。
4. 保持手机应用在前台，按电脑快捷键 **Ctrl + Alt + P**、点击电脑端 **Capture** 或点击手机端「拍照」。等本次保存完成后再拍下一张。

电脑端每次启动都会生成新的连接码。重新启动后，在手机上点「扫码」并扫描新二维码。

## 照片与连接信息

- 手机将照片直接传给电脑，应用不会主动把照片存入手机相册。电脑按接收时间和随机后缀命名文件。
- 电脑端将保存目录记录在 `%LOCALAPPDATA%\LANCamera\settings.json`。剪贴板图片会根据照片方向旋转，原始 JPEG 保持拍摄时的数据。
- 配对二维码包含电脑地址和连接码。照片与连接码通过明文 HTTP 传输，请仅在可信局域网使用，避免公开二维码或将 TCP 端口 `8765` 映射到公网。

## 常见问题

| 现象 | 处理方法 |
| --- | --- |
| 扫码后连接超时 | 在电脑上运行 `ipconfig`，核对 Wi-Fi 的 IPv4 地址。若电脑选错了网卡，在手机上手动填写 `http://电脑的IPv4地址:8765` 和当前连接码。检查防火墙和路由器的设备隔离设置。 |
| 手机显示 HTTP 403 | 重新扫描当前电脑窗口里的二维码。 |
| 快捷键无响应 | 确认手机显示「已连接」且应用在前台。若电脑提示热键不可用，可点击 **Capture**。 |
| 手机显示 HTTP 500 | 检查电脑端的保存目录是否可写，或选择其他目录。 |
| 照片已保存但无法粘贴 | 确认已勾选剪贴板复制，检查电脑端状态提示。点击「打开文件夹」可找到原图。 |

## 实机验证

在 Windows 11 和 Android 16（PJX110）上验证了扫码配对、手机快门、电脑按钮、全局快捷键、JPEG 保存和剪贴板复制。测试设备输出的 JPEG 为 4096 × 3072，实际分辨率取决于手机和 CameraX 的相机配置。
