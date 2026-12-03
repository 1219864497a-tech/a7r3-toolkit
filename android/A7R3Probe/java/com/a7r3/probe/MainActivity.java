package com.a7r3.probe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.UriPermission;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * v3: adds the Sony senser handshake that moves the camera from
 * mass-storage mode (PID 0x0BFF) into Service Mode (PID 0x0336).
 *
 * The handshake is three challenge/response rounds plus a final status packet.
 * In MSC mode only the first 4 bytes of each challenge are hashed, so no key
 * tables are needed yet - those come into play only when authenticating again
 * on the 0x0336 device.
 *
 * Sony's senser ships a buggy SHA-1: the padding writes (len & 0x1f) * 8 as the
 * bit length instead of len * 8. sha1Faulty() reproduces that exactly.
 */
public class MainActivity extends Activity {

    private static final String TAG = "A7R3PROBE";
    private static final int REQ_TERMUX_PERM = 2001;
    private static final String TERMUX_PERM = "com.termux.permission.RUN_COMMAND";
    private static final int REQ_PICK_CAMERA = 1001;
    private static final String PREFS = "a7r3_probe";
    private static final String KEY_TREE = "camera_tree";
    private static final int PAGE_MAIN = 0;
    private static final int PAGE_INJECT = 1;
    private static final int PAGE_PHOTO = 2;

    private static final int C_BG = 0xFFF2F2F7;
    private static final int C_BLUE = 0xFF007AFF;
    private static final int C_TEXT = 0xFF1C1C1E;
    private static final int C_MUTED = 0xFF8E8E93;
    private static final int C_GREEN = 0xFF34C759;
    private static final int C_LOG = 0xFF3A3A3C;
    private static final int C_CARD = 0xFFFFFFFF;
    private static final int C_SEPARATOR = 0xFFE5E5EA;

    private static final int[] TILE_COLORS = {
            0xFF007AFF, 0xFF5856D6, 0xFF34C759, 0xFFFF9500, 0xFFAF52DE
    };

    private TextView mLog;
    private TextView mStatus;
    private ScrollView mLogScroll;
    private TextView mInjectStatus;
    private TextView mPhotoLog;
    private ScrollView mPhotoLogScroll;
    private TextView mPhotoStatus;
    private View mPhotoDot;
    private TextView mPhotoCount;
    private TextView mExportAll;
    private GridView mPhotoGrid;
    private View mPhotoEmpty;
    private View mMainPage;
    private View mInjectPage;
    private View mPhotoPage;
    private int mPage = PAGE_MAIN;
    private PhotoAdapter mPhotoAdapter;
    private final List<PhotoEntry> mPhotos = new ArrayList<>();
    private LruCache<String, Bitmap> mThumbCache;
    private ExecutorService mThumbExecutor;
    private float mD;

