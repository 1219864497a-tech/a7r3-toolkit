# A7R3A INJECTOR v1.7.1 — 同步桌面 V1.71（STAPLE 追踪 AF）

同步自 [A7R3A-expanded-menu](https://github.com/1219864497a-tech/A7R3A-expanded-menu) 的 **V1.71** 构建。

## 变更

- 随包资产更新（**SO / KO 与桌面 V1.71 完全一致**）：

  | 文件 | 大小 | SHA-256 |
  | --- | ---: | --- |
  | `addon_lut.so` | 636,592 B | `d68f0fcfcc0c5437c72754c01dfff247ddf4d35f94cdd4e188fea35f29d89b23` |
  | `a7r3_fl4_r3a.ko` | 22,484 B | `1d35b2f3e3533cb7de7dc988b2e0515c4a572be3a8284a9ea42ab4a7f91f9064` |
  | `a7r3_fl4_r3a_probe.ko` | 20,560 B | `0a09a6a8c57aa956595dc55c898ddb7e56b49bd5ce91b6080e6b98fb1502a15b` |

- 桌面 V1.71 的内容（手机端同一批 SO/KO，界面不变）：
  - **STAPLE 追踪 AF**：主体跟踪从固件 Bayes Tracker 换成 STAPLE，第 2 页新增开关；纯内存补丁，关闭即逐字节还原；
  - 菜单改三页：第 1 页基础开关 / 第 2 页音效·STAPLE·恢复默认 / 第 3 页 LUT 参数与浮窗；
  - 桌面侧驱动策略改为随包 Zadig 2.8 手动绑一次（**手机端不涉及**，安卓走 libusb fd，不装 Windows 驱动）。
- 6 包 LUT（60 looks）未变，无需重新拷卡。
- 版本号：`versionName 1.7.1` / `versionCode 33`；界面副标题 v1.7.1。

## 资产

| 文件 | 说明 |
| --- | --- |
| `A7R3A-INJECTOR-v1.7.1.apk` | 单 APK，内置 CPython 3.14 运行时，12,635,894 B |
| apk sha256 | `50bcd8a4751930f384206da787c2d2043ab6234bc2c0cff673f23ab92fbbd65a` |

同一份 debug 签名，可直接覆盖安装 v1.7.0（不用先卸载）。

## 升级后建议自测

1. 注入后进第 7 类：**点行能打勾、能上下滑动翻页**；
2. 第 2 页 **STAPLE 增强** 开关能切换，`STAT` 里 `staple=` / `hits=` 有变化；
3. 第 3 页 LUT 页有列表（`SDK_LUT_READY` 出现），选 look 后画面变化；
4. 退出插件后 `SDK_*_RESTORED=0x1` 全出，再注入不被 `addon_live` 拦住。

## 上游与许可

| 上游 | 用途 | 许可 |
| --- | --- | --- |
| YN-error/a7r3-toolkit | 单 APK 框架 | GPL-3.0 |
| 1219864497a-tech/A7R3A-expanded-menu | A7R3A 的 SO / KO / 探针 | 代码 MIT |
| dino2048/ZVE10-Custom-LUT | LUT 素材（经 YN-error 移植） | GPL-3.0 |

只改内存、不写 Flash；非官方修改，仅面向个人自用。使用前请阅读仓库 `DISCLAIMER.md`。
