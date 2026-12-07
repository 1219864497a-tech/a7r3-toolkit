# A7R3Probe v1.4.0 — 增加 ILCE-7RM3A（A7R3A）支持

单 APK，内置 CPython 运行时，仍然**不依赖 Termux / 电脑**：切换 USB 模式 → 0336 认证 →
按机型加载内核模块与菜单 `.so` → 注入 LUT 包。

## 本次变更

| 项 | 内容 |
|---|---|
| 机型支持 | 注入页新增「机型」三档：**自动 / A7R3 / A7R3A**，选择会记住 |
| A7R3A 资产 | `addon_lut.so`（V1.32 构建）、`a7r3_fl4_r3a.ko`、站点探针、6 个 LUT 包（60 look） |
| 机型偏移 | A7R3 `dlopen 0xBC9 / dlerror 0xE05`；**A7R3A `0xBB1 / 0xDED`**（libc `svc` 均为 `0x24F78`） |
| USB PID | MSC：A7R3 `0x0BFF`、**A7R3A `0x0D99`**；服务模式都是 `0x0336` |
| LUT | 多包合并成单一 bundle → `/tmp_bt/a7r3_looks.bin`（A7R3A 60 look / A7R3 18 look），并尝试复制到卡片 `LUT/` |
| 拷卡判定 | 只认带 `DCIM` 的挂载点，排除 `/etc /setting /cert /lens /system /log` 等固件 vfat 分区 |
| 授权 | 切换后需二次授权；未授权时最多重试 3 次，日志打印 `[usb] 授权回调 granted=` |
| 其它 | `versionCode 25 / versionName 1.4.0`，沿用原 debug 签名，可直接覆盖升级 |

## 实测

2026-12-07，**ILCE-7RM3A fw 1.00**，Android + OTG：

```
[*] 机型（手动选择）: A7R3A -> dlopen=0xbb1 dlerror=0xded
[+] 已上传合并包 /tmp_bt/a7r3_looks.bin (129384 bytes, 60 looks, 上限 64)
[+] insmod A7R3A 内核模块成功 (15992 bytes)
[*] 机型档 A7R3A: a7r3_fl4_r3a.ko, RAM LUT 上限 64 looks
DEPLOY_RC 0
```

相机侧：第 7 大类菜单出现，内核 STAT `cat=60 / en=11111 / mask=f`。

> **A7R3A 请务必手选机型**：机身的 USB 型号串不区分 R3A，自动识别会落到 A7R3 档，
> 装错内核模块会得到 `patch or rollback failed: -22`。

## 来源与许可（重要）

本 APK 是在下列项目基础上做的移植，**未改变任何上游许可**：

| 上游 | 用途 | 许可 |
|---|---|---|
| [YN-error/a7r3-toolkit](https://github.com/YN-error/a7r3-toolkit) | 单 APK 框架（内置 CPython、UsbBridge、Termux 脚本、pmca 驱动） | **GPL-3.0** |
| [1219864497a-tech/A7R3A-expanded-menu](https://github.com/1219864497a-tech/A7R3A-expanded-menu) | A7R3A 的菜单 `.so`、FL4 内核模块、站点探针、构建脚本 | 代码 MIT |
| [dino2048/ZV-E10-Custom-LUT](https://github.com/dino2048/ZV-E10-Custom-LUT) | LUT 素材原始来源（经 YN-error `prebuilt/lut/` 移植到 R3 系列） | **GPL-3.0** |
| [Kevin2651486613/a7r3-ram-extension-menu](https://github.com/Kevin2651486613/a7r3-ram-extension-menu) | 菜单与注入链的原始实现 | 见其仓库 |

- 本仓库（fork）整体按上游 **GPL-3.0** 分发，源码随 APK 一并提供；
- `prebuilt/r3a/lut/*.bin` 为 GPL-3.0 素材，原样分发，未加任何额外限制；
- 这是**非官方**修改，不提供任何担保；**仅面向个人自用**，不鼓励商业分发；
- 只改相机内存（`/tmp_bt` tmpfs），不写 Flash，断电即恢复。

## 安装

1. 下载 `A7R3Probe-v1.4.0.apk`，直接覆盖安装（同签名）；
2. 相机：`MENU → 设置 → USB连接 → 大容量存储`，OTG 连接；
3. 注入页把「机型」选到 **A7R3A**，勾选「启用 LUT」；
4. 点「一键注入」，两次授权弹窗都点允许；
5. 相机第 7 大类 → 第 2 页 → 「刷新 SD 卡 LUT 包」→ 应显示 60 个 LUT。

> 勾选 LUT 会加载内核模块，**进程内无法卸载**，要恢复原厂需拔电池。

## 校验

```
A7R3Probe-v1.4.0.apk
sha256 = b44a5f0ac61701fd834a633accdf3bdaa1705dcc6a477bd05457f340e8c547b9
```
