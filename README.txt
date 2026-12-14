LAN Camera 0.1 源码试用版
Windows: 安装 Python 3.10+（含 py launcher），双击 start.bat。允许 Windows 防火墙的专用网络访问。若显示的 IP 不正确，用 ipconfig 查看 Wi-Fi IPv4。
Android: 用 Android Studio 打开 android 文件夹，使用 JDK 17、SDK 35，Gradle 8.9，完成同步后连接开启 USB 调试的手机，点击 Run 安装。也可 Build APK。项目未包含 Gradle wrapper，可用 Android Studio 配置本地 Gradle 8.9。
手机和电脑在同一个可信局域网，打开手机 APP，输入电脑显示的 URL 和连接码，点击 Connect。保持 APP 前台、屏幕开启。手机 Capture 或电脑 Ctrl+Alt+P 触发拍照，电脑收到后 Ctrl+V 粘贴。照片不主动写入手机或电脑文件，仅放入 Windows 剪贴板（系统剪贴板历史/同步设置可能另行保存）。
当前为未实机测试的源码原型，不是已编译 APK 或 EXE。HTTP 未加密，仅限可信局域网，不要将 8765 端口映射到互联网。连接码每次电脑启动变化。连续请求可能合并，拍照过程中忽略新请求。手机不在前台时不支持远程拍照。实际画质取决于设备 CameraX 支持情况。

0.2 更新：Windows 端点击“选择文件夹”指定保存目录，默认 ~/Pictures/LANCamera。每次拍照保存原始 JPEG，文件名包含接收时间和随机后缀；目录设置保存在 LOCALAPPDATA/LANCamera/settings.json。可取消“同时复制到剪贴板”。本版本替代上文“电脑不保存文件”的描述。手机不必重新编译即可使用新接收端；重新编译仅更新成功提示。保存失败时手机收到 HTTP 500。

扫码连接：运行新版 LANCamera.exe（也可双击 start.bat），用手机上的 LAN Camera 取景框对准电脑窗口的配对二维码。识别后自动连接，手机显示“已连接”即可拍照。电脑重启应用后，请在手机上点“扫码”，再扫描新的二维码。也可以手动输入电脑窗口显示的网址和连接码。
