# A7R3 Toolkit · 纯 RAM 拓展菜单

给 **Sony α7R III（ILCE-7RM3）** 的相机固件加一层运行时扩展：第 7 类「拓展菜单」+ 自定义 LUT。

**本质是固件侧的运行时注入**——在相机运行内存里加载一个菜单宿主（`.so`）和一个 LUT 内核模块（`.ko`），**不写 Flash、不改固件文件、不刷机**，断电即恢复原厂。

往相机里送这套东西有两条路，注入的内容完全一致，选一条即可：

- **电脑**：Windows + USB 数据线 + Python
- **手机**：安卓 + OTG 转接线 + Termux（免 root）

---

## 这套东西由什么组成

| 组件 | 作用 | 落点 |
|---|---|---|
| `demo_native_tab7_ram.so` | 第 7 类拓展菜单宿主：三个页面、触摸手势、HUD、快门音效、LUT 控制界面 | 相机运行内存 |
| `a7r3_fl4.ko` | LUT 内核模块：挂载 BIONZ X 的 4 个色彩管线（色彩矩阵 / 系数 / 3D 网格 / Gamma） | 相机内核 |
| `lut/default-18-film.bin` | `ZVLOOK01` 风格包，18 组电影风格 | 相机 `/tmp_bt/a7r3_looks.bin` |
| 注入器 | 把上面三样送进去 | 电脑或手机 |

注入器做的事只有三件：让相机进 USB Service Mode、把文件写进相机内存、触发加载。**它不改变注入结果**——电脑和手机注进去的是同一份产物。

---

## 基于什么项目

