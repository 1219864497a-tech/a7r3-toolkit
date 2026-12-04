# A7R3 Toolkit v1.2.0

尝试在 **Sony α7R III（ILCE-7RM3，固件 v3.10）** 上叠加第 7 类「拓展菜单」与自定义 LUT。这是非官方手段，能力边界写在下面，不做超出实测的承诺。

不写 Flash、不改固件文件。所有改动只在运行内存，关机或拔电池即回原厂。

---

## 这一版做了什么

**手机端从「Termux 前端」变成「一个 APK 搞定」。**

v1.1 及之前，手机上要先装 Termux 和 Termux:API，再跑脚本，APK 只是一个壳。v1.2.0 把裁剪版 CPython 3.14.10、keystone、libusb、usb1 全部打进 APK，插上相机点一次即可，不再需要 Termux。

**LUT 从 1 包 18 组扩到 6 包 60 条。**

Sony 10 / Fuji 12 / Kodak 15 / Leica 12 / Ricoh 6 / Lumix 5。注入时按原名整目录上传，相机里的「LUT 管理 → 切换 LUT 风格包」可以逐包切换。

**界面重做。**

纸色底、白卡黑边、紫色强调的「黑白漫画 / P5」方向，卡片改成手绘撕纸边。注入页两段长说明默认收起，点箭头展开；LUT 无法卸载的风险常驻在外，不跟着折叠。

---

## 先明确：哪些能退，哪些只能拔电池

| 组件 | 能否机内退出 | 退出方式 | 断电后 |
|---|---|---|---|
| 拓展菜单（两页） | 能 | App「退出插件」 | 消失 |
| 快门音效 / 残影守卫 | 能，随菜单主体一并 disable | 同上 | 消失 |
| LUT 四管线 `a7r3_fl4.ko` | **不能**，`exit` 指针为 0 | 仅断电 | 消失 |

**本版仍默认只注菜单**。LUT 需要手动勾选「启用 LUT」，勾选前请确认能接受「只能拔电池收场」。

---

## 包含什么

| 文件 | 说明 |
|---|---|
| `A7R3Probe-v1.2.apk` | 单 APK 全内置前端，versionCode 16 / versionName 1.2.0，12,840,607 B |

`A7R3Probe-v1.2.apk` SHA-256：`565e9de19bff141c2a310fdc47b18c862ff5f4d21cdda0e94611b681218b0de2`

APK 内置的固件侧产物：

- `demo_native_tab7_ram.so` 377,820 B（两页拓展菜单，6 包扫描表）
- `a7r3_fl4.ko` 17,284 B
- `a7r3_lut_probe.ko` 3,856 B
- `lut/` 6 包 60 条，合计 129,504 B

哈希见仓库根 `SHA256SUMS`，与 APK 内一致。

---

## 实测情况

发布后补测，两条链路都跑通了：

- **手机 App「一键注入」**：相机两页拓展菜单正常出现，LUT 管理里 6 个包可见
- **电脑端脚本**：同样注入成功，`SDK_LUT_PACKS=0x6`

数据只到这一步。菜单项逐个是否可用、每个 LUT 的实际观感，仍需在机身上自己试。

---

## 已知空缺

- LUT 对 **RAW / 视频 / HDMI 外录 / S-Log** 的作用仍未实测，标为「未测」，不做推测。
- Lumix 包是 **S5M2 原厂 CC2 3×3 矩阵 + GX80 曲线 / 网格**的近似，不是逐字节复刻。
- APK 构建工程没有随仓库同步，Releases 只提供编译好的 APK。

---

## 致谢

- **Kevin2651486613** — 上游主项目，拓展菜单 SDK / 菜单宿主 / LUT 内核模块 / 加载链路的作者
- **xyd779110951（rochelimit）** — `mobile/` 安卓链路原作者（上游 PR #1）
- **玖熙（1445916）** — BCM4339 5GHz 热点研究（PR #2/#4）、A7R3 Pro 方案说明（PR #3）
- **ma1co** — Sony-PMCA-RE
- **dino2048** — ZV-E10-Custom-LUT

完整名单见 [CREDITS.md](https://github.com/YN-error/a7r3-toolkit/blob/main/CREDITS.md)。

---

## 许可

GPL-3.0。Sony、α、ILCE-7RM3 为 Sony Group Corporation 商标，本项目与其无隶属关系。

**使用风险自负。**
