# A7R3 Toolkit v1.1.1

尝试在 **Sony α7R III（ILCE-7RM3，固件 v3.10）** 上叠加第 7 类「拓展菜单」+ 自定义 LUT。这是非官方手段，能做什么、不能做什么写在下面。

不写 Flash、不改固件文件。所有改动只存在于运行内存，关机或拔电池即恢复原厂。

---

## 先明确：哪些能退，哪些只能拔电池

| 组件 | 能否机内退出 | 退出方式 | 断电后 |
|---|---|---|---|
| 拓展菜单（Tab7 三页） | 能 | `quit.py` / App「退出插件」 | 消失 |
| 快门音效 / 残影守卫 | 能，随菜单主体一并 disable | 同上 | 消失 |
| LUT 四管线 `a7r3_fl4.ko` | **不能**，`exit` 指针为 0 | 仅断电 | 消失 |

**本版起默认只注菜单**。LUT 需要显式开启（电脑 `--with-lut`，手机勾选「启用 LUT」）。

---

## 相比 v1.1 的变化

- **默认不加载 LUT**：`m2_deploy.py` 新增 `--with-lut`，不再默认 `insmod a7r3_fl4.ko`
- **注入前重复检查**：读 `/proc/<im.elf>/maps`，已有 `addon_ram*` 直接拒绝并提示拔电池（返回码 8）
- **LUT 前置探针**：加载 `a7r3_fl4` 之前先跑 `a7r3_lut_probe.ko` 检查四管线可写性，失败则不加载
- **APK 1.1.1**：注入页新增「启用 LUT（加载内核模块）」勾选项，默认不勾
- **文档**：新增能力矩阵、前置条件对照表、LUT 作用范围（实测）表；未测项如实标注
- **SHA256SUMS**：仓库根与发行包各一份

---

## 包含什么

| 文件 | 说明 |
|---|---|
| `apk/A7R3Probe-v1.1.apk` | 手机端前端，versionCode 15 / versionName 1.1.1 |
| `termux/setup.sh` | Termux 端一键部署 |
| `termux/a7r3.tar.gz` | 注入链路与固件侧产物 |
| `教程.html` | 图文教程 |
| `使用说明.md` | 纯文字版 |
| `SHA256SUMS` | 本包内文件哈希 |

固件侧产物（在 tar.gz 内）：`.so` 332,228 B / `a7r3_fl4.ko` 17,284 B / 探针 3,856 B / LUT 包 38,832 B。

---

## 已知空缺

- LUT 对 **RAW / 视频 / HDMI 外录 / S-Log** 的作用尚未实测，README 中标为「未测」，不做推测
- 样张（同场景开关对比）还没有整理，也没有放进 Releases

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
