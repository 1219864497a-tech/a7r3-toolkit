package com.a7r3a.injector;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 版本检查：读 GitHub 最新 Release 的 tag，与当前 versionName 比较。
 *
 * 下载与安装都交给系统浏览器 / 文件管理器完成：App 只负责发现新版本，然后把
 * Release 页面地址交出去，不再把 APK 下载到应用私有目录（因此也不需要
 * ContentProvider 与 REQUEST_INSTALL_PACKAGES）。
 */
final class Update {

    static final String REPO_SLUG = "1219864497a-tech/a7r3-toolkit";
    /** 仓库 Releases 列表；有 tag 时再拼 /tag/<tag> 直达该版本。 */
    static final String RELEASES_URL = "https://github.com/" + REPO_SLUG + "/releases";
    private static final String API_LATEST =
            "https://api.github.com/repos/" + REPO_SLUG + "/releases/latest";

    static final class Info {
        String tag = "";

        /** 该版本的 Release 页面（带 APK 资产），浏览器打开即可下载。 */
        String pageUrl() {
            return tag.isEmpty() ? RELEASES_URL : RELEASES_URL + "/tag/" + tag;
        }
    }

    private Update() {
    }

    static String currentVersion(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "0";
        }
    }

    static Info latest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API_LATEST).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "A7R3A-Injector");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > (1 << 20)) {
                    throw new IOException("响应过大");
                }
            }
            JSONObject rel = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
            Info info = new Info();
            info.tag = rel.optString("tag_name", "");
            return info;
        } finally {
            c.disconnect();
        }
    }

    /** 返回 a 与 b 的数值差（按点分段）；a>b 为正。 */
    static int compare(String a, String b) {
        String[] pa = norm(a).split("\\.");
        String[] pb = norm(b).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? parseInt(pa[i]) : 0;
            int vb = i < pb.length ? parseInt(pb[i]) : 0;
            if (va != vb) {
                return va - vb;
            }
        }
        return 0;
    }

    private static String norm(String v) {
        String s = v == null ? "" : v.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int cut = s.length();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (!(Character.isDigit(ch) || ch == '.')) {
                cut = i;
                break;
            }
        }
        return cut <= 0 ? "0" : s.substring(0, cut);
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static boolean isNewer(Info info, String current) {
        return info != null && compare(info.tag, current) > 0;
    }
}
