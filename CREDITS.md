# 致谢 / CREDITS

本项目能存在，绝大部分建立在别人的工作上。**特别感谢 Kevin2651486613。**

---

## 上游主项目

### Kevin2651486613 — [a7r3-ram-extension-menu](https://github.com/Kevin2651486613/a7r3-ram-extension-menu)

本项目的基础与源头。以下内容来自上游：

- 拓展菜单 SDK 与 Tab7 原生菜单宿主（`src/entries/demo_native_tab7.c`）
- 自定义 LUT 模块（`src/modules/a7r3_lut.c` / `.h`）
- 纯 RAM 4 管线 LUT 内核模块 `a7r3_fl4.ko` 与只读探针 `a7r3_lut_probe.ko`（`src/kmod/`）
- `ZVLOOK01` 风格包格式与加载链路
- 桌面端注入工具链 `tools/deploy_ram.py`
- 双显 HUD、触摸手势、画幅遮罩、快门音效等模块
- 大量固件偏移与运行时结构的研究成果

本项目的绝大部分工作来自上游，这里做的只是移植、产物替换与少量修补。

---

## 上游协作者

### xyd779110951（Git 名 rochelimit）— 上游 [PR #1](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/1)

`mobile/` 整套安卓注入链路的原作者。上游并不是只有一个人在写，这套手机方案就是他贡献的：

- **`keystone.py`** — aarch64 的 Termux 没有 keystone 轮子，他把同一套调用接口转发给 Termux 软件源的 `llvm-mc` + `ld.lld` + `llvm-objcopy`，输出与真 keystone **逐字节一致**（`selftest.py` 内置三组基准）
- **`inject.py` / `m1_switch.py` / `m2_deploy.py` / `selftest.py`** — 通过 `termux-usb` 取 fd、`libusb_wrap_sys_device` 接管、复用桌面端 `deploy_ram.py` 完成纯 RAM 注入的整套流程
- 证明了「安卓 + OTG + 免 root 也能做和电脑一样的注入」

本仓库的手机注入是在这套地基上改的。**没有他，本仓库的安卓部分无从谈起。**

### 玖熙（1445916）— 上游 [PR #2](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/2) / [#4](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/4)

研究并实现了第 3 页的「启用 5GHz 热点」开关（默认关、写 Backup、可一键还原）：

- 查明 A7R3 的 **BCM4339 硬件本身支持 5GHz**，是出厂区域配置只放行了 2.4GHz
- 打通三层限制后，热点从「第 4 代 / 72 Mbps」变成「第 5 代 / 433 Mbps」
- 该 PR 尚未合并，但这条研究路径对本项目理解相机无线配置层有帮助

玖熙还在上游 [PR #3](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/3) 附了一份 **A7R3 Pro（Android OTG 注入器）** 的方案说明，是安卓注入路线上的另一条独立探索。本仓库的 `android/A7R3Probe/` 与它是两套独立实现。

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

- **Termux / termux-api** — 提供安卓端 USB 文件描述符桥接（`termux-usb`），v1.1 及更早的免 root 方案建立在这之上
- **libusb / python-libusb1** — 底层 USB 访问
- **LLVM / lld** — Termux 端的 ARM32 汇编与链接
- **Android SDK / JDK** — APK 构建

---

## 本项目的改动

由 **YN404** 完成，详见 [CHANGELOG.md](CHANGELOG.md#相对上游的完整差异)。概括：

- **固件侧产物换代**：`.so` 换成 377,820 B 完整版（两页拓展菜单、6 包 LUT 扫描表、4 个快门音效、回放残影守卫）；`a7r3_fl4.ko` 换成双缓冲热加载版
- **6 包 60 条 LUT 风格包**编入发行版并接进注入链路（`ZVLOOK01` v1，按品牌分文件上传）
- **单 APK 全内置**（v1.2.0）：内置裁剪版 CPython 3.14、keystone、libusb，手机端不再依赖 Termux
- **手机注入链路增强**：日志镜像、pyusb 符号丢失修复、LUT 自动加载、标记文件开关、异常栈捕获、`quit.py` 退出入口
- **定位并规避** `/tmp_bt` 挂载点与相机文件服务句柄不匹配导致的写入超时（蓝牙必须开）
- **电脑注入链路**：补回 `deploy_ram.py` 丢失的 LUT CLI，`cmd_probe_lut` 加卸载复核
- **`CinePivot`（包名 `com.a7r3.probe`）安卓前端**：界面、一键注入、退出插件、照片浏览
- 发行包、教程与文档

---

## 许可

上游与本项目均为 **GPL-3.0**。二次分发请保留本文件与版权声明。
