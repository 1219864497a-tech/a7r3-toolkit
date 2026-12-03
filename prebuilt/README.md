# 预编译产物 (`prebuilt/`)

本目录随仓库附带纯原创、零 Sony 固件字节的预编译产物。

| 文件 | 大小 | SHA-256 | 说明 |
|---|---:|---|---|
| `demo_native_tab7_ram.so` | 332,228 B | `2605698275e5d531781478c2be026f7b41324eeed910b6f6936a8946aaacde2a` | 第 7 类拓展菜单主插件（含 Tab 7 Page 3 LUT 控制界面、4 个内置快门音效、回放残影守卫）。源码入口 [`src/entries/demo_native_tab7.c`](../src/entries/demo_native_tab7.c) |
| `a7r3_fl4.ko` | 17,284 B | `f25a0356fb3dc6a4df3c959ab11f132a7bf3fcde4e7aedaaf27f65bc63c7a71a` | 纯 RAM 4 管线 LUT 内核模块（挂载于 `av-cam.bin` 色彩矩阵 / 系数 / 3D 网格 / Gamma），双缓冲热加载版 |
| `a7r3_lut_probe.ko` | 3,856 B | `5b1e86873c28c1be5c9f8bdb2e87dcfa4bb13c8a154fd27627473921cd49fdff` | Stage 1 只读内核地址 / 指令指纹探针（6/6 匹配后自动 `rmmod`） |
| `lut/default-18-film.bin` | 38,832 B | `3fd0abbdd301a5cea10615c1e3441b44a21e7f8682cae7505c0b615312ae15b7` | `ZVLOOK01` v1 风格包，18 组电影风格。注入时自动上传到 `/tmp_bt/a7r3_looks.bin` |
| `archive/demo_native_tab7_ram_141096_upstream.so` | 141,096 B | `1a413ec94d7ea71b0e7784c842aa881917a6c154cd09c8e0a750efe361a3613c` | 回退件：上游基础版（无 LUT 页），随时可换回 |

## 选择规则

工具按以下顺序找产物，找到即用：

1. `build/` 下的本地编译版（开发者改过 `src/` 后重新编译时生成）
2. `prebuilt/` 下的版本（本目录）

安卓端由 `mobile/termux/m2_deploy.py` 直接指定 `prebuilt/` 路径，不读 `build/`。

## 合规

本目录所有产物均由本仓库基于 GPL-3.0 的原创 C 源码 freestanding 交叉编译生成，**不包含任何 Sony 固件二进制、系统字库或布局资产**。

水平仪 + 直方图同显载荷在运行时从用户自己的相机按需提取到 `/tmp_bt/dual_hud_payload.bin`，不随仓库分发。

## 重新编译

```powershell
python tools/a7r3_addon_console.py build     # .so
python tools/build_lut_kmod.py               # .ko
```

产物输出到 `build/`，需要覆盖 `prebuilt/` 时手动复制。
