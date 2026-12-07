# A7R3Probe / CinePivot 安卓前端

v1.2.1 源码。单 APK，内置 CPython 运行时，不依赖 Termux。

## 目录

| 路径 | 内容 |
|---|---|
| `java/com/a7r3/probe/MainActivity.java` | 三页界面：主页 / 注入 / 照片 |
| `java/com/a7r3/probe/InkUi.java` | 自绘控件：撕纸卡、五角星、网点、折叠动画 |
| `java/com/a7r3/probe/PythonRuntime.java` | 运行时解压、脚本覆盖、子进程启动 |
| `java/com/a7r3/probe/UsbBridge.java` | USB Host 枚举与文件描述符 |
| `res/` | 图标与主题 |
| `build.ps1` | aapt2 → javac → d8 → zipalign → apksigner |
| `make_icon.py` / `make_icon_board.py` | 图标生成 |

## 构建前提

运行时资源体积大，不进仓库，需要自行放在仓库根的 `build-assets/`：

| 文件 | 说明 |
|---|---|
| `py-runtime.tar.gz` | CPython 3.14.10 aarch64 裁剪运行时，含 `bin/python3.14` 与标准库 |
| `libs/arm64-v8a/libkeystone.so` | keystone 汇编引擎（ARM32） |
| `libs/arm64-v8a/libusb-1.0.so` | libusb 1.0.30 |
| `usb1-pkg/usb1/` | python-libusb1 包 |
| `scripts/keystone.py` | ctypes 版 keystone 封装（替换 Termux 版） |

缺任何一个，`build.ps1` 会直接报缺失清单，不会走到一半才失败。

脚本树不需要单独准备：`build.ps1` 会自动从仓库根拷 `tools/`、`prebuilt/`、`mobile/termux/*.py` 进 APK 的 assets。

## 构建

```powershell
pwsh -File build.ps1
# 产物：out/A7R3Probe.apk
```

依赖：JDK 17、Android SDK build-tools 34.0.0、android-34 platform。路径写在脚本头部，按本机改。

`-SkipStage` 可复用上次的 `assets/` 与 `lib/`，只改 Java 时快一些。

## 可复现性

用 `build-assets/` 下同样资源构建，88 个包内条目与 Release 的 v1.2.1 APK 逐字节一致，条目数、大小、每项 SHA-256 全对得上。

整体 SHA-256 不同，差异只在 zip 条目时间戳与 v2/v3 签名块——这两样每次构建都会变。

## 签名

`debug.keystore` 是公开的调试签名（别名 `a7r3`，密码 `android`），只适合 sideload。自行分发请换自己的签名，否则会与官方包签名冲突。

## 版本

| versionCode | versionName | 变化 |
|---:|---|---|
| 17 | 1.2.1 | `debuggable=false`；同步修好 `--lut-pack-dir` 的 `deploy_ram.py` |
| 16 | 1.2.0 | 单 APK 首版，6 包 60 条 LUT |

## 说明

- `targetSdk=28` 是刻意的：Android 10 起对 `targetSdk>=29` 的应用禁止在私有目录 `execve`，而本工具需要跑自带的 CPython。
- v1.2.1 起 `android:debuggable="false"`，`run-as` 不可用，调试请自行改回。
## 构建（无 PowerShell 7 / 新版 JDK 时）

`build.ps1` 需要 PowerShell 7 与 JDK 17。只有 PowerShell 5.1 + 新 JDK（21）时用同一流程的 Python 版：

```powershell
$env:A7R3_JDK = "C:\tools\jdk21"
$env:A7R3_SDK = "C:\dsh workspace\android-sdk"      # 需含 build-tools/34.0.0 与 platforms/android-34
$env:A7R3_R8_JAR = "C:\dsh workspace\r8\r8-9.5.34.jar"   # 可选，见下
python build_apk.py
# 产物：out/A7R3Probe.apk
```

新 JDK 用 `javac 21 --release 8` 编出来的匿名内部类，会让 build-tools 34 自带的
R8 8.2 在 d8 阶段抛 NPE（`u2.<init>: String.length() ... null`）。用 Google Maven
上的新 R8 即可（`com.android.tools.r8.D8`，jar 直接 `-cp` 调用），不设
`A7R3_R8_JAR` 时回退到 build-tools 自带 d8。

## v1.3 变更（本仓库 fork）

- 机型自动识别：`ILCE-7RM3` / `ILCE-7RM3A`，分别用各自的 libdl 偏移与
  `prebuilt/`、`prebuilt/r3a/` 下的 SO/KO/探针/LUT
- LUT 6 包合并成单一 bundle 走 `/tmp_bt/a7r3_looks.bin`，并尝试复制到卡 `LUT/`
- 版本号 1.3.0 / versionCode 18（同 debug 签名，可直接覆盖 v1.2.1 升级）
