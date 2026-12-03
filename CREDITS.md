# 致谢 / CREDITS

本项目能够存在，几乎全部建立在别人的工作上。**特别感谢 Kevin2651486613。**

---

## 上游主项目

### Kevin2651486613 — [a7r3-ram-extension-menu](https://github.com/Kevin2651486613/a7r3-ram-extension-menu)

本项目的基础与源头。以下内容均来自上游，本仓库未做逻辑改动：

- 拓展菜单 SDK 与 Tab7 原生菜单宿主（`src/entries/demo_native_tab7.c`）
- 自定义 LUT 模块（`src/modules/a7r3_lut.c` / `.h`）
- 纯 RAM 4 管线 LUT 内核模块 `a7r3_fl4.ko` 与只读探针 `a7r3_lut_probe.ko`（`src/kmod/`）
- `ZVLOOK01` 风格包格式与加载链路
- 桌面端注入工具链 `tools/deploy_ram.py`（本项目仅移植了 CLI 以外的部分）
- 双显 HUD、触摸手势、画幅遮罩、快门音效等模块
- 大量固件偏移与运行时结构的研究成果

没有他的工作，这个项目不存在。

---

## 协议与格式研究

### ma1co — [Sony-PMCA-RE](https://github.com/ma1co/Sony-PMCA-RE)（MIT）

Sony USB Service Mode / Senser 协议的先行研究。本项目使用的 `pmca` Python 包（`tools/vendor/pmca/`）来源于此，认证流程、终端通道、文件传输都建立在它的实现之上。

### dino2048 — [ZV-E10-Custom-LUT](https://github.com/dino2048/ZV-E10-Custom-LUT)（MIT）

BIONZ X 4 管线自定义 LUT 架构、`ZVLOOK01` 二进制包格式、`0x7E57..0x7E5E` 控制 ABI 的设计参考。本仓库的 A7R3 v3.10 纯 RAM 适配是在此基础上的重写实现。

---

## 硬件与结构研究

- **Bigrabbit057** — A7R3 双显 HUD 布局与显存结构研究
- **Derek2011cc** — Sony 相机运行时逆向
- **chocotan** — Sony 固件与协议研究
- **robinshie** — Sony 相机改造相关工具
- **DavidBuchanan314** — Sony 设备安全研究

---

## 平台与工具

- **Termux / termux-api** — 提供了安卓端 USB 文件描述符桥接（`termux-usb`），让免 root 的 USB 访问成为可能
- **libusb / python-libusb1** — 底层 USB 访问
- **LLVM / lld** — Termux 端的 ARM32 汇编与链接
- **Android SDK / JDK** — APK 构建

---

## 本项目（安卓移植）的改动

由 **YN404** 完成，详见 [CHANGELOG.md](CHANGELOG.md)。概括：

- 安卓免 root 注入链路（`mobile/termux/`）：`termux-usb` → `libusb_wrap_sys_device` → 复用上游 `deploy_ram.py`
- `A7R3 Probe` 安卓应用：界面、一键注入、退出插件、照片浏览
- 定位并规避 `/tmp_bt` 挂载点与相机文件服务句柄不匹配导致的写入超时
- 把 YN01 桌面版产物（332 KB `.so` + LUT 内核模块 + 18 组风格包）移植进手机链路
- 发行包、教程与文档

---

## 许可

上游与本项目均为 **GPL-3.0**。二次分发请保留本文件与版权声明。
