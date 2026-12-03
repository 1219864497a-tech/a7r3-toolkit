# 安卓部署指南（免 root）

> 适用：安卓 8.0 及以上、支持 OTG 的手机。全流程不需要 root。

---

## 0. 前置条件

| 项目 | 要求 |
|---|---|
| 相机 | Sony α7R III（ILCE-7RM3），**固件 v3.10** |
| 手机 | 安卓 8.0+，支持 OTG |
| 线材 | OTG 转接线（手机口 → 相机 USB-C） |
| 网络 | 手机能上网，Termux 需下载约 100 MB 依赖 |
| 电量 | 相机 40% 以上，手机 50% 以上 |

**⚠ 相机蓝牙必须打开。** `MENU → 设置 → 蓝牙 → 蓝牙功能 → 开`，然后**拔一次电池**冷启动。

原因：Sony 的 BTUtils 只在蓝牙启用时才把 `/tmp_bt` 挂成 tmpfs，注入引擎写文件依赖这个挂载点。蓝牙关着时脚本会自己挂一个，但 `im.elf` 的文件服务句柄对不上，写入必然超时。

---

## 0.5 先选注入模式

App 的「注入」页有一个 **启用 LUT** 勾选项，默认不勾。

| 模式 | 行为 | 清除方式 |
|---|---|---|
| 只注菜单（默认） | 只加载 `demo_native_tab7_ram.so` | App「退出插件」即可还原 |
| 菜单 + LUT | 追加 `a7r3_fl4.ko` 与 18 组风格包 | **只能拔电池** |

LUT 内核模块的 `exit` 指针为 0，`rmmod` 不生效，这一部分没有机内退出的办法。建议先只注菜单跑通，确认相机与流程都没问题，再考虑开 LUT。

---

## 1. 安装三个 APK

从 [Releases](../../releases) 下载发行包，`apk/` 目录里有三个文件，全部安装：

| 文件 | 作用 |
|---|---|
| `Termux_0.118.3_arm64.apk` | 终端环境，真正跑注入程序的地方 |
| `Termux_API_0.53.0.apk` | 让 Termux 能拿到 USB 设备 |
| `A7R3Probe-v1.1.apk` | 主界面，一键注入按钮在这里 |

> 手机上如果已有其他来源的 Termux（应用商店版、F-Droid 版），**先全部卸载**再装包内的，签名不同会冲突。

---

## 2. Termux 部署（只做一次）

1. 把 `A7R3-Toolkit-v1.1` 整个文件夹解压到手机 **Download** 目录
2. 打开 **Termux**，等初始化结束（看到 `~ $` 提示符）
3. 授权存储访问：

```bash
termux-setup-storage
```

弹窗点「允许」。

4. 进入脚本目录并执行：

```bash
cd ~/storage/downloads/A7R3-Toolkit-v1.1/termux
bash setup.sh
```

脚本会自动：装依赖（python / termux-api / libusb / lld / llvm）→ 解压引擎到 `~/a7r3` → 生成按钮入口脚本 → 写 `allow-external-apps` → 跑自检。

**依赖里有 LLVM，一百多兆，网络慢可能要 5–10 分钟，中途别 Ctrl+C。**

看到 `部署完成` 且自检打印 `ALL_OK` 就是好了。

---

## 3. 注入

1. 相机开机：`MENU → 设置（黄箱子）→ USB连接 → 大容量存储`

   > 这一步最容易错。停在「自动」或「MTP」的话，手机看不到相机。

2. 用 OTG 线接手机
3. 手机弹 **USB 授权框**，点「允许」。**可能弹两次**（切服务模式时会再弹一次），都点允许
4. 打开 **A7R3 Probe** → 「注入」页 → **「一键注入」**
5. 首次会问「Termux 运行命令」权限，点允许（只问一次）
6. 等 Termux 跑完，看到 `DEPLOY_RC 0` 即成功

全程约 30 秒。

### 成功时的日志长这样

```
STG1 pid 0x0336
STG2 eps [129, 2, 131, 4]
STG5 TERMINAL_READY
STG6 so 332228 lut_ko 17284 lut_bin 38832
[+] insmod /tmp_bt/a7r3_fl4.ko 成功 (17284 bytes)
[   85.362786] a7r3_fl4: installed 4-pipeline hooks (orig_write=601beb94)
[+] 已上传 /tmp_bt/a7r3_looks.bin (38832 bytes)
[+] dlopen(/tmp_bt/addon_ram.so) -> handle=0x...
SDK_LUT_LOADED=0x126715ff
SDK_LUT_READY=0x10012
SDK_TAB7_INSTALLED=0x1
DEPLOY_RC 0
```

`SDK_LUT_READY=0x10012` 末位 `0x12` = 18 组风格全部加载。

7. **拔线**，相机按 `MENU`，顶栏最右侧就是第 7 类「拓展菜单」

---

## 4. LUT 界面

第 7 类菜单**翻到第 3 页**：

- 自定义 LUT 风格（关闭 + 18 组）
- LUT 强度（10%–100%）
- LUT 对比度（-6 ~ +6）
- LUT 饱和度（-6 ~ +6）
- LUT 褪色（0–9）
- 刷新SD卡LUT包

想换风格包：

- 往 `~/a7r3/looks.bin` 放一个 `ZVLOOK01` 格式的 `.bin`，会覆盖默认包
- 或者把包放到相机卡根目录 `/LUT/` 或 `/ZVC/`，在菜单第 3 页点「刷新SD卡LUT包」热加载

---

## 5. 日常使用

部署只做一次。之后每次：

1. 相机 USB 设为大容量存储，OTG 接手机，两次授权都点允许
2. A7R3 Probe → 注入 → 一键注入
3. 等 `DEPLOY_RC 0`，拔线使用

相机没关机的话，直接再点一次即可续跑，不用重设 USB 模式。

---

## 6. 恢复原厂

| 方式 | 效果 |
|---|---|
| Probe 注入页点「退出插件」 | 卸载菜单主体，约 3 秒 |
| 关机 / 拔电池 | 最彻底，LUT 钩子也清掉 |
| 等待相机休眠断电 | 同关机 |

**为什么「退出插件」不够彻底**：`a7r3_fl4.ko` 的 exit 指针是 0，`rmmod` 不生效，LUT 那部分钩子会留在相机内存里，只能靠断电清理。

全程没有写 Flash，**不存在「刷坏」「残留」这回事**。

---

## 7. 命令行用法

不开 APK 也能直接跑：

```bash
cd ~/a7r3
python3 mobile/termux/inject.py
```

退出插件：

```bash
bash ~/a7r3/oneclick-quit.sh
```

两个可选开关，在 `~/a7r3` 里建空文件即可：

```bash
touch ~/a7r3/.no_lut   # 只注入菜单，不加载 LUT 内核模块
touch ~/a7r3/.diag     # 打印挂载点与 SCSI 端点自检
```

---

## 8. 遇到问题

见 **[TROUBLESHOOTING.md](TROUBLESHOOTING.md)**。
