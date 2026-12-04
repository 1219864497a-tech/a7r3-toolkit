# A7R3 Toolkit v1.2.1

维护版。功能与 v1.2.0 完全相同，改的是打包方式和仓库。

## 改了什么

- **发布 APK 关闭 `android:debuggable`**。v1.2.0 是开着的，`run-as` 能直接读应用私有目录，不该带进发布包。
- **APK 内的 `deploy_ram.py` 换成带 `--lut-pack-dir` 的版本**。v1.2.0 打包时，这个修复还没提交到仓库，所以包里那份 `--with-lut` 是坏的（只 insmod，不传包）。App 本身不调用它，功能没受影响，但留着是个坑。
- **仓库 `android/A7R3Probe/` 换成本版真实源码**，四个文件：`MainActivity` / `InkUi` / `PythonRuntime` / `UsbBridge`。之前那里是 v1.1.1 的单 Activity 版本，和发布的 APK 不是一套东西。
- **`build.ps1` 改为仓库内自包含**。运行时资源（`py-runtime.tar.gz`、`libusb`、`keystone`、`usb1`）体积太大不入库，放在仓库根的 `build-assets/`，缺失时脚本先列清单再退出。

## 可复现性

用 `build-assets/` 下同样资源构建，**88 个包内条目与这个 APK 逐字节一致**——条目数、大小、每项 SHA-256 全部对上。

整体 SHA-256 不同，差异只在 zip 条目时间戳与 v2/v3 签名块，这两样每次构建都会变。

## 已知空缺

- **关闭 debuggable 后的注入流程没有接相机复测**。Java 层启动、USB 枚举、注入页界面、日志输出都正常；Python 子进程要拿到相机 fd 才会启动，这一步没触发。等接上相机点一次就知道。
- LUT 对 **RAW / 视频 / HDMI 外录 / S-Log** 的作用仍未实测，同 v1.2.0。
- Lumix 包是 S5M2 原厂矩阵 + GX80 曲线的近似，不是逐字节复刻。

## 升级

直接覆盖安装（versionCode 17 > 16）。脚本树每次启动自动覆盖，不用清数据。

如果之前用 `run-as` 做过调试，注意 v1.2.1 起这条路走不通了，需要调试请自行改 manifest 重新签名。

## 许可

GPL-3.0。Sony、α、ILCE-7RM3 为 Sony Group Corporation 商标，本项目与其无隶属关系。

**使用风险自负。**
