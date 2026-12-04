# 排错

按症状查。安卓与 Windows 通用的问题放在前面，平台特有的在后面。

> **版本差异**：v1.2.0 起手机端是单 APK、内置运行时，不再经过 Termux。下面标「仅 v1.1 及更早」的段落只对旧版适用。

---

## 先确认相机 USB 状态

相机在不同状态下 PID 不同，看到哪个就知道卡在哪：

| PID | 状态 | 说明 |
|---|---|---|
| `054C:0BFF` | 大容量存储（MSC） | ✅ 正确的起始状态 |
| `054C:0336` | Service Mode | 注入中/注入后的状态，正常 |
| `054C:0994` | 充电模式 | ❌ 只有 HID 接口，无法认证 |
| `054C:096F` | 其他 | ❌ 通常是 USB 模式设成了「自动」 |

**必须从 `0BFF` 开始。** 相机 `MENU → 设置 → USB连接 → 大容量存储`。

---

## 注入卡住 / 超时

### 症状

```
DIAG_SCSI_EP0 FAIL GenericUsbException LIBUSB_ERROR_TIMEOUT [-7]
```
或进度停在 `STG6` 之后没有下文。

### 原因与处理

**九成是相机蓝牙没开。**

Sony 的 BTUtils 只在蓝牙启用时才把 `/tmp_bt` 挂成 tmpfs（`size=1024k`，带 `rw,sync,dirsync,noatime`）。蓝牙关着时脚本会自己 `mount -t tmpfs -o size=16M`，但这个挂载点是在 `im.elf` 启动之后出现的，文件服务句柄指向的是原本那个位置，`writeFile` 必然超时——而 shell 通过 VFS 写同一路径一切正常，所以现象很迷惑。

**处理**：

1. `MENU → 设置 → 蓝牙 → 蓝牙功能 → 开`
2. **拔电池**冷启动（当前那个 16 M 挂载不重启清不掉）
3. USB 设为大容量存储，重新接上

判断依据：`/proc/mounts` 里 `/tmp_bt` 是 `size=1024k` = 相机自己挂的，正常；`size=16384k` = 脚本挂的，会超时。

### 其他可能

- 相机电量低于 40%，注入中途掉回充电模式
- USB 线接触不良，换线
- 手机 OTG 供电不足，换带供电的 OTG 集线器

---

## `SDK_TAB7_BAD_ROOT` / 一堆 `*_MISMATCH`

相机内存里还留着上一次注入的实例，重复注入了。

**处理**：拔电池冷启动，跑一次干净的。不要在不重启的情况下连着注两次。

---

## 第 7 类第 2 页「LUT 管理」里没有风格包

1. 检查日志里有没有 `[+] insmod /tmp_bt/a7r3_fl4.ko 成功`
2. 看 `SDK_LUT_PACKS`：应为 `0x6`；是 `0x0` 说明一个包都没传上去
3. 看 `SDK_LUT_READY`：`0x1000a` = 默认 Sony 10 条，`0x10005` = Lumix 5 条，`0x10000` = 当前包没加载
4. 日志里应能看到 6 行 `[+] 已上传 /tmp_bt/a7r3_looks_*.bin`
5. 全为 0 时，确认 `prebuilt/lut/` 下 6 个 `.bin` 都在，且每个文件头都是 `ZVLOOK01`

---

## 安卓端

### 首次启动白屏 / 没反应（v1.2 起）

首次启动要解压约 50 MB 运行时，3–5 秒内界面可能不响应。

超过 30 秒还没出来：设置 → 应用 → CinePivot → 存储 → 清除数据，再打开一次。

### 提示 `no USB device`

相机 USB 模式不对，或者线没插好。确认是**大容量存储**，不是「自动」或「MTP」。

### `termux-usb -l` 返回空数组（仅 v1.1 及更早）

Termux:API 被系统限制后台了。

**处理**：设置 → 应用 → Termux:API → 省电策略改为「无限制」+ 允许自启动。小米/红米必做。

也可以用 adb 一次性修：

```bash
adb shell cmd deviceidle whitelist +com.termux.api
adb shell appops set com.termux.api RUN_ANY_IN_BACKGROUND allow
adb shell appops set com.termux.api START_FOREGROUND allow
```

### 点「一键注入」后 Termux 没反应（仅 v1.1 及更早）

检查 `~/.termux/termux.properties` 里有没有 `allow-external-apps=true`。没有就重跑一次 `bash setup.sh`。

### 提示 `TypeError: 'NoneType' object is not callable`（仅 v1.1 及更早）

引擎版本不对（缺 pyusb 兼容补丁）。删掉 `~/a7r3` 重新跑 `setup.sh`。

### 提示签名冲突 / 应用未安装（仅 v1.1 及更早）

手机上已有别的来源的 Termux（应用商店版、F-Droid 版）。**先卸载所有 Termux 和 Termux:API**，再装包内的。

### 退出插件失败

相机不在连接状态，或菜单主体已经不在内存里（重启过）。重新注入后再按「退出插件」。

> v1.1 及更早还要确认 `~/a7r3/mobile/termux/quit.py` 存在。

---

## Windows 端

### Zadig 里找不到设备

- 相机没设成大容量存储
- 线是充电线（无数据）
- 先在设备管理器里确认能看到 `ILCE-7RM3`

### `ModuleNotFoundError: No module named 'usb'`

```powershell
pip install -r requirements.txt
```

### 注入后相机黑屏 / 按键无响应

拔电池，等 10 秒，装回。检查固件版本是否 v3.10。如果反复出现，停止使用。

---

## 通用

### 注入成功但菜单没变化

拔线重插再看；确认相机没有自动休眠；确认看的是**顶栏最右侧**。

### 卡在服务模式（`054C:0336`）

再点一次「一键注入」走快速路径续跑，或直接关机重开。

### 能用 A7M3 / A7R4 吗

不行。有型号校验，非 A7R3 直接拒绝，不写入任何东西。

---

## 还解决不了

提 Issue 时请附上：

- 相机固件版本（`MENU → 设置 → 版本`）
- 完整日志：手机 App 注入页的日志区，或 Windows 控制台输出
- 相机 PID：安卓 `dumpsys usb | grep product_id`，Windows 设备管理器
- 复现步骤