| 来源 | 说明 |
|---|---|
| [Kevin2651486613/a7r3-ram-extension-menu](https://github.com/Kevin2651486613/a7r3-ram-extension-menu) | 上游主项目（GPL-3.0）。拓展菜单 SDK、Tab7 原生菜单宿主、LUT 内核模块、`ZVLOOK01` 加载链路、桌面端 `deploy_ram.py` 全部来自这里 |
| [ma1co/Sony-PMCA-RE](https://github.com/ma1co/Sony-PMCA-RE) | Sony USB Service Mode / Senser 协议的先行研究（MIT） |
| [dino2048/ZV-E10-Custom-LUT](https://github.com/dino2048/ZV-E10-Custom-LUT) | BIONZ X 4 管线自定义 LUT 架构、`ZVLOOK01` 包格式参考（MIT） |

上游的 `mobile/` 安卓链路由协作者 **xyd779110951** 通过 [PR #1](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/1) 贡献，本仓库的手机注入是在这套地基上改的。

---

## 相对上游改了什么

- **产物换代**：`demo_native_tab7_ram.so` 从 160,180 B 换成 **332,228 B** 完整版（Tab7 第 3 页 LUT 界面、4 个快门音效、回放残影守卫）；`a7r3_fl4.ko` 换成 **17,284 B 双缓冲热加载版**，取消原先 8 次刷新上限
- **`m2_deploy.py` 大幅扩展**（7,962 → 13,119 B，+139 行）：stdout/stderr 日志镜像、pyusb 缺失导致的符号丢失修复、LUT 自动加载与风格包上传、`looks.bin` 覆盖、`.no_lut` / `.diag` 标记开关、异常栈捕获、`os._exit` 跳过 libusb finalizer
- **新增 `quit.py`**：上游没有「退出插件」入口
- **`deploy_ram.py`**：`cmd_probe_lut` 增加 `rmmod` 30 秒超时保护与 `/proc/modules` 卸载复核；`--lut-bundle` 默认路径改为 `prebuilt/lut/default-18-film.bin`
- **自带 `android/A7R3Probe/`**：一套安卓前端（首页 / 注入页 / 照片浏览），和上游社区的 A7R3 Pro 方案（[PR #3](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/3)，未合并）互相独立

逐个文件的差异与行数见 [CHANGELOG.md](CHANGELOG.md#相对上游的完整差异)。

---

## 功能

| 位置 | 功能 |
|---|---|
| 第 7 类 第 1 页 | 拓展菜单主页、双显 HUD、画幅遮罩 |
| 第 7 类 第 2 页 | 触摸手势、对焦辅助 |
| 第 7 类 第 3 页 | **自定义 LUT**：18 组内置电影风格 + 强度 / 对比度 / 饱和度 / 褪色，同步作用于实时取景、EVF 与直出 JPEG |
| 全局 | 4 个快门音效、回放残影守卫 |

---

## 部署

注入方式二选一，产物相同。

### A. 电脑注入（Windows）

需要：Python 3.10+、USB 线、Zadig（装 libusb 驱动）。

1. `pip install -r requirements.txt`
2. 相机 USB 设为「大容量存储」，用 Zadig 把设备驱动换成 libusb
3. `python tools/deploy_ram.py deploy --with-lut --lut-bundle prebuilt/lut/default-18-film.bin`

完整步骤见 **[docs/INSTALL_PC.md](docs/INSTALL_PC.md)**。

### B. 手机注入（安卓，免 root）

需要：安卓 8.0+、支持 OTG、OTG 转接线、能上网（装约 100 MB 依赖）。

1. 安装 `Termux`、`Termux:API`、`A7R3Probe` 三个 APK
2. 解压发行包，在 Termux 里执行 `bash setup.sh`
3. 相机开蓝牙 → 拔电池冷启动 → USB 设为「大容量存储」
4. OTG 接手机，打开 A7R3 Probe → 注入 → 一键注入

完整步骤见 **[docs/INSTALL_ANDROID.md](docs/INSTALL_ANDROID.md)**。

---

## 注意事项

**这几条不照做会失败，甚至可能出问题。**

1. **固件必须是 v3.10**。程序有型号与版本校验，不匹配会主动拒绝，不会写入任何东西。
2. **相机蓝牙必须打开**。Sony 的 BTUtils 只在蓝牙启用时才挂载 `/tmp_bt` tmpfs，注入引擎写文件依赖这个挂载点。蓝牙关着时脚本会自己挂一个，但 `im.elf` 的文件服务句柄对不上，写入必然超时。
3. **每次关机 / 拔电池后，拓展菜单就没了**。它只存在于内存里，想用就重新注入一次。
4. **「退出插件」只能卸掉菜单主体**。LUT 内核模块 `a7r3_fl4.ko` 的 exit 指针是 0，`rmmod` 不生效，那部分钩子要拔电池才能清掉。
5. **不要重复注入**。相机里已有实例时再注一次会报 `SDK_TAB7_BAD_ROOT` 和一堆 `*_MISMATCH`，拔电池冷启动再跑。
6. **电量保持在 40% 以上**。低电量时相机可能在注入中途掉回充电模式，USB 断开。
7. **不要在注入过程中拔线**。写内存时中断，轻则本次失败，重则相机需要断电重启。

---

## 免责声明

**使用本工具即表示你已阅读并接受 [DISCLAIMER.md](DISCLAIMER.md) 的全部内容。**

简要版：

- 本工具通过 USB Service Mode 操作相机的**运行内存**，属于**非官方手段**，Sony 不支持、不认可。
- 虽然全程不写 Flash、不改固件文件，但**操作失误、意外断电、USB 中断仍有风险**，可能导致相机死机、需要拔电池，极端情况下存在损坏设备的可能性。
- **一切后果由使用者自行承担**。作者与贡献者不对任何直接或间接损失负责。
- 请勿用于商业用途或批量改装；由此产生的保修失效、法律责任等，与本项目无关。

---

## 致谢

- **Kevin2651486613** — 上游主项目作者。拓展菜单 SDK、Tab7 原生菜单宿主、LUT 内核模块、`ZVLOOK01` 加载链路、桌面端注入工具都是他的工作。本仓库的固件侧产物直接建立在这之上
- **xyd779110951（rochelimit）** — 上游 [PR #1](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/1) 作者，`mobile/termux/` 整套安卓链路由他贡献：`keystone.py`（用 `llvm-mc` + `ld.lld` + `llvm-objcopy` 替代 Termux 缺失的 keystone，输出与真 keystone 逐字节一致，`selftest.py` 内置三组基准）、`inject.py`、`m1_switch.py`、`m2_deploy.py`、`selftest.py`。没有这套地基，本仓库的手机注入无从谈起
- **玖熙（1445916）** — 上游 [PR #2](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/2) / [#4](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/4) 作者，研究出 A7R3 的 BCM4339 打通三层区域限制后可以跑 5GHz 热点（2.4G 72 Mbps → 5G 433 Mbps）；[PR #3](https://github.com/Kevin2651486613/a7r3-ram-extension-menu/pull/3) 还附了 A7R3 Pro（Android OTG 注入器）的方案说明。这些探索为安卓注入路线提供了参考
- **ma1co** — Sony-PMCA-RE，USB Service Mode / Senser 协议研究的开路者
- **dino2048** — ZV-E10-Custom-LUT，BIONZ X 4 管线 LUT 架构参考
- **Bigrabbit057** — A7R3 双显 HUD 布局与显存结构研究
- **Derek2011cc / chocotan / robinshie / DavidBuchanan314** 等 Sony 逆向社区研究者
- **Termux / termux-api** 项目组，提供了安卓端 USB 文件描述符桥接能力

完整名单见 [CREDITS.md](CREDITS.md)。

---

## 许可

本项目遵循上游 **GPL-3.0**，见 [LICENSE](LICENSE)。

`A7R3 Probe` APK 为独立实现，不含上游代码。

Sony、α、ILCE-7RM3 等为 Sony Group Corporation 商标，本项目与其无任何隶属或授权关系。

---

## 仓库结构

```
a7r3-android-toolkit/
├── prebuilt/               固件侧产物（.so 菜单宿主 / .ko LUT 模块 / LUT 风格包）
├── src/                    上游 C 源码（菜单宿主、LUT 模块）
├── tools/                  注入工具链（deploy_ram.py、LUT 内核模块构建等）
├── mobile/termux/          手机注入链路（inject.py / m2_deploy.py / quit.py）
├── android/A7R3Probe/      手机注入用的安卓前端（Java + 资源 + build.ps1）
├── docs/                   安装、架构、排错文档
├── README.md
├── CREDITS.md
├── DISCLAIMER.md
├── CHANGELOG.md
└── LICENSE
```
