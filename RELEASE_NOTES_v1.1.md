# A7R3 Toolkit v1.1

给 **Sony α7R III（ILCE-7RM3，固件 v3.10）** 加第 7 类「拓展菜单」+ 自定义 LUT 的**纯 RAM 注入**发行包。

**不写 Flash、不改固件、不刷机**，断电即回原厂。

---

## 包含什么

| 文件 | 说明 |
|---|---|
| `apk/A7R3Probe-v1.1.apk` | 手机端前端（96 KB，versionCode 14） |
| `termux/` | 手机注入链路（`setup.sh` + `a7r3.tar.gz`） |
| `教程.html` | 完整图文教程，11 章 |
| `使用说明.md` | 纯文字版说明 |

固件侧产物（在 `a7r3.tar.gz` 内）：

- `demo_native_tab7_ram.so` — 332,228 B，Tab7 三页菜单宿主（含 LUT 界面、4 音效、残影守卫）
- `a7r3_fl4.ko` — 17,284 B，双缓冲热加载 LUT 内核模块
- `a7r3_lut_probe.ko` — 3,856 B，只读探针
- `lut/default-18-film.bin` — 38,832 B，18 组电影风格

---

## 两种注入方式，产物一致

- **电脑**：Windows + USB 线 + Python，`python tools/deploy_ram.py deploy --with-lut`
- **手机**：安卓 8.0+ + OTG + Termux（免 root），App 里点「一键注入」

详细步骤见仓库 [README](https://github.com/YN-error/a7r3-toolkit#部署)。

---

## 必须注意

1. **固件必须 v3.10**，不匹配会主动拒绝
2. **相机蓝牙必须打开**——`/tmp_bt` 只有蓝牙启用时才由相机自己挂载，否则写入必然超时
3. **关机 / 拔电池后菜单消失**，需要重新注入
4. **不要重复注入**，会报 `SDK_TAB7_BAD_ROOT`
5. 详见 [DISCLAIMER.md](https://github.com/YN-error/a7r3-toolkit/blob/main/DISCLAIMER.md)

---

## 致谢

- **Kevin2651486613** — 上游主项目，拓展菜单 SDK / 菜单宿主 / LUT 内核模块 / 加载链路的作者
- **xyd779110951（rochelimit）** — `mobile/` 安卓链路原作者（上游 PR #1），含 `keystone.py` 用 `llvm-mc` + `ld.lld` 替代 Termux 缺失的 keystone
- **玖熙（1445916）** — BCM4339 5GHz 热点研究（上游 PR #2/#4）、A7R3 Pro 安卓注入器方案（PR #3）
- **ma1co** — Sony-PMCA-RE，USB Service Mode 协议先行研究
- **dino2048** — ZV-E10-Custom-LUT，BIONZ X 4 管线 LUT 架构参考

完整名单见 [CREDITS.md](https://github.com/YN-error/a7r3-toolkit/blob/main/CREDITS.md)。

---

## 许可

GPL-3.0。Sony、α、ILCE-7RM3 为 Sony Group Corporation 商标，本项目与其无隶属关系。

**使用风险自负。**
