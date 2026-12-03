#!/data/data/com.termux/files/usr/bin/bash
# 由 App「一键注入」触发。默认只注菜单；带 --with-lut 才加载 LUT 内核模块。
export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:$PREFIX/bin/applets
export TMPDIR=$PREFIX/tmp

cd "$HOME/a7r3" 2>/dev/null || { echo "找不到 $HOME/a7r3"; exit 1; }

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
    echo "rc=8 表示内存里已有实例，必须拔电池冷启动"
fi
