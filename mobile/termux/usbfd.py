#!/usr/bin/env python3
"""USB 描述符的两种来源，统一成一个 fd。

Termux 版：termux-usb 把 fd 直接继承给子进程，os.fstat(fd) 就能用。

单 APK 版：Java 用 UsbManager.openDevice() 拿 fd，但 Android 的
posix_spawn 默认带 POSIX_SPAWN_CLOEXEC_DEFAULT，除 0/1/2 外的描述符
会在 exec 时被关掉，子进程里那个编号是空的。于是改走
/proc/<父进程 pid>/fd/<编号> 重新 open 一次——同一 uid、同一 SELinux
域，读自己的 fd 表是允许的，open 出来就是指向同一个 usbfs 设备的新描述符。

优先顺序：
  1. 传进来的 fd 若 fstat 成功，直接用（Termux / 未来若真能继承）；
  2. 否则按 A7R3_PARENT_PID + fd 号，从父进程 fd 表重开。
"""
import os

ENV_FD = "A7R3_USB_FD"
ENV_PPID = "A7R3_PARENT_PID"


def _usable(fd):
    try:
        os.fstat(fd)
        return True
    except OSError:
        return False


def resolve_fd(fd=None):
    if fd is None:
        try:
            fd = int(os.environ.get(ENV_FD, "-1"))
        except ValueError:
            fd = -1
    if fd is None or fd < 0:
        raise RuntimeError("没有可用的 USB 描述符（%s 未设置）" % ENV_FD)

    if _usable(fd):
        return fd, "inherited"

    ppid = os.environ.get(ENV_PPID)
    if not ppid:
        return fd, "missing"
    path = "/proc/%s/fd/%d" % (ppid, fd)
    try:
        new_fd = os.open(path, os.O_RDWR)
    except OSError as exc:
        raise RuntimeError("无法从 %s 重开描述符: %s" % (path, exc))
    return new_fd, "proc"


def describe(fd):
    """给日志用：返回 (fd, 来源) 的可读描述。"""
    try:
        link = os.readlink("/proc/self/fd/%d" % fd)
    except OSError:
        link = "?"
    return "fd=%d -> %s" % (fd, link)
