# 更新记录 / CHANGELOG

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

---

## v1.1 — 2026-12-04

**首个完整功能版：LUT 四管线全链路跑通。**

### 新增

- **LUT 四管线内核模块加载**：注入时自动 `insmod a7r3_fl4.ko`，挂载色彩矩阵 / 系数 / 3D 网格 / Gamma 四条管线
- **18 组内置电影风格**：`prebuilt/lut/default-18-film.bin`（38,832 B，`ZVLOOK01` 格式），注入时自动上传到 `/tmp_bt/a7r3_looks.bin`
- 注入引擎升级为 **332,228 B** 完整版 `.so`（含第 7 类第 3 页 LUT 界面、4 个快门音效、回放残影守卫），替代原 141,096 B 基础版
- `A7R3 Probe` v1.1（versionCode 14）

### 修复

- **定位写入超时根因**：`/tmp_bt` 必须由相机自身挂载（蓝牙启用时 BTUtils 挂载 `size=1024k` tmpfs）。若由脚本 `mount -t tmpfs` 新建，`im.elf` 的文件服务句柄指向挂载前路径，`writeFile` 必然超时。已在文档与启动检查中体现
- 环境变量无法穿透 `termux-usb`（脚本运行在 Termux:API 进程），开关一律改为标记文件
- LUT 包上传时 `check_tmpbt_space` 的空间判定在 1 M 挂载下会误报，改为按实际需要计算
- Python 3.14 下 libusb1 finalizer 在解释器退出时抛 `AssertionError`，改为跳过 atexit 硬退出
- `mobile/termux/quit.py` 未被打入发行包，导致「退出插件」失败

### 文档

- `docs/INSTALL_ANDROID.md` / `docs/INSTALL_PC.md` / `docs/TROUBLESHOOTING.md`
- 把「相机蓝牙必须打开」提升为首要前置条件

---

## v1.0 — 2026-12-03

**安卓首版，菜单主体可用。**

### 新增

- 安卓免 root 注入链路：`termux-usb` 获取 fd → `libusb_wrap_sys_device` → 复用上游 `deploy_ram.py`
- `A7R3 Probe` APK v1.0（versionCode 13）：首页 / 注入页 / 照片浏览 / 一键注入 / 退出插件
- Termux 部署脚本 `setup.sh`、自检 `selftest.py`
- 发行包 `A7R3-Toolkit-v1.0.zip`

### 修复

- Termux 环境无 `pyusb` 时，`deploy_ram.py` 整块 `import` 失败导致 `SonySenserCamera` 等符号被置为 `None`，部署阶段抛 `TypeError: 'NoneType' object is not callable`。改为在 `m2_deploy.py` 中重新注入符号

### 已知问题

- 仅注入 141,096 B 基础版 `.so`，无 LUT 页面
- 注入偶发超时，未定位原因（v1.1 已解决）

---

## 上游基线

本项目基于上游 **v2.2.2-native-tab7**（commit `9a36cae`）。上游自身的历史记录请见 [Kevin2651486613/a7r3-ram-extension-menu](https://github.com/Kevin2651486613/a7r3-ram-extension-menu) 的 releases。