    private Uri mSavedTree;
    private StorageVolume mUsbVolume;
    private boolean mPromptedForVolume;
    private String mPendingScript;
    private String mPendingLabel;
    private String mPendingDesc;
    private String[] mPendingArgs = new String[]{};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mD = getResources().getDisplayMetrics().density;
        String savedTree = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_TREE, null);
        if (savedTree != null) {
            mSavedTree = Uri.parse(savedTree);
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        int visibility = 0;
        if (Build.VERSION.SDK_INT >= 23) {
            getWindow().setStatusBarColor(C_BG);
            visibility |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        } else {
            getWindow().setStatusBarColor(0xFF1C1C1E);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            getWindow().setNavigationBarColor(C_BG);
            visibility |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            getWindow().setNavigationBarColor(0xFF1C1C1E);
        }
        getWindow().getDecorView().setSystemUiVisibility(visibility);

        mThumbCache = new LruCache<String, Bitmap>(
                (int) (Runtime.getRuntime().maxMemory() / 8)) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        mThumbExecutor = Executors.newFixedThreadPool(2);

        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(C_BG);
        mMainPage = buildMainPage();
        mInjectPage = buildInjectPage();
        mPhotoPage = buildPhotoPage();
        host.addView(mMainPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host.addView(mInjectPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host.addView(mPhotoPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(host);
        showPage(PAGE_MAIN);
        applyIntentExtras(getIntent());

        setStatus("SCANNING", C_MUTED, 0xFFEFEFF4, 0);

        setStatus("READY", C_GREEN, 0xFFE9F9EE, 0);
        log("ready. 相机用 Mass Storage(0BFF) 接上，点「一键注入」，注入交给 Termux 执行。");
    }

    private View buildMainPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(C_BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, dp(24));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(28), dp(20), dp(6));

        TextView title = new TextView(this);
        title.setText("A7R3 Probe");
        title.setTextColor(C_TEXT);
        title.setTextSize(34);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setIncludeFontPadding(false);
        title.setLetterSpacing(-0.01f);
        header.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Sony A7R3 Toolkit  ·  v1.1");
        subtitle.setTextColor(C_MUTED);
        subtitle.setTextSize(13);
        subtitle.setIncludeFontPadding(false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(5);
        header.addView(subtitle, subLp);

        mStatus = statusPill();
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(12);
        header.addView(mStatus, statusLp);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(10), dp(16), dp(8));
        body.addView(sectionLabel("模块"));

        addModuleCard(body, "IN", C_BLUE, "注入",
                "一键纯内存注入，由 Termux 执行", PAGE_INJECT);
        View gap = new View(this);
        body.addView(gap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(12)));
        addModuleCard(body, "↓", C_GREEN, "照片",
                "浏览相机 JPEG，预览并单张保存", PAGE_PHOTO);

        View footGap = new View(this);
        body.addView(footGap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(26)));

        TextView footer = new TextView(this);
        footer.setText("YN404 Mod  ·  纯内存注入  ·  不写 Flash");
        footer.setTextColor(0xFFAEAEB2);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        body.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void addModuleCard(LinearLayout parent, String badgeText, int color,
                               String title, String subtitle, int page) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(84));
        card.setPadding(dp(16), dp(14), dp(14), dp(14));
        card.setBackground(ripple(0x14000000, rounded(C_CARD, 20, 0, 0)));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> showPage(page));

        TextView badge = new TextView(this);
        badge.setText(badgeText);
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(15);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(color, 12, 0, 0));
        card.addView(badge, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = dp(14);
        card.addView(text, textLp);

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(C_TEXT);
        name.setTextSize(19);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        name.setIncludeFontPadding(false);
        text.addView(name);

        TextView desc = new TextView(this);
        desc.setText(subtitle);
        desc.setTextColor(C_MUTED);
        desc.setTextSize(12.5f);
        desc.setIncludeFontPadding(false);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(3);
        text.addView(desc, descLp);

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextColor(0xFFC7C7CC);
        arrow.setTextSize(22);
        arrow.setPadding(dp(8), 0, 0, 0);
        card.addView(arrow);

        parent.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View buildInjectPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(C_BG);
        page.addView(buildInjectHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(4), dp(16), dp(12));

        body.addView(sectionLabel("纯内存注入"));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded(C_CARD, 18, 0, 0));

        TextView cardTitle = new TextView(this);
        cardTitle.setText("一键注入扩展菜单");
        cardTitle.setTextColor(C_TEXT);
        cardTitle.setTextSize(18);
        cardTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(cardTitle);

        TextView cardSub = new TextView(this);
        cardSub.setText("由手机里的 Termux 完成：切换 USB 模式 → 0336 认证 → 上传并 dlopen。"
                + "全程只写内存，不改固件，断电即恢复原厂。\n\n"
                + "点按钮会切到 Termux 窗口显示进度；首次使用需授予「Termux 运行命令」权限。");
        cardSub.setTextColor(C_MUTED);
        cardSub.setTextSize(13);
        cardSub.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        card.addView(cardSub, subLp);

        CheckBox lutBox = new CheckBox(this);
        lutBox.setText("启用 LUT（加载内核模块）");
        lutBox.setTextColor(C_TEXT);
        lutBox.setTextSize(14);
        lutBox.setChecked(false);
        LinearLayout.LayoutParams lutLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lutLp.topMargin = dp(12);
        card.addView(lutBox, lutLp);

        TextView lutHint = new TextView(this);
        lutHint.setText("默认只注菜单，随时可用「退出插件」还原。勾选后追加 insmod a7r3_fl4.ko"
                + " 与 18 组风格包——该模块无法机内卸载，只能拔电池清除。");
        lutHint.setTextColor(0xFFB25000);
        lutHint.setTextSize(12);
        lutHint.setLineSpacing(0, 1.2f);
        card.addView(lutHint);

        TextView go = new TextView(this);
        go.setText("一键注入");
        go.setTextColor(0xFFFFFFFF);
        go.setTextSize(17);
        go.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(12), dp(14), dp(12), dp(14));
        go.setBackground(rounded(C_BLUE, 14, 0, 0));
        go.setClickable(true);
        go.setFocusable(true);
        go.setOnClickListener(v -> sendTermux("oneclick-inject.sh", "A7R3 注入",
                lutBox.isChecked()
                        ? "纯内存注入 + LUT（需拔电池清除）"
                        : "纯内存注入拓展菜单，不写 Flash",
                lutBox.isChecked() ? new String[]{"--with-lut"} : new String[]{}));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(16);
        card.addView(go, btnLp);

        TextView quit = new TextView(this);
        quit.setText("退出插件");
        quit.setTextColor(C_TEXT);
        quit.setTextSize(16);
        quit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        quit.setGravity(Gravity.CENTER);
        quit.setPadding(dp(12), dp(13), dp(12), dp(13));
        quit.setBackground(rounded(0xFFEFEFF4, 14, 0, 0));
        quit.setClickable(true);
        quit.setFocusable(true);
        quit.setOnClickListener(v -> sendTermux("oneclick-quit.sh", "A7R3 退出",
                "卸载内存插件，恢复原厂菜单"));
        LinearLayout.LayoutParams quitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quitLp.topMargin = dp(10);
        card.addView(quit, quitLp);

        body.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout logPanel = buildLogPanel(false);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        logLp.topMargin = dp(18);
        body.addView(logPanel, logLp);

        page.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }
    private LinearLayout buildInjectHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(14), dp(18), dp(16), dp(4));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = backButton();
        top.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));

        TextView title = new TextView(this);
        title.setText("注入");
        title.setTextColor(C_TEXT);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(2);
        top.addView(title, titleLp);

        mInjectStatus = statusPill();
        top.addView(mInjectStatus);
        header.addView(top);

        TextView sub = new TextView(this);
        sub.setText("纯内存注入 · 由 Termux 执行，无需电脑");
        sub.setTextColor(C_MUTED);
        sub.setTextSize(12);
        sub.setPadding(dp(44), dp(1), 0, 0);
        header.addView(sub);
        return header;
    }

    private View buildPhotoPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(C_BG);
        page.addView(buildPhotoHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(2), dp(16), dp(10));

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        statusCard.setBackground(rounded(C_CARD, 14, 0, 0));

        mPhotoDot = new View(this);
        mPhotoDot.setBackground(oval(0xFFC7C7CC));
        statusCard.addView(mPhotoDot, new LinearLayout.LayoutParams(dp(7), dp(7)));

        mPhotoStatus = new TextView(this);
        mPhotoStatus.setText("等待连接相机");
        mPhotoStatus.setTextColor(C_MUTED);
        mPhotoStatus.setTextSize(12.5f);
        mPhotoStatus.setIncludeFontPadding(false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statusLp.leftMargin = dp(8);
        statusCard.addView(mPhotoStatus, statusLp);
        body.addView(statusCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(rounded(C_CARD, 18, 0, 0));
        group.setClipToOutline(true);
        LinearLayout.LayoutParams groupLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        groupLp.topMargin = dp(12);
        body.addView(group, groupLp);

        addTileAction(group, "↓", C_GREEN, false,
                "从相机导入照片", "自动检测 USB，读取 DCIM 中的 JPEG",
                this::pickCameraFolder);
        addTileAction(group, "↻", 0xFF8E8E93, true,
                "重新选择目录", "相机或存储卡换了时用",
                this::resetCameraFolder);

        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.HORIZONTAL);
        section.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sectionLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sectionLp.topMargin = dp(16);
        body.addView(section, sectionLp);
        section.addView(sectionLabel("相机照片"));
        View sectionSpacer = new View(this);
        section.addView(sectionSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        mPhotoCount = new TextView(this);
        mPhotoCount.setText("0 张");
        mPhotoCount.setTextColor(C_MUTED);
        mPhotoCount.setTextSize(12);
        section.addView(mPhotoCount);

        FrameLayout photoBox = new FrameLayout(this);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        boxLp.topMargin = dp(4);
        body.addView(photoBox, boxLp);

        mPhotoGrid = new GridView(this);
        mPhotoGrid.setNumColumns(3);
        mPhotoGrid.setHorizontalSpacing(dp(6));
        mPhotoGrid.setVerticalSpacing(dp(6));
        mPhotoGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        mPhotoGrid.setPadding(dp(2), dp(2), dp(2), dp(2));
        mPhotoGrid.setClipToPadding(false);
        mPhotoGrid.setVisibility(View.GONE);
        mPhotoAdapter = new PhotoAdapter();
        mPhotoGrid.setAdapter(mPhotoAdapter);
        mPhotoGrid.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < mPhotos.size()) {
                showPhotoPreview(mPhotos.get(position));
            }
        });
        photoBox.addView(mPhotoGrid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        TextView emptyTitle = new TextView(this);
        emptyTitle.setText("还没有照片");
        emptyTitle.setTextColor(0xFF6D6D72);
        emptyTitle.setTextSize(15);
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle);
        TextView emptySub = new TextView(this);
        emptySub.setText("连接相机后点上方「从相机导入照片」");
        emptySub.setTextColor(C_MUTED);
        emptySub.setTextSize(12);
        emptySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams emptySubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptySubLp.topMargin = dp(4);
        empty.addView(emptySub, emptySubLp);
        mPhotoEmpty = empty;
        photoBox.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView hint = new TextView(this);
        hint.setText("点按照片可预览，并保存单张到相册");
        hint.setTextColor(0xFFAEAEB2);
        hint.setTextSize(11);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(2);
        body.addView(hint, hintLp);

        LinearLayout photoLog = buildLogPanel(true);
        LinearLayout.LayoutParams plogLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(126));
        plogLp.topMargin = dp(8);
        body.addView(photoLog, plogLp);

        page.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }

    private LinearLayout buildPhotoHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(14), dp(18), dp(16), dp(4));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = backButton();
        top.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));

        TextView title = new TextView(this);
        title.setText("照片");
        title.setTextColor(C_TEXT);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(2);
        top.addView(title, titleLp);

        mExportAll = new TextView(this);
        mExportAll.setText("全部导出");
        mExportAll.setTextColor(0xFFC7C7CC);
        mExportAll.setTextSize(13);
        mExportAll.setGravity(Gravity.CENTER);
        mExportAll.setPadding(dp(10), dp(6), dp(10), dp(6));
        mExportAll.setBackground(ripple(0x14007AFF, rounded(0x00000000, 10, 0, 0)));
        mExportAll.setEnabled(false);
        mExportAll.setOnClickListener(v -> {
            if (!mPhotos.isEmpty()) {
                exportPhotos(new ArrayList<>(mPhotos));
            }
        });
        top.addView(mExportAll);
        header.addView(top);

        TextView sub = new TextView(this);
        sub.setText("相机照片预览与单张保存");
        sub.setTextColor(C_MUTED);
        sub.setTextSize(12);
        sub.setPadding(dp(44), dp(1), 0, 0);
        header.addView(sub);
        return header;
    }

    private TextView backButton() {
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(C_BLUE);
        back.setTextSize(34);
        back.setIncludeFontPadding(false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(ripple(0x14007AFF, rounded(0x00000000, 20, 0, 0)));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> showPage(PAGE_MAIN));
        return back;
    }

    private TextView statusPill() {
        TextView pill = new TextView(this);
        pill.setTextSize(12);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), dp(6), dp(12), dp(6));
        pill.setText("SCANNING");
        pill.setTextColor(C_MUTED);
        pill.setBackground(rounded(0xFFEFEFF4, 20, 0, 0));
        return pill;
    }

    private LinearLayout buildLogPanel(boolean photo) {
        LinearLayout logPanel = new LinearLayout(this);
        logPanel.setOrientation(LinearLayout.VERTICAL);
        logPanel.setBackground(rounded(C_CARD, 18, 0, 0));
        logPanel.setClipToOutline(true);

        LinearLayout logHeader = new LinearLayout(this);
        logHeader.setOrientation(LinearLayout.HORIZONTAL);
        logHeader.setGravity(Gravity.CENTER_VERTICAL);
        logHeader.setPadding(dp(14), dp(10), dp(8), dp(10));

        View liveDot = new View(this);
        liveDot.setBackground(oval(C_GREEN));
        logHeader.addView(liveDot, new LinearLayout.LayoutParams(dp(6), dp(6)));

        TextView logTitle = new TextView(this);
        logTitle.setText("运行日志");
        logTitle.setTextColor(0xFF6D6D72);
        logTitle.setTextSize(12);
        LinearLayout.LayoutParams logTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        logTitleLp.leftMargin = dp(7);
        logHeader.addView(logTitle, logTitleLp);

        View headerSpacer = new View(this);
        logHeader.addView(headerSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(C_BLUE);
        clear.setTextSize(12);
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(dp(10), dp(5), dp(10), dp(5));
        clear.setBackground(ripple(0x14007AFF, rounded(0x00000000, 10, 0, 0)));
        clear.setOnClickListener(v -> {
            if (mLog != null) {
                mLog.setText("");
            }
            if (mPhotoLog != null) {
                mPhotoLog.setText("");
            }
        });
        logHeader.addView(clear);

        logPanel.addView(logHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(C_SEPARATOR);
        logPanel.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setPadding(dp(12), dp(8), dp(12), dp(10));

        TextView log = new TextView(this);
        log.setTextColor(C_LOG);
        log.setTextSize(10);
        log.setTypeface(Typeface.MONOSPACE);
        log.setLineSpacing(dp(2), 1f);
        log.setTextIsSelectable(true);
        scroll.addView(log, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        logPanel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (photo) {
            mPhotoLog = log;
            mPhotoLogScroll = scroll;
        } else {
            mLog = log;
            mLogScroll = scroll;
        }
        return logPanel;
    }

    private void showPage(int page) {
        mPage = page;
        if (mMainPage != null) {
            mMainPage.setVisibility(page == PAGE_MAIN ? View.VISIBLE : View.GONE);
        }
        if (mInjectPage != null) {
            mInjectPage.setVisibility(page == PAGE_INJECT ? View.VISIBLE : View.GONE);
        }
        if (mPhotoPage != null) {
            mPhotoPage.setVisibility(page == PAGE_PHOTO ? View.VISIBLE : View.GONE);
        }
        if (page == PAGE_PHOTO) {
            maybePromptForUsb();
        }
    }

    @Override
    public void onBackPressed() {
        if (mPage != PAGE_MAIN) {
            showPage(PAGE_MAIN);
        } else {
            super.onBackPressed();
        }
    }

    private void resetCameraFolder() {
        mSavedTree = null;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_TREE).apply();
        mPromptedForVolume = false;
        pickCameraFolder();
    }

    private TextView sectionLabel(String cn) {
        TextView label = new TextView(this);
        label.setText(cn);
        label.setTextColor(0xFF6D6D72);
        label.setTextSize(13);
        label.setPadding(dp(4), 0, 0, dp(8));
        return label;
    }

    private void addAction(LinearLayout parent, int number, String title,
                           String subtitle, Runnable action) {
        addTileAction(parent, String.valueOf(number),
                TILE_COLORS[(number - 1) % TILE_COLORS.length], number > 1,
                title, subtitle, action);
    }

    private void addTileAction(LinearLayout parent, String badgeText, int tileColor,
                               boolean separator, String title, String subtitle,
                               Runnable action) {
        if (separator) {
            View line = new View(this);
            line.setBackgroundColor(C_SEPARATOR);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f)));
            lineLp.leftMargin = dp(58);
            parent.addView(line, lineLp);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(62));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setBackground(ripple(0x14000000, rounded(0x00000000, 0, 0, 0)));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());

        TextView badge = new TextView(this);
        badge.setText(badgeText);
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(15);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(tileColor, 8, 0, 0));
        row.addView(badge, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = dp(12);
        row.addView(textBox, textLp);

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(C_TEXT);
        name.setTextSize(16);
        name.setIncludeFontPadding(false);
        textBox.addView(name);

        TextView desc = new TextView(this);
        desc.setText(subtitle);
        desc.setTextColor(C_MUTED);
        desc.setTextSize(12);
        desc.setIncludeFontPadding(false);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(2);
        textBox.addView(desc, descLp);

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextColor(0xFFC7C7CC);
        arrow.setTextSize(18);
        arrow.setPadding(dp(8), 0, 0, 0);
        row.addView(arrow);

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private class PhotoAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mPhotos.size();
        }

        @Override
        public Object getItem(int position) {
            return mPhotos.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout cell;
            Holder holder;
            if (convertView == null) {
                cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setPadding(dp(2), dp(2), dp(2), dp(4));

                ImageView image = new ImageView(MainActivity.this);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setClipToOutline(true);
                image.setBackground(rounded(0xFFE5E5EA, 10, 0, 0));
                cell.addView(image, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(98)));

                TextView name = new TextView(MainActivity.this);
                name.setTextColor(0xFF6D6D72);
                name.setTextSize(9.5f);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                name.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nameLp.topMargin = dp(3);
                cell.addView(name, nameLp);

                holder = new Holder();
                holder.image = image;
                holder.name = name;
                cell.setTag(holder);
            } else {
                cell = (LinearLayout) convertView;
                holder = (Holder) cell.getTag();
            }

            PhotoEntry photo = mPhotos.get(position);
            holder.name.setText(photo.name);
            final String key = photo.uri.toString();
            holder.image.setTag(key);
            Bitmap cached = mThumbCache.get(key);
            if (cached != null) {
                holder.image.setBackground(rounded(0x00000000, 10, 0, 0));
                holder.image.setImageBitmap(cached);
                return cell;
            }

            holder.image.setImageDrawable(null);
            holder.image.setBackground(rounded(0xFFE5E5EA, 10, 0, 0));
            mThumbExecutor.execute(() -> {
                Bitmap bitmap = decodeSampled(photo.uri, 240);
                if (bitmap == null) {
                    return;
                }
                mThumbCache.put(key, bitmap);
                runOnUiThread(() -> {
                    if (key.equals(holder.image.getTag())) {
                        holder.image.setBackground(rounded(0x00000000, 10, 0, 0));
                        holder.image.setImageBitmap(bitmap);
                    }
                });
            });
            return cell;
        }
    }

    private static class Holder {
        ImageView image;
        TextView name;
    }

    private static class PhotoEntry {
        final Uri uri;
        final String name;
        final long size;

        PhotoEntry(Uri uri, String name, long size) {
            this.uri = uri;
            this.name = name;
            this.size = size;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        maybePromptForUsb();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        mPromptedForVolume = false;
        applyIntentExtras(intent);
        maybePromptForUsb();
    }

    private void applyIntentExtras(Intent intent) {
        if (intent == null) {
            return;
        }
        String startPage = intent.getStringExtra("page");
        if ("photo".equals(startPage)) {
            showPage(PAGE_PHOTO);
        } else if ("inject".equals(startPage)) {
            showPage(PAGE_INJECT);
            if (intent.getBooleanExtra("autostart", false)) {
                mInjectPage.postDelayed(() -> sendTermux("oneclick-inject.sh", "A7R3 注入",
                        "纯内存注入拓展菜单，不写 Flash"), 600);
            }
        }
    }

    private void maybePromptForUsb() {
        detectUsbVolume();
        if (mUsbVolume != null) {
            boolean remembered = mSavedTree != null && hasReadPermission(mSavedTree);
            setPhotoStatus("已检测到 " + mUsbVolume.getDescription(this)
                    + (remembered ? " · 直接读取上次目录" : ""), C_GREEN, C_GREEN);
        } else if (mSavedTree != null && hasReadPermission(mSavedTree)) {
            setPhotoStatus("已记住相机目录，等待相机连接", C_MUTED, 0xFFC7C7CC);
        } else {
            setPhotoStatus("等待连接相机", C_MUTED, 0xFFC7C7CC);
        }

        if (mPage != PAGE_PHOTO || mUsbVolume == null || mPromptedForVolume) {
            return;
        }
        mPromptedForVolume = true;
        if (mSavedTree != null && hasReadPermission(mSavedTree)) {
            plog("检测到 USB 存储，点「从相机导入照片」会直接读取上次的目录。");
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("检测到 USB 存储")
                    .setMessage(mUsbVolume.getDescription(this)
                            + "\n是否读取相机照片？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("读取", (d, w) -> pickCameraFolder())
                    .show();
        }
    }

    private void setPhotoStatus(final String text, final int color, final int dotColor) {
        runOnUiThread(() -> {
            if (mPhotoStatus != null) {
                mPhotoStatus.setText(text);
                mPhotoStatus.setTextColor(color);
            }
            if (mPhotoDot != null) {
                mPhotoDot.setBackground(oval(dotColor));
            }
        });
    }

    private void detectUsbVolume() {
        if (Build.VERSION.SDK_INT < 24) {
            return;
        }
        StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
        if (sm == null) {
            return;
        }
        StorageVolume best = null;
        for (StorageVolume v : sm.getStorageVolumes()) {
            if (!v.isRemovable() || v.isPrimary()) {
                continue;
            }
            if (!Environment.MEDIA_MOUNTED.equals(v.getState())) {
                continue;
            }
            String desc = v.getDescription(this);
            if (desc != null && desc.toLowerCase(Locale.US).contains("usb")) {
                best = v;
                break;
            }
            best = v;
        }
        if (best == null) {
            mUsbVolume = null;
            mPromptedForVolume = false;
            return;
        }
        mUsbVolume = best;
        plog("检测到 USB 存储: " + best.getDescription(this));
    }

    private boolean hasReadPermission(Uri uri) {
        for (UriPermission p : getContentResolver().getPersistedUriPermissions()) {
            if (p.getUri().equals(uri) && p.isReadPermission()) {
                return true;
            }
        }
        return false;
    }

    private void pickCameraFolder() {
        if (mSavedTree != null && hasReadPermission(mSavedTree)) {
            plog("使用上次的相机目录");
            scanPhotos(mSavedTree);
            return;
        }

        mPromptedForVolume = true;
        detectUsbVolume();
        if (mUsbVolume != null) {
            Intent intent = buildVolumePickerIntent(mUsbVolume);
            if (intent == null && Build.VERSION.SDK_INT >= 26
                    && mUsbVolume.getUuid() != null) {
                intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                        DocumentsContract.buildDocumentUri(
                                "com.android.externalstorage.documents",
                                mUsbVolume.getUuid() + ":DCIM"));
            }
            if (intent != null) {
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                plog("已定位到 USB 存储的 DCIM，请确认访问。");
                startActivityForResult(intent, REQ_PICK_CAMERA);
                return;
            }
            plog("无法自动定位 USB 目录，改为手动选择。");
        } else {
            plog("未检测到可用的 USB 存储，打开系统选择器手动选。");
        }

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_PICK_CAMERA);
        } catch (Throwable t) {
            plog("!! 打不开系统文件选择器: " + t.getMessage());
        }
    }

    private Intent buildVolumePickerIntent(StorageVolume volume) {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 29) {
                intent = volume.createOpenDocumentTreeIntent();
            } else if (Build.VERSION.SDK_INT >= 24) {
                intent = volume.createAccessIntent(null);
            } else {
                return null;
            }
            if (intent == null) {
                return null;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                Uri initial = intent.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI);
                if (initial != null) {
                    String docId = null;
                    try {
                        docId = DocumentsContract.getTreeDocumentId(initial);
                    } catch (Throwable ignored) {
                    }
                    if (docId == null) {
                        try {
                            docId = DocumentsContract.getDocumentId(initial);
                        } catch (Throwable ignored) {
                        }
                    }
                    if (docId == null) {
                        docId = initial.getLastPathSegment();
                    }
                    if (docId == null || docId.isEmpty()) {
                        return null;
                    }
                    if (!docId.contains(":")) {
                        docId = docId + ":DCIM";
                    } else if (docId.endsWith(":")) {
                        docId = docId + "DCIM";
                    }
                    Uri dcim = DocumentsContract.buildDocumentUri(
                            initial.getAuthority(), docId);
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, dcim);
                } else if (volume.getUuid() != null) {
                    Uri dcim = DocumentsContract.buildDocumentUri(
                            "com.android.externalstorage.documents",
                            volume.getUuid() + ":DCIM");
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, dcim);
                }
            }
            return intent;
        } catch (Throwable t) {
            plog("构建 USB 选择器失败: " + t.getMessage());
            return null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_CAMERA || resultCode != RESULT_OK || data == null) {
            return;
        }
        final Uri tree = data.getData();
        if (tree == null) {
            plog("!! 没有拿到存储目录");
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(
                    tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable t) {
            plog("权限保留失败，本次仍可读取: " + t.getMessage());
        }
        mSavedTree = tree;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        prefs.edit().putString(KEY_TREE, tree.toString()).apply();
        plog("已选择: " + tree);
        scanPhotos(tree);
    }

    private void scanPhotos(final Uri tree) {
        plog("---- 读取相机照片 ----");
        setPhotoStatus("正在扫描相机照片…", C_BLUE, C_BLUE);
        new Thread(() -> {
            List<PhotoEntry> found = new ArrayList<>();
            try {
                String rootId = DocumentsContract.getTreeDocumentId(tree);
                String dcimId = findChildDir(tree, rootId, "DCIM");
                if (dcimId != null) {
                    plog("找到 DCIM，开始扫描 JPEG");
                    collectPhotos(tree, dcimId, found, 0);
                } else {
                    plog("没找到 DCIM，扫描所选目录");
                    collectPhotos(tree, rootId, found, 0);
                }
                Collections.sort(found, (a, b) -> a.name.compareToIgnoreCase(b.name));
                if (found.isEmpty() && mSavedTree != null && tree.equals(mSavedTree)) {
                    mSavedTree = null;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .remove(KEY_TREE).apply();
                    plog("上次目录里没有 JPEG，已清除；再点一次会重新定位 USB。");
                }
                final List<PhotoEntry> photos = found;
                runOnUiThread(() -> showPhotos(photos));
            } catch (Throwable t) {
                plog("!! 读取照片失败: " + t.getMessage());
            }
        }, "photo-scan").start();
    }

    private String findChildDir(Uri tree, String parentId, String wanted) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        try (Cursor c = getContentResolver().query(children, projection, null, null, null)) {
            if (c == null) {
                return null;
            }
            while (c.moveToNext()) {
                String name = c.getString(1);
                String mime = c.getString(2);
                if (wanted.equalsIgnoreCase(name)
                        && DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    return c.getString(0);
                }
            }
        } catch (Throwable ignored) {
            // provider may not support this query
        }
        return null;
    }

    private void collectPhotos(Uri tree, String docId, List<PhotoEntry> out, int depth) {
        if (depth > 6 || out.size() >= 3000) {
            return;
        }
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };
        try (Cursor c = getContentResolver().query(children, projection, null, null, null)) {
            if (c == null) {
                return;
            }
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0 : c.getLong(3);
                if (id == null || name == null) {
                    continue;
                }
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    if (!name.startsWith(".")) {
                        collectPhotos(tree, id, out, depth + 1);
                    }
                } else if (isJpeg(name, mime)) {
                    out.add(new PhotoEntry(
                            DocumentsContract.buildDocumentUriUsingTree(tree, id), name, size));
                }
                if (out.size() >= 3000) {
                    return;
                }
            }
        } catch (Throwable t) {
            plog("  跳过目录: " + t.getMessage());
        }
    }

    private boolean isJpeg(String name, String mime) {
        String lower = name.toLowerCase(Locale.US);
        return "image/jpeg".equalsIgnoreCase(mime)
                || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    }

    private void showPhotos(final List<PhotoEntry> photos) {
        mPhotos.clear();
        mPhotos.addAll(photos);
        if (mPhotoAdapter != null) {
            mPhotoAdapter.notifyDataSetChanged();
        }
        if (mPhotoCount != null) {
            mPhotoCount.setText(photos.size() + " 张");
        }
        if (mPhotoEmpty != null) {
            mPhotoEmpty.setVisibility(photos.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (mPhotoGrid != null) {
            mPhotoGrid.setVisibility(photos.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (mExportAll != null) {
            mExportAll.setEnabled(!photos.isEmpty());
            mExportAll.setTextColor(photos.isEmpty() ? 0xFFC7C7CC : C_BLUE);
        }

        if (photos.isEmpty()) {
            setPhotoStatus("没有找到 JPEG", 0xFFFF3B30, 0xFFFF3B30);
            plog("!! 没找到 JPEG。确认相机已挂载为 USB 存储，且 DCIM 里有照片。");
            return;
        }
        long total = 0;
        for (PhotoEntry p : photos) {
            total += p.size;
        }
        setPhotoStatus("已读取 " + photos.size() + " 张 · " + formatSize(total),
                C_GREEN, C_GREEN);
        plog("找到 " + photos.size() + " 张 JPEG，共 " + formatSize(total));
    }

    private void showPhotoPreview(final PhotoEntry photo) {
        FrameLayout previewBox = new FrameLayout(this);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(0xFF000000);
        image.setClipToOutline(true);
        image.setBackground(rounded(0xFF000000, 12, 0, 0));
        previewBox.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ProgressBar progress = new ProgressBar(this);
        FrameLayout.LayoutParams progressLp = new FrameLayout.LayoutParams(
                dp(38), dp(38), Gravity.CENTER);
        previewBox.addView(progress, progressLp);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(6));
        int previewHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.5f);
        box.addView(previewBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, previewHeight));

        TextView name = new TextView(this);
        name.setText(photo.name);
        name.setTextColor(C_TEXT);
        name.setTextSize(14);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = dp(12);
        box.addView(name, nameLp);

        TextView meta = new TextView(this);
        meta.setText(formatSize(photo.size) + "  ·  保存到 Pictures/A7R3Probe");
        meta.setTextColor(C_MUTED);
        meta.setTextSize(12);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(3);
        box.addView(meta, metaLp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(box)
                .setNegativeButton("关闭", null)
                .setPositiveButton("保存到相册", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    exportPhotos(Collections.singletonList(photo));
                    dialog.dismiss();
                }));
        dialog.show();

        new Thread(() -> {
            Bitmap bitmap = decodeSampled(photo.uri, 1600);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (bitmap != null) {
                    image.setImageBitmap(bitmap);
                } else {
                    Toast.makeText(this, "预览加载失败", Toast.LENGTH_SHORT).show();
                }
            });
        }, "photo-preview").start();
    }

    private Bitmap decodeSampled(Uri uri, int maxSize) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    return null;
                }
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            while (bounds.outWidth / sample > maxSize
                    || bounds.outHeight / sample > maxSize) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    return null;
                }
                return BitmapFactory.decodeStream(in, null, options);
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private void exportPhotos(final List<PhotoEntry> photos) {
        plog("---- 开始导出 " + photos.size() + " 张 ----");
        new Thread(() -> {
            int ok = 0;
            int fail = 0;
            for (PhotoEntry p : photos) {
                try {
                    copyPhoto(p);
                    ok++;
                    if (ok % 10 == 0 || ok == photos.size()) {
                        plog("  已导出 " + ok + "/" + photos.size());
                    }
                } catch (Throwable t) {
                    fail++;
                    plog("!! " + p.name + ": " + t.getMessage());
                }
            }
            plog("[+] 导出完成：成功 " + ok + "，失败 " + fail);
            if (ok > 0) {
                setPhotoStatus("已保存 " + ok + " 张到相册", C_GREEN, C_GREEN);
            }
            final int saved = ok;
            runOnUiThread(() -> Toast.makeText(this,
                    "已保存 " + saved + " 张到 Pictures/A7R3Probe",
                    Toast.LENGTH_SHORT).show());
        }, "photo-export").start();
    }

    private void copyPhoto(PhotoEntry p) throws IOException {
        InputStream in = getContentResolver().openInputStream(p.uri);
        if (in == null) {
            throw new IOException("无法打开源文件");
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, p.name);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/A7R3Probe");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri outUri = getContentResolver().insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (outUri == null) {
                    throw new IOException("相册写入失败");
                }
                try {
                    OutputStream out = getContentResolver().openOutputStream(outUri);
                    if (out == null) {
                        throw new IOException("相册输出流为空");
                    }
                    try {
                        copyStream(in, out);
                    } finally {
                        out.close();
                    }
                } catch (Throwable t) {
                    getContentResolver().delete(outUri, null, null);
                    if (t instanceof IOException) {
                        throw (IOException) t;
                    }
                    throw new IOException(t.getMessage(), t);
                }
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(outUri, values, null, null);
            } else {
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                        "A7R3Probe");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IOException("无法创建输出目录");
                }
                try (OutputStream out = new FileOutputStream(new File(dir, p.name))) {
                    copyStream(in, out);
                }
            }
        } finally {
            in.close();
        }
    }

    private void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    private String formatSize(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024));
        }
        if (bytes >= 1024L * 1024) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        }
        if (bytes >= 1024L) {
            return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    private void setStatus(final String text, final int fg, final int fill, final int stroke) {
        runOnUiThread(() -> {
            applyStatus(mStatus, text, fg, fill, stroke);
            applyStatus(mInjectStatus, text, fg, fill, stroke);
        });
    }

    private void applyStatus(TextView view, String text, int fg, int fill, int stroke) {
        if (view == null) {
            return;
        }
        view.setText(text);
        view.setTextColor(fg);
        view.setBackground(rounded(fill, 20, stroke, stroke > 0 ? 1 : 0));
    }

    private int dp(float v) {
        return (int) (v * mD + 0.5f);
    }

    private GradientDrawable rounded(int fill, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            g.setStroke(dp(strokeDp), stroke);
        }
        return g;
    }

    private GradientDrawable oval(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        return g;
    }

    private Drawable ripple(int color, Drawable content) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return new RippleDrawable(ColorStateList.valueOf(color), content, null);
        }
        return content;
    }

    @Override
    protected void onDestroy() {
        if (mThumbExecutor != null) {
            mThumbExecutor.shutdownNow();
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------ termux bridge

    private void sendTermux(String script, String label, String desc, String... args) {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(TERMUX_PERM) != PackageManager.PERMISSION_GRANTED) {
            mPendingScript = script;
            mPendingLabel = label;
            mPendingDesc = desc;
            mPendingArgs = args == null ? new String[]{} : args;
            requestPermissions(new String[]{TERMUX_PERM}, REQ_TERMUX_PERM);
            return;
        }
        dispatchTermux(script, label, desc, args);
    }

    private void dispatchTermux(String script, String label, String desc, String... args) {
        Intent i = new Intent();
        i.setClassName("com.termux", "com.termux.app.RunCommandService");
        i.setAction("com.termux.RUN_COMMAND");
        i.putExtra("com.termux.RUN_COMMAND_PATH",
                "/data/data/com.termux/files/home/a7r3/" + script);
        i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args == null ? new String[]{} : args);
        i.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home");
        i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false);
        i.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");
        i.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", label);
        i.putExtra("com.termux.RUN_COMMAND_COMMAND_DESCRIPTION", desc);
        setInjectPill("发送中", C_BLUE);
        try {
            startService(i);
            log("已发送到 Termux：" + label);
            log("切到 Termux 窗口看进度，跑完会停在本窗口。");
            setInjectPill("已发送", C_GREEN);
        } catch (Throwable t) {
            log("!! 调用 Termux 失败：" + t);
            setInjectPill("失败", 0xFFFF3B30);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] perms, int[] results) {
        if (requestCode == REQ_TERMUX_PERM) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                dispatchTermux(mPendingScript, mPendingLabel, mPendingDesc, mPendingArgs);
            } else {
                log("!! 需要「Termux 运行命令」权限，否则点我没用");
                setInjectPill("无权限", 0xFFFF3B30);
            }
        }
    }

    private void setInjectPill(String text, int color) {
        runOnUiThread(() -> applyStatus(mInjectStatus, text, color,
                (color & 0x00FFFFFF) | 0x1A000000, 0));
    }
    private void log(final String s) {
        Log.i(TAG, s);
        runOnUiThread(() -> appendLog(mLog, mLogScroll, s, logColor(s)));
    }

    private void plog(final String s) {
        Log.i(TAG, s);
        runOnUiThread(() -> appendLog(mPhotoLog, mPhotoLogScroll, s, logColor(s)));
    }

    private int logColor(String s) {
        String t = s.trim();
        if (t.startsWith("!!") || t.contains("FAIL") || t.contains("失败")) {
            return 0xFFFF3B30;
        }
        if (t.startsWith("[+]") || t.contains("PASS") || t.startsWith("OK")) {
            return C_GREEN;
        }
        if (t.startsWith("----") || t.startsWith("===") || t.startsWith("---")) {
            return 0xFFFF9500;
        }
        return C_LOG;
    }

    private void appendLog(TextView view, ScrollView scroll, String text, int color) {
        if (view == null) {
            return;
        }
        SpannableString line = new SpannableString(text + "\n");
        line.setSpan(new ForegroundColorSpan(color), 0, line.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.append(line);
        if (scroll != null) {
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }
}
