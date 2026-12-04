package com.a7r3.probe;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;

import java.util.HashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * USB 桥：把 UsbManager 打开的 fd 交给 Python 子进程。
 *
 * 取代 Termux 的 termux-usb：那个方案要先跑 Termux:API 的 RunCommandService，
 * 再由 termux-usb 调 libusb 打开设备。这里直接在应用进程里 openDevice()，
 * 拿到 fd 后清掉 FD_CLOEXEC，让 python 继承。
 */
final class UsbBridge {

    static final int VENDOR_SONY = 0x054C;
    static final int PID_SENSER = 0x0336;   // Service Mode
    static final int PID_MSC = 0x0BFF;      // Mass Storage

    private static final String ACTION_USB_PERM =
            "com.a7r3.probe.USB_PERMISSION";

    private final UsbManager mManager;
    private final Context mContext;

    private UsbDeviceConnection mHeld;
    private ParcelFileDescriptor mDup;
    private CountDownLatch mPermLatch;
    private volatile boolean mPermGranted;

    UsbBridge(Context context) {
        mContext = context.getApplicationContext();
        mManager = (UsbManager) mContext.getSystemService(Context.USB_SERVICE);
    }

    boolean available() {
        return mManager != null;
    }

    /** 找 Sony 相机：优先 Service Mode，其次 Mass Storage。 */
    UsbDevice findCamera() {
        UsbDevice msc = null;
        for (UsbDevice dev : mManager.getDeviceList().values()) {
            if (dev.getVendorId() != VENDOR_SONY) {
                continue;
            }
            int pid = dev.getProductId();
            if (pid == PID_SENSER) {
                return dev;
            }
            if (pid == PID_MSC && msc == null) {
                msc = dev;
            }
        }
        return msc;
    }

    /** 等 Service Mode 设备出现（m1 切换后相机会重新枚举）。 */
    UsbDevice waitForService(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            for (UsbDevice dev : mManager.getDeviceList().values()) {
                if (dev.getVendorId() == VENDOR_SONY && dev.getProductId() == PID_SENSER) {
                    return dev;
                }
            }
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    /** 已授权的设备直接打开；未授权则弹系统授权框并等待。 */
    int open(UsbDevice device, long timeoutMs) {
        if (device == null) {
            return -1;
        }
        if (!mManager.hasPermission(device) && !requestPermission(device, timeoutMs)) {
            return -1;
        }
        close();
        UsbDeviceConnection conn = mManager.openDevice(device);
        if (conn == null) {
            return -1;
        }
        mHeld = conn;
        int fd = conn.getFileDescriptor();
        if (fd < 0) {
            close();
            return -1;
        }
        // 直接接管 UsbManager 打开的那个 fd，不再 dup：libusb_wrap_sys_device
        // 依赖 fd 上的 usbfs 状态（USBDEVFS_GET_CAPABILITIES），dup 出来的副本
        // 在个别机型上会拿到 LIBUSB_ERROR_IO。清掉 FD_CLOEXEC 后子进程可继承。
        try {
            mDup = ParcelFileDescriptor.adoptFd(fd);
            Os.fcntlInt(mDup.getFileDescriptor(), OsConstants.F_SETFD, 0);
            return fd;
        } catch (Throwable t) {
            // 清标志失败也继续：至少先让流程跑起来，错误会在 Python 侧暴露。
            return fd;
        }
    }

    /** 给 PythonRuntime 用的描述符；未打开时为 null。 */
    java.io.FileDescriptor descriptor() {
        return mDup != null ? mDup.getFileDescriptor() : null;
    }

    void close() {
        if (mHeld != null) {
            try {
                mHeld.close();
            } catch (Throwable ignored) {
            }
            mHeld = null;
        }
        // adoptFd 接管的描述符已随 connection 关闭，这里只解除 Java 侧持有，
        // 避免 ParcelFileDescriptor 终结器再 close 一次。
        if (mDup != null) {
            try {
                mDup.detachFd();
            } catch (Throwable ignored) {
            }
            mDup = null;
        }
    }

    private boolean requestPermission(UsbDevice device, long timeoutMs) {
        if (Build.VERSION.SDK_INT < 23) {
            return false;
        }
        mPermLatch = new CountDownLatch(1);
        mPermGranted = false;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (ACTION_USB_PERM.equals(intent.getAction())) {
                    mPermGranted = intent.getBooleanExtra(
                            UsbManager.EXTRA_PERMISSION_GRANTED, false);
                    mPermLatch.countDown();
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_USB_PERM);
        if (Build.VERSION.SDK_INT >= 33) {
            mContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            mContext.registerReceiver(receiver, filter);
        }
        try {
            PendingIntent pi = PendingIntent.getBroadcast(
                    mContext, 0, new Intent(ACTION_USB_PERM),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            mManager.requestPermission(device, pi);
            return mPermLatch.await(timeoutMs, TimeUnit.MILLISECONDS) && mPermGranted;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                mContext.unregisterReceiver(receiver);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 设备是否仍是 Mass Storage（0BFF）。 */
    static boolean isMsc(UsbDevice device) {
        return device != null && device.getProductId() == PID_MSC;
    }

    /** 打印当前可见的 Sony 设备，便于日志排查。 */
    String describe() {
        StringBuilder sb = new StringBuilder();
        HashMap<String, UsbDevice> map = mManager.getDeviceList();
        for (UsbDevice dev : map.values()) {
            if (dev.getVendorId() != VENDOR_SONY) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%04x:%04x", dev.getVendorId(), dev.getProductId()));
        }
        return sb.toString();
    }

    /** 列出设备接口数量，供 m2 选择端点时交叉验证。 */
    static int interfaceCount(UsbDevice device) {
        return device == null ? 0 : device.getInterfaceCount();
    }

    static String className(int cls) {
        switch (cls) {
            case UsbConstants.USB_CLASS_MASS_STORAGE:
                return "msc";
            case UsbConstants.USB_CLASS_STILL_IMAGE:
                return "still-image";
            case UsbConstants.USB_CLASS_VENDOR_SPEC:
                return "vendor";
            default:
                return "class-" + cls;
        }
    }
}
