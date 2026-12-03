#!/data/data/com.termux/files/usr/bin/bash
# 由 App「退出插件」触发。
# 只会还原菜单主体（GOT / vptr）与随附的音效、残影守卫。
# LUT 内核模块 a7r3_fl4.ko 的 exit 指针为 0，rmmod 无效，那部分要拔电池才能清。
export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:$PREFIX/bin/applets
export TMPDIR=$PREFIX/tmp

cd "$HOME/a7r3" 2>/dev/null || { echo "找不到 $HOME/a7r3"; exit 1; }

DEV=$(termux-usb -l 2>/dev/null | grep -o '/dev/bus/usb/[0-9]*/[0-9]*' | head -n 1)
if [ -z "$DEV" ]; then
    echo "没找到 USB 设备（相机没插或不在服务模式）"
    exit 1
fi
echo "device: $DEV"
termux-usb -r -e "python3 $HOME/a7r3/mobile/termux/quit.py" "$DEV"
echo
echo "菜单主体已卸下。若之前加载过 LUT，钩子仍在内存里，拔电池才彻底恢复。"
