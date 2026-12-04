#!/usr/bin/env python3
"""A7R3 mobile injector - unload the RAM add-on without power-cycling.

Touches /tmp_bt/addon_quit, which the plugin's worker polls every 200 ms;
it then disables every hook and returns the menu to stock. Nothing is written
to flash and no code page is touched.
"""
import os
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import usb1  # noqa: E402

import m2_deploy as m2  # noqa: E402  (reuse the libusb1 backend, no pyusb)
from pmca.usb.driver.generic import GenericUsbDriver  # noqa: E402
from pmca.usb.sony import SonySenserAuthDevice, SonySenserCamera, SonySenserDevice  # noqa: E402
from ram_loader.terminal_shell import shell_command  # noqa: E402

SENSER_PID = 0x0336


def main(fd):
    ctx = usb1.USBContext(with_device_discovery=False)
    handle = ctx.wrapSysDevice(fd)
    dev = handle.getDevice()
    pid = dev.getProductID()
    print("QUIT pid 0x%04x" % pid)
    if pid != SENSER_PID:
        print("WRONG_DEVICE: 相机不在服务模式，插件本来就没在跑")
        return 9

    try:
        handle.detachKernelDriver(0)
    except Exception as exc:
        print("  detach", exc)
    try:
        if handle.getConfiguration() != 1:
            handle.setConfiguration(1)
    except Exception as exc:
        print("  setcfg", exc)
    try:
        handle.claimInterface(0)
    except Exception as exc:
        print("  claim_err", exc)
        return 1

    endpoints = []
    setting = m2._interface0_setting0(dev, handle)
    if setting is not None:
        for ep in setting.iterEndpoints():
            if (ep.getAttributes() & 3) == 2:
                endpoints.append(m2._Endpoint(ep.getAddress()))
    print("  eps", [e.bEndpointAddress for e in endpoints])

    driver = GenericUsbDriver(m2.LibusbFdBackend(handle, endpoints, dev.getVendorID(), pid))
    device = SonySenserDevice(driver)

    ready = False
    try:
        for _ in range(2):
            try:
                device.readTerminal()
            except Exception:
                pass
            time.sleep(0.05)
        print("  probe", repr(shell_command(device, "echo PING", timeout=4)[:20]))
        ready = True
    except Exception as exc:
        print("  probe_fail", type(exc).__name__)

    if not ready:
        auth = SonySenserAuthDevice(driver)
        try:
            auth.start()
        except Exception as exc:
            print("  start", exc)
        auth.authenticate()
        SonySenserCamera(device).setTerminalEnable(True)
        time.sleep(0.5)

    print("  writing /tmp_bt/addon_quit")
    print(" ", shell_command(device, ": > /tmp_bt/addon_quit; echo QUIT_WRITTEN", timeout=5))
    time.sleep(1.5)
    print(shell_command(
        device,
        "/bin/busybox tail -n 12 /tmp_bt/addon.log 2>/dev/null || echo '(no log)'",
        timeout=8,
    ))
    print("DONE: 插件已停用，菜单已还原。代码段仍驻留内存，重启相机后彻底清除。")
    return 0


if __name__ == "__main__":
    from usbfd import resolve_fd

    _raw = int(sys.argv[1]) if len(sys.argv) > 1 else None
    _fd, _how = resolve_fd(_raw)
    if _how != "inherited":
        print("usbfd: %s" % _how, flush=True)
    _rc = main(_fd)
    try:
        sys.stdout.flush()
        sys.stderr.flush()
    except Exception:
        pass
    os._exit(_rc)