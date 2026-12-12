# A7R3A INJECTOR v1.80 — 同步桌面 V1.80（相册显示增强）

同步自 [A7R3A-expanded-menu](https://github.com/1219864497a-tech/A7R3A-expanded-menu) 的 **V1.80** 构建。
APK 已用仓库自带的 `android/A7R3Probe/build_apk.py` 重建（同一份 debug 签名）。

## 变更

- 随包资产更新（**SO / KO 与桌面 V1.80 完全一致**）：

  | 文件 | 大小 | SHA-256 |
  | --- | ---: | --- |
  | `addon_lut.so` | 710,608 B | `5e84346df07025bb7ef37bdda1cf9d60429e7f139a67396935ca6e4e4782e1fd` |
  | `a7r3_fl4_r3a.ko` | 22,836 B | `bf32ab23f3c720ca49798d772c71c2d35bb1c319188504616c9903c040e108fa` |
  | `a7r3_fl4_r3a_probe.ko` | 20,912 B | `10930e07dc1d3848c6bc07f29ce6a98eec0abd7486c0e79f964d8fb44277f524` |

- 桌面 V1.80 的内容（手机端同一批 SO/KO，注入接口不变）：
  - **相册显示增强**：第 1 页第 3 行改成二级菜单，含 **相册显示焦点位置**（关/小/大）与
    **相册显示波形图**（关/绿色/白色，在相册信息页叠加 256×128 二维亮度波形）；
  - 新增帧缓冲持久叠加层 API（`a7r3_fb_overlay_*`），只写透明或属于自己的像素；
  - **0 个新库偏移**：波形用硬编码物理地址 + 只读映射，取不到时只是"不显示"，不会崩。
- 6 包 LUT（60 looks）未变，无需重新拷卡。
- **「检查更新」改为跳转浏览器**：发现新版本后打开本仓库的 GitHub Releases 页面下载，
  不再在 App 里下载并拉起安装器；接口不通时也会弹一个「打开 Releases」的入口。
  相应去掉 `REQUEST_INSTALL_PACKAGES` 权限与 `ApkProvider`（安装仍走系统「安装未知来源应用」流程）。
- 版本号与桌面统一为 **1.80**：`versionName 1.80` / `versionCode 34`；界面副标题 v1.80；
  同一份 debug 签名，可直接覆盖安装 v1.7.1（更早版本亦可）。
- 产物校验：根目录 `SHA256SUMS` 已按 V1.80 重算。

## 资产

| 文件 | 说明 |
| --- | --- |
| `A7R3A-INJECTOR-v1.80.apk` | 单 APK，内置 CPython 3.14 运行时，12,664,566 B |
| apk sha256 | `15e699ab1bf4d3dac06ca2f5f9f4c997ed23b1bf5c99abee01423034a8922c96` |

同一份 debug 签名，可直接覆盖安装 v1.7.1（不用先卸载）。

## 升级后建议自测

1. 第 7 类第 1 页第 3 行点进去：二级菜单里「相册显示焦点位置」「相册显示波形图」都在，能选中；
2. 单张回放 → DISP 信息页：波形按绿色/白色显示，翻页自动刷新；进菜单 / Fn / 连拍组封面时自动撤掉；
3. 第 2 页「插件版本」标题显示 `V1.80`；
4. 第 3 页 LUT 列表正常（`SDK_LUT_READY` 出现），选 look 画面有变化；
5. 退出插件后 `SDK_*_RESTORED=0x1` 全出，再注入不被 `addon_live` 拦住；
6. 设置 →「检查版本更新」：已是最新时提示版本号；把手机网络切到打不开 api.github.com 的环境，
   应弹出「检查更新失败 / 打开 Releases」，点它能在浏览器打开 Releases 页面。

## 上游与许可

| 上游 | 用途 | 许可 |
| --- | --- | --- |
| YN-error/a7r3-toolkit | 单 APK 框架 | GPL-3.0 |
| 1219864497a-tech/A7R3A-expanded-menu | A7R3A 的 SO / KO / 探针 | 代码 MIT |
| dino2048/ZVE10-Custom-LUT | LUT 素材（经 YN-error 移植） | GPL-3.0 |

只改内存、不写 Flash；非官方修改，仅面向个人自用。使用前请阅读仓库 `DISCLAIMER.md`。
