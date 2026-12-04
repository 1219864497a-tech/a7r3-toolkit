# Windows 电脑部署指南

> 适用：Windows 10 / 11。这是上游的原始部署方式，功能最完整，适合调试和开发。

---

## 0. 前置条件

| 项目 | 要求 |
|---|---|
| 相机 | Sony α7R III（ILCE-7RM3），**固件 v3.10** |
| 系统 | Windows 10 / 11（64 位） |
| Python | 3.10 或更高，勾选「Add to PATH」 |
| 线材 | 相机原装 USB 线（USB-C → USB-A） |
| 电量 | 相机 40% 以上 |

**⚠ 相机蓝牙必须打开。** `MENU → 设置 → 蓝牙 → 蓝牙功能 → 开`，然后**拔一次电池**冷启动。

原因：Sony 的 BTUtils 只在蓝牙启用时才把 `/tmp_bt` 挂成 tmpfs，注入引擎写文件依赖这个挂载点。蓝牙关着时脚本会自己挂一个，但 `im.elf` 的文件服务句柄对不上，写入必然超时。

---

## 1. 安装 Python 依赖

```powershell
git clone https://github.com/YN-error/a7r3-toolkit.git
cd a7r3-toolkit
pip install -r requirements.txt
```

或者直接双击仓库根目录的 `启动拓展菜单工具.bat`，脚本会自动检查环境。

---

## 2. 安装 libusb 驱动（Zadig）

Windows 默认给相机的驱动不能用，需要换成 libusb。

1. 相机开机，`MENU → 设置 → USB连接 → 大容量存储`
2. USB 线连电脑
3. 下载 [Zadig](https://zadig.akeo.ie/)
4. 打开 Zadig → `Options → List All Devices`
5. 在下拉列表里找到 **Sony Camera**（或 `ILCE-7RM3`，VID:PID 为 `054C:0BFF`）
6. 右侧目标驱动选 **libusb-win32**（或 libusbK）
7. 点 **Replace Driver**，等完成

> 装错了想恢复：设备管理器里找到该设备 → 右键 → 卸载设备 → 勾选「删除驱动程序」→ 重新插拔。

---

## 3. 部署

### 方式 A：一键注入（推荐，只注菜单）

双击根目录的 `一键注入拓展菜单.bat`。

它会自动：切 Service Mode → 认证 → 上传 `.so` → 校验钩子 → 还原驱动。**这条路径不加载 LUT**；要 LUT 请走方式 B。

### 方式 B：命令行

```powershell
# 只注入菜单（默认行为，之后可随时用 quit 退出）
python tools/deploy_ram.py deploy

# 追加 LUT 内核模块与 6 包 60 条风格包（默认上传 prebuilt/lut/ 下全部 6 个）
# 注意：a7r3_fl4.ko 加载后无法机内卸载，只能拔电池清除
python tools/deploy_ram.py deploy --with-lut

# 只想传其中几个包时，把需要的 .bin 放一个目录，指向它：
# python tools/deploy_ram.py deploy --with-lut --lut-pack-dir D:\my-lut

# 查看 LUT 模块状态
python tools/deploy_ram.py lut-stat

# 只读探针，验证内核地址指纹（6/6 匹配后自动 rmmod）
python tools/deploy_ram.py probe-lut
```

---

## 4. 验证

注入完成后拔线，相机按 `MENU`，顶栏最右侧出现第 7 类「拓展菜单」。

第 2 页的「LUT 管理」里应能看到 6 个风格包（前提是这轮用了 `--with-lut`）。

---

## 5. 恢复原厂

| 方式 | 效果 |
|---|---|
| 关闭相机 / 拔电池 | 最彻底，内存清空即恢复 |
| 等待相机休眠 | 同关机 |

**LUT 内核模块 `a7r3_fl4.ko` 的 exit 指针为 0，`rmmod` 不生效**，只能靠断电清除。

---

## 6. 目录说明

```
tools/deploy_ram.py            注入主程序（Service Mode 切换、认证、上传、钩子校验）
tools/build_addon.py           从 C 源码编译 .so
tools/build_lut_kmod.py        编译 LUT 内核模块
tools/ram_loader/              ARM32 ELF 加载器
tools/vendor/pmca/             Sony PMCA 协议实现（来自 ma1co）
prebuilt/                      预编译产物
src/entries/                   拓展菜单入口
src/modules/                   功能模块（LUT、触摸、遮罩、音效等）
src/kmod/                      LUT 内核模块源码
```

---

## 7. 遇到问题

见 **[TROUBLESHOOTING.md](TROUBLESHOOTING.md)**。
