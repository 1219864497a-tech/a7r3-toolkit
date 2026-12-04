# 预编译产物 (`prebuilt/`)

本目录随仓库附带纯原创、零 Sony 固件字节的预编译产物。

| 文件 | 大小 | SHA-256 | 说明 |
|---|---:|---|---|
| `demo_native_tab7_ram.so` | 377,820 B | `cb61ee44fa5701ddc60bd1a0fd60ff72a4f6c2fb6142bb860e8d1b6100a512c5` | 第 7 类拓展菜单主插件（两页拓展菜单、LUT 控制界面、6 包固定扫描表、回放残影守卫）。源码入口 [`src/entries/demo_native_tab7.c`](../src/entries/demo_native_tab7.c) |
| `a7r3_fl4.ko` | 17,284 B | `f25a0356fb3dc6a4df3c959ab11f132a7bf3fcde4e7aedaaf27f65bc63c7a71a` | 纯 RAM 4 管线 LUT 内核模块（挂载于 `av-cam.bin` 色彩矩阵 / 系数 / 3D 网格 / Gamma），双缓冲热加载版 |
| `a7r3_lut_probe.ko` | 3,856 B | `5b1e86873c28c1be5c9f8bdb2e87dcfa4bb13c8a154fd27627473921cd49fdff` | Stage 1 只读内核地址 / 指令指纹探针（6/6 匹配后自动 `rmmod`） |
| `lut/a7r3_looks_sony.bin` | 21,584 B | `985ce1ae9c02ea51b969ce5b48340226a156e3c9dec339f6ea237d2d4a8ea7d0` | Sony 原厂 10 条 |
| `lut/a7r3_looks_fuji.bin` | 25,896 B | `aea11c73fc5b6d1c4e303d29f83c6db45206c50ff3f9a45fdc9860e3b4bdb7ee` | Fuji 胶片 12 条 |
| `lut/a7r3_looks_kodak.bin` | 32,364 B | `f4d79cee2b5eeeecfd14e94c58e3588b339001f1aa8e078be70bd8bf6f46c75a` | Kodak 胶片 15 条 |
| `lut/a7r3_looks_leica.bin` | 25,896 B | `138d6b676248da3f53997fcfad4f865f9aca6914f2ac576329ca908a7f299b32` | Leica 风格 12 条 |
| `lut/a7r3_looks_ricoh.bin` | 12,960 B | `630eb3deb861b3c79a59c14a363d63859fdd82ea19d137a0138d7cf674a9204a` | Ricoh 风格 6 条 |
| `lut/a7r3_looks_panasonic-s5m2-classic.bin` | 10,804 B | `b76634d2310d1e1046e18c3ce95baa47ae4ee3d626abe277b34f0a42f53c35c4` | Lumix 经典 5 条 |
| `archive/demo_native_tab7_ram_141096_upstream.so` | 141,096 B | `1a413ec94d7ea71b0e7784c842aa881917a6c154cd09c8e0a750efe361a3613c` | 回退件：上游基础版（无 LUT 页），随时可换回 |

LUT 合计 6 包 60 条，注入时整目录上传到 `/tmp_bt/a7r3_looks_*.bin`，由主插件内置扫描表逐个识别。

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
