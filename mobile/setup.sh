#!/data/data/com.termux/files/usr/bin/bash
# A7R3 Toolkit v1.1 (YN404 Mod) - Termux 端部署
# 用法：在 termux 目录里执行  bash setup.sh

export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:$PREFIX/bin/applets
export TMPDIR=$PREFIX/tmp

HERE="$(cd "$(dirname "$0")" && pwd)"

echo "=========================================="
echo "  A7R3 Toolkit v1.1  Termux 部署"
echo "=========================================="
echo "当前目录：$HERE"
echo

if [ ! -f "$HERE/a7r3.tar.gz" ]; then
    echo "[错误] 同目录下找不到 a7r3.tar.gz"
    echo "请先解压整个分享包，再进入 termux 目录执行本脚本。"
    exit 1
fi

echo "[1/4] 安装依赖（需联网，LLVM 体积较大，可能要几分钟）"
pkg install -y python termux-api libusb lld llvm
python3 -c "import usb1" 2>/dev/null || pip install --upgrade libusb1

echo
echo "[2/4] 解压注入仓库到 ~/a7r3"
if [ -d "$HOME/a7r3" ]; then
    BAK="$HOME/a7r3.bak.$(date +%Y%m%d-%H%M%S)"
    echo "  已存在旧版本，备份到 $BAK"
    mv "$HOME/a7r3" "$BAK"
fi
tar xzf "$HERE/a7r3.tar.gz" -C "$HOME"
if [ ! -f "$HOME/a7r3/mobile/termux/inject.py" ]; then
    echo "[错误] 解压失败，文件可能不完整"
    exit 1
fi

echo
echo "[3/4] 生成 APK 按钮调用的入口脚本"
cat > "$HOME/a7r3/oneclick-inject.sh" <<'EOS'
#!/data/data/com.termux/files/usr/bin/bash
export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:$PREFIX/bin/applets
export TMPDIR=$PREFIX/tmp
cd "$HOME/a7r3" || { echo "找不到 $HOME/a7r3"; exit 1; }
echo "=== A7R3 一键注入（纯内存，零 Flash）==="
python3 -u mobile/termux/inject.py "$@"
rc=$?
echo
if [ "$rc" -eq 0 ]; then
    echo "===== 成功 ====="
    echo "拔线后按 MENU，第 7 类「拓展菜单」里翻到第 3 页看 LUT"
    echo "本次是否加载 LUT 看上面 mode 一行；加载过的话退出插件也清不掉，彻底恢复请拔电池"
else
    echo "===== 失败 rc=$rc ====="
    echo "相机仍停在服务模式的话，再点一次按钮即可续跑"
fi
EOS

cat > "$HOME/a7r3/oneclick-quit.sh" <<'EOS'
#!/data/data/com.termux/files/usr/bin/bash
export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:$PREFIX/bin/applets
export TMPDIR=$PREFIX/tmp
cd "$HOME/a7r3" || { echo "找不到 $HOME/a7r3"; exit 1; }
DEV=$(termux-usb -l 2>/dev/null | grep -o '/dev/bus/usb/[0-9]*/[0-9]*' | head -n 1)
if [ -z "$DEV" ]; then
    echo "没找到 USB 设备（相机没插或不在服务模式）"
    exit 1
fi
echo "device: $DEV"
termux-usb -r -e "python3 $HOME/a7r3/mobile/termux/quit.py" "$DEV"
EOS

chmod 700 "$HOME/a7r3/oneclick-inject.sh" "$HOME/a7r3/oneclick-quit.sh"

echo
echo "[4/4] 允许 APK 调用 Termux"
mkdir -p "$HOME/.termux"
touch "$HOME/.termux/termux.properties"
grep -q '^allow-external-apps=true' "$HOME/.termux/termux.properties" 2>/dev/null || \
    echo 'allow-external-apps=true' >> "$HOME/.termux/termux.properties"

echo
echo "[自检] 检查注入所需的汇编器"
python3 "$HOME/a7r3/mobile/termux/selftest.py" || echo "  !! 自检未通过，注入多半会失败，请重装 lld/llvm"

echo
echo "=========================================="
echo "  部署完成"
echo "=========================================="
echo "1. 相机 USB连接 = 大容量存储，用 OTG 接到手机"
echo "2. 打开 A7R3 Probe，进「注入」页，点「一键注入」"
echo "3. 弹授权框点允许，Termux 会自动跑，跑完看结果"
echo
echo "可选开关（在 ~/a7r3 里建空文件）："
echo "  .no_lut   只注入菜单，不加载 LUT 内核模块"
echo "  .diag     打印挂载点与 SCSI 端点自检"
