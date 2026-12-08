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
 * mass-storage mode (PID 0x0BFF / A7R3A 0x0D99) into Service Mode (PID 0x0336).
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
    private static final int REQ_PICK_CAMERA = 1001;
    private static final String PREFS = "a7r3_probe";
    /** 本 APK 只支持 ILCE-7RM3A（A7R3 支持已移除）。 */
    private String mModel = "A7R3A";
    private static final String KEY_TREE = "camera_tree";
    private static final String KEY_MODEL = "model";
    private static final String KEY_ASSET_SOURCE = "asset_source";
    private static final int REQ_PICK_SO = 1002;
    private static final int REQ_PICK_KO = 1003;
    private static final int PAGE_MAIN = 0;
    private static final int PAGE_INJECT = 1;
    private static final int PAGE_PHOTO = 2;

    // Comic palette: ink on paper. Every accent collapses to black; hierarchy is
    // carried by weight, borders and shadows instead of hue.
    private static final int C_BG = 0xFFF6F4EC;
    private static final int C_INK = 0xFF121212;
    private static final int C_RED = 0xFF5C1A82;
    private static final int C_BLUE = 0xFF121212;
    private static final int C_TEXT = 0xFF121212;
    private static final int C_MUTED = 0xFF6B6760;
    private static final int C_GREEN = 0xFF121212;
    private static final int C_LOG = 0xFF2A2A2A;
    private static final int C_CARD = 0xFFFFFFFF;
    private static final int C_SEPARATOR = 0xFF121212;

    private static final int[] TILE_COLORS = {
            0xFF121212, 0xFF2E2E2E, 0xFF121212, 0xFF3A3A3A, 0xFF121212
    };

    private TextView mLog;
    private TextView mStatus;
    private ScrollView mLogScroll;
    private TextView mInjectStatus;
    private String mAssetSource = "builtin";
    private TextView mAssetStatus;
    private TextView[] mAssetPills;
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
    private volatile boolean mInjectRunning;
    private UsbBridge mUsbBridge;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        mModel = "A7R3A";
        mAssetSource = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_ASSET_SOURCE, "builtin");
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
            getWindow().setStatusBarColor(C_BG);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            getWindow().setNavigationBarColor(C_BG);
            visibility |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            getWindow().setNavigationBarColor(C_BG);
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
        mInjectPage.setVisibility(View.GONE);
        mPhotoPage.setVisibility(View.GONE);
        setContentView(host);
        showPage(PAGE_MAIN);
        applyIntentExtras(getIntent());

        setStatus("SCANNING", C_MUTED, 0xFFEFEFF4, 0);

        setStatus("READY", C_GREEN, 0xFFE9F9EE, 0);
        log("ready. 相机用 Mass Storage(0BFF) 接上，点「一键注入」，全部在本应用内完成。");
    }

    private View buildMainPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0x00000000);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, dp(28));

        FrameLayout masthead = new FrameLayout(this);
        InkUi.SpeedLines headSpeed = new InkUi.SpeedLines(mD);
        headSpeed.color = 0x2A121212;
        InkUi.Stripes headStripe = new InkUi.Stripes(mD);
        headStripe.color = 0x1A121212;
        masthead.setBackground(new android.graphics.drawable.LayerDrawable(
                new Drawable[]{new android.graphics.drawable.ColorDrawable(C_BG),
                        new InkUi.Halftone(mD), headSpeed, headStripe}));
        masthead.setPadding(dp(20), dp(32), dp(20), dp(18));

        LinearLayout headBox = new LinearLayout(this);
        headBox.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(this);
        kicker.setText("SONY  ·  ILCE-7RM3 / 7RM3A");
        kicker.setTextColor(0xFFFFFFFF);
        kicker.setTextSize(10);
        kicker.setLetterSpacing(0.18f);
        kicker.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        kicker.setIncludeFontPadding(false);
        kicker.setPadding(dp(8), dp(4), dp(8), dp(5));
        kicker.setBackground(rounded(C_RED, 0, C_INK, 2f));
        headBox.addView(kicker);

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.setRotation(-2.8f);
        titleBlock.setClipChildren(false);

        FrameLayout cineStack = new FrameLayout(this);
        cineStack.setClipChildren(false);
        TextView cineRed = new TextView(this);
        cineRed.setText("CINE");
        cineRed.setTextColor(C_RED);
        cineRed.setTextSize(56);
        cineRed.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        cineRed.setIncludeFontPadding(false);
        cineRed.setLetterSpacing(-0.035f);
        cineRed.setTranslationX(dp(10));
        cineRed.setTranslationY(dp(10));
        TextView cine = new TextView(this);
        cine.setText("CINE");
        cine.setTextColor(C_INK);
        cine.setTextSize(56);
        cine.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        cine.setIncludeFontPadding(false);
        cine.setLetterSpacing(-0.035f);
        cineStack.addView(cineRed);
        cineStack.addView(cine);

        LinearLayout titleLine1 = new LinearLayout(this);
        titleLine1.setOrientation(LinearLayout.HORIZONTAL);
        titleLine1.setGravity(Gravity.BOTTOM);
        titleLine1.setClipChildren(false);
        titleLine1.addView(cineStack);
        View titleStar = new View(this);
        InkUi.SpikeStar starDraw = new InkUi.SpikeStar(mD);
        starDraw.points = 7;
        starDraw.color = 0xFF7B2E9E;
        starDraw.borderColor = 0xFFFFFFFF;
        starDraw.borderDp = 2.4f;
        starDraw.seed = 9;
        titleStar.setBackground(starDraw);
        titleStar.setRotation(-12f);
        LinearLayout.LayoutParams starLp = new LinearLayout.LayoutParams(dp(30), dp(30));
        starLp.leftMargin = dp(14);
        starLp.bottomMargin = dp(12);
        titleLine1.addView(titleStar, starLp);
        titleBlock.addView(titleLine1);

        FrameLayout pivotStack = new FrameLayout(this);
        pivotStack.setClipChildren(false);
        TextView pivotRed = new TextView(this);
        pivotRed.setText("PIVOT");
        pivotRed.setTextColor(C_RED);
        pivotRed.setTextSize(56);
        pivotRed.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        pivotRed.setIncludeFontPadding(false);
        pivotRed.setLetterSpacing(-0.035f);
        pivotRed.setTranslationX(dp(10));
        pivotRed.setTranslationY(dp(10));
        TextView pivot = new TextView(this);
        pivot.setText("PIVOT");
        pivot.setTextColor(C_INK);
        pivot.setTextSize(56);
        pivot.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        pivot.setIncludeFontPadding(false);
        pivot.setLetterSpacing(-0.035f);
        pivotStack.addView(pivotRed);
        pivotStack.addView(pivot);
        LinearLayout.LayoutParams pivotLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pivotLp.leftMargin = dp(42);
        pivotLp.topMargin = -dp(16);
        titleBlock.addView(pivotStack, pivotLp);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(6);
        headBox.addView(titleBlock, titleLp);

        View rule = new View(this);
        rule.setBackgroundColor(C_RED);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        ruleLp.topMargin = dp(10);
        headBox.addView(rule, ruleLp);

        View inkRule = new View(this);
        inkRule.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams inkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        inkLp.topMargin = dp(3);
        headBox.addView(inkRule, inkLp);

        TextView subtitle = new TextView(this);
        subtitle.setText("v1.5.2");
        subtitle.setTextColor(0xFFB7B0A4);
        subtitle.setTextSize(12);
        subtitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        subtitle.setIncludeFontPadding(false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(8);
        headBox.addView(subtitle, subLp);

        mStatus = statusPill();
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(14);
        headBox.addView(mStatus, statusLp);

        View headerRule = new View(this);
        headerRule.setBackgroundColor(C_INK);
        FrameLayout.LayoutParams hrLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        hrLp.gravity = Gravity.BOTTOM;
        masthead.addView(headerRule, hrLp);

        View purpleSlab = new View(this);
        purpleSlab.setBackgroundColor(C_RED);
        FrameLayout.LayoutParams slabLp = new FrameLayout.LayoutParams(dp(250), dp(250));
        slabLp.gravity = Gravity.TOP | Gravity.END;
        slabLp.topMargin = -dp(64);
        slabLp.rightMargin = -dp(148);
        purpleSlab.setRotation(-18f);
        masthead.addView(purpleSlab, slabLp);

        masthead.addView(headBox);

        View decoA = new View(this);
        InkUi.P5Star decoADraw = new InkUi.P5Star(mD);
        decoADraw.rimDp = 9f;
        decoADraw.innerRatio = 0.42f;
        decoADraw.rim = 0xFFFFFFFF;
        decoADraw.core = 0x005C1A82;
        decoA.setBackground(decoADraw);
        decoA.setRotation(12f);
        FrameLayout.LayoutParams decoALp = new FrameLayout.LayoutParams(dp(96), dp(96));
        decoALp.gravity = Gravity.TOP | Gravity.END;
        decoALp.topMargin = dp(6);
        decoALp.rightMargin = -dp(18);
        masthead.addView(decoA, decoALp);

        View decoB = new View(this);
        InkUi.SpikeStar decoBDraw = new InkUi.SpikeStar(mD);
        decoBDraw.points = 6;
        decoBDraw.color = 0xFFFFFFFF;
        decoBDraw.borderColor = C_INK;
        decoBDraw.borderDp = 2.2f;
        decoBDraw.seed = 5;
        decoB.setBackground(decoBDraw);
        decoB.setRotation(-24f);
        FrameLayout.LayoutParams decoBLp = new FrameLayout.LayoutParams(dp(48), dp(48));
        decoBLp.gravity = Gravity.TOP | Gravity.END;
        decoBLp.topMargin = dp(182);
        decoBLp.rightMargin = dp(24);
        masthead.addView(decoB, decoBLp);

        root.addView(masthead, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22), dp(20), dp(22), dp(10));
        body.addView(sectionLabel("模块 / MODULES"));

        addModuleCard(body, "01", "注入", "一键注入，全在本应用内完成", PAGE_INJECT);
        View gap = new View(this);
        body.addView(gap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(18)));
        addModuleCard(body, "02", "照片", "浏览相机 JPEG，预览并单张保存", PAGE_PHOTO);

        TextView battle = new TextView(this);
        battle.setText("USB OTG  ·  MASS STORAGE  ·  SERVICE MODE");
        battle.setTextColor(0xFF121212);
        battle.setTextSize(9);
        battle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        battle.setLetterSpacing(0.2f);
        battle.setRotation(-2.4f);
        battle.setIncludeFontPadding(false);
        battle.setSingleLine(true);
        battle.setPadding(dp(9), dp(5), dp(11), dp(7));
        android.graphics.drawable.GradientDrawable bplate =
                new android.graphics.drawable.GradientDrawable();
        bplate.setColor(0xF2FFFFFF);
        bplate.setStroke(dp(2), C_INK);
        battle.setBackground(bplate);
        LinearLayout.LayoutParams battleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        battleLp.topMargin = dp(22);
        battleLp.leftMargin = dp(4);
        body.addView(battle, battleLp);

        View footGap = new View(this);
        body.addView(footGap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(26)));

        View hazard = new View(this);
        InkUi.Stripes hazardStripe = new InkUi.Stripes(mD);
        hazardStripe.color = 0x4DFFFFFF;
        hazard.setBackground(new android.graphics.drawable.LayerDrawable(
                new Drawable[]{new android.graphics.drawable.ColorDrawable(C_RED),
                        hazardStripe}));
        LinearLayout.LayoutParams hazardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(14));
        hazardLp.leftMargin = -dp(18);
        hazardLp.rightMargin = -dp(18);
        body.addView(hazard, hazardLp);

        View footGap2 = new View(this);
        body.addView(footGap2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(24)));

        TextView footer = new TextView(this);
        footer.setText("CINEPIVOT  ·  YN404 MOD");
        footer.setTextColor(0xFF6B6760);
        footer.setTextSize(10);
        footer.setLetterSpacing(0.08f);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(12), dp(7), dp(14), dp(9));
        android.graphics.drawable.GradientDrawable fplate =
                new android.graphics.drawable.GradientDrawable();
        fplate.setColor(0xFFFFFFFF);
        fplate.setStroke(dp(2), C_INK);
        footer.setBackground(fplate);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(footer, footerLp);

        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.post(() -> InkUi.staggerIn(body, 90));
        return scroll;
    }

    private void addModuleCard(LinearLayout parent, String number, String title,
                               String subtitle, int page) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setClipChildren(false);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(94));
        card.setPadding(dp(20), dp(20), dp(26), dp(26));
        InkUi.JaggedBox box = new InkUi.JaggedBox(mD);
        box.fill = C_CARD;
        box.borderDp = 3f;
        box.shadowDp = 7f;
        box.jitterDp = 3.8f;
        box.seed = "01".equals(number) ? 7 : 23;

        boolean first = "01".equals(number);
        card.setBackground(box);
        card.setClickable(true);
        card.setFocusable(true);
        card.setRotation(first ? -1.8f : 1.5f);
        InkUi.bounce(card);
        card.setOnClickListener(v -> showPage(page));

        TextView badge = new TextView(this);
        badge.setText(number);
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(17);
        badge.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        badge.setGravity(Gravity.CENTER);
        InkUi.JaggedBox badgeBox = new InkUi.JaggedBox(mD);
        badgeBox.fill = C_RED;
        badgeBox.borderColor = C_INK;
        badgeBox.borderDp = 2.6f;
        badgeBox.shadowDp = 5f;
        badgeBox.jitterDp = 2.6f;
        badgeBox.seed = "01".equals(number) ? 3 : 17;
        badge.setBackground(badgeBox);
        card.addView(badge, new LinearLayout.LayoutParams(dp(56), dp(54)));
        badge.setRotation("01".equals(number) ? 7f : -6f);

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = dp(15);
        card.addView(text, textLp);

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(C_TEXT);
        name.setTextSize(21);
        name.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        name.setIncludeFontPadding(false);
        text.addView(name);

        TextView desc = new TextView(this);
        desc.setText(subtitle);
        desc.setTextColor(C_MUTED);
        desc.setTextSize(12);
        desc.setIncludeFontPadding(false);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(4);
        text.addView(desc, descLp);

        if ("02".equals(number)) {
            InkUi.P5Star tip = new InkUi.P5Star(mD);
            tip.rim = C_RED;
            tip.core = 0x005C1A82;
            tip.rimDp = 4.2f;
            tip.innerRatio = 0.44f;
            View tipView = new View(this);
            tipView.setBackground(tip);
            LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(dp(38), dp(38));
            tipLp.leftMargin = dp(2);
            card.addView(tipView, tipLp);
        } else {
            TextView arrow = new TextView(this);
            arrow.setText("▶");
            arrow.setTextColor(C_INK);
            arrow.setTextSize(13);
            arrow.setPadding(dp(8), 0, 0, 0);
            card.addView(arrow);
        }

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = first ? dp(2) : dp(20);
        parent.addView(card, cardLp);
    }

    private View buildInjectPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0x00000000);
        page.addView(buildInjectHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(6), dp(20), dp(16));
        InkUi.Shards iBed = new InkUi.Shards(mD);
        iBed.seed = 34;
        iBed.count = 11;
        iBed.minSizeDp = 20f;
        iBed.maxSizeDp = 46f;

        body.addView(sectionLabel("注入菜单 / MENU"));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(24), dp(24));
        InkUi.JaggedBox box = new InkUi.JaggedBox(mD);
        box.fill = C_CARD;
        box.shadowDp = 5.5f;
        box.jitterDp = 2.9f;
        box.seed = 61;

        InkUi.JaggedBox violetSlab = new InkUi.JaggedBox(mD);
        violetSlab.fill = C_RED;
        violetSlab.borderColor = C_INK;
        violetSlab.borderDp = 2.6f;
        violetSlab.shadowDp = 0f;
        violetSlab.jitterDp = 3.4f;
        violetSlab.seed = 62;

        card.setBackground(box);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(titleRow);

        TextView cardTitle = new TextView(this);
        cardTitle.setText("一键注入扩展菜单");
        cardTitle.setTextColor(C_TEXT);
        cardTitle.setTextSize(22);
        cardTitle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        cardTitle.setIncludeFontPadding(false);
        titleRow.addView(cardTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView moreBtn = new TextView(this);
        moreBtn.setText("▼");
        moreBtn.setTextColor(C_INK);
        moreBtn.setTextSize(10);
        moreBtn.setGravity(Gravity.CENTER);
        moreBtn.setPadding(dp(12), dp(4), dp(2), dp(6));
        titleRow.addView(moreBtn);

        TextView cardSub = new TextView(this);
        cardSub.setText("全部在本应用内完成：切换 USB 模式 → 0336 认证 → 上传并 dlopen。"
                + "全程不改固件，断电即恢复原厂。\n\n"
                + "首次运行会解压内置的 Python 运行时（约 32 MB），之后秒开。");
        cardSub.setTextColor(C_MUTED);
        cardSub.setTextSize(12.5f);
        cardSub.setLineSpacing(0, 1.32f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(8);
        cardSub.setVisibility(View.GONE);
        card.addView(cardSub, subLp);

        View.OnClickListener toggleDesc = v -> {
            boolean show = cardSub.getVisibility() != View.VISIBLE;
            InkUi.collapse(cardSub, show, moreBtn);
        };


        View rule = new View(this);
        rule.setBackgroundColor(0xFF121212);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        ruleLp.topMargin = dp(14);
        card.addView(rule, ruleLp);

        LinearLayout lutRow = new LinearLayout(this);
        lutRow.setOrientation(LinearLayout.HORIZONTAL);
        lutRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lutLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lutLp.topMargin = dp(10);
        card.addView(lutRow, lutLp);

        CheckBox lutBox = new CheckBox(this);
        lutBox.setText("启用 LUT（加载内核模块）");
        lutBox.setTextColor(C_TEXT);
        lutBox.setTextSize(14);
        lutBox.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        lutBox.setButtonTintList(ColorStateList.valueOf(0xFF121212));
        lutBox.setBackground(null);
        lutBox.setChecked(false);
        lutRow.addView(lutBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lutMore = new TextView(this);
        lutMore.setText("▼");
        lutMore.setTextColor(C_INK);
        lutMore.setTextSize(10);
        lutMore.setGravity(Gravity.CENTER);
        lutMore.setPadding(dp(12), dp(4), dp(2), dp(6));
        lutRow.addView(lutMore);

        TextView lutWarn = new TextView(this);
        lutWarn.setText("！该模块无法机内卸载，只能拔电池清除");
        lutWarn.setTextColor(0xFFA3231C);
        lutWarn.setTextSize(11.5f);
        lutWarn.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        lutWarn.setPadding(dp(9), dp(6), dp(11), dp(8));
        InkUi.JaggedBox warnPlate = new InkUi.JaggedBox(mD);
        warnPlate.fill = 0xFFF6E2DE;
        warnPlate.borderDp = 1.8f;
        warnPlate.shadowDp = 0f;
        warnPlate.jitterDp = 1.8f;
        warnPlate.seed = 33;
        lutWarn.setBackground(warnPlate);
        lutWarn.setRotation(-0.8f);
        LinearLayout.LayoutParams warnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        warnLp.topMargin = dp(5);
        card.addView(lutWarn, warnLp);

        TextView lutHint = new TextView(this);
        lutHint.setText("默认只注菜单，随时可用「退出插件」还原。勾选后加载 A7R3A 内核模块"
                + "（a7r3_fl4_r3a.ko）并注入 LUT，共 60 条。");
        lutHint.setTextColor(0xFF7A4A00);
        lutHint.setTextSize(11.5f);
        lutHint.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams lutHintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lutHintLp.topMargin = dp(8);
        lutHint.setVisibility(View.GONE);
        card.addView(lutHint, lutHintLp);

        View.OnClickListener toggleLut = v -> {
            boolean show = lutHint.getVisibility() != View.VISIBLE;
            InkUi.collapse(lutHint, show, lutMore);
        };


        TextView modelTitle = new TextView(this);
        modelTitle.setText("机型");
        modelTitle.setTextColor(C_TEXT);
        modelTitle.setTextSize(13);
        modelTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams modelTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modelTitleLp.topMargin = dp(12);
        card.addView(modelTitle, modelTitleLp);

        LinearLayout modelRow = new LinearLayout(this);
        modelRow.setOrientation(LinearLayout.HORIZONTAL);
        modelRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams modelRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modelRowLp.topMargin = dp(6);
        card.addView(modelRow, modelRowLp);

        TextView modelPill = new TextView(this);
        modelPill.setText("● ILCE-7RM3A");
        modelPill.setTextSize(13);
        modelPill.setTextColor(0xFFFFFFFF);
        modelPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        modelPill.setGravity(Gravity.CENTER);
        modelPill.setPadding(dp(10), dp(7), dp(10), dp(8));
        modelPill.setBackground(rounded(C_RED, 3f, C_INK, 1.6f));
        modelRow.addView(modelPill);

        TextView modelHint = new TextView(this);
        modelHint.setText("本版只支持 A7R3A");
        modelHint.setTextColor(C_MUTED);
        modelHint.setTextSize(11.5f);
        LinearLayout.LayoutParams modelHintLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        modelHintLp.leftMargin = dp(8);
        modelRow.addView(modelHint, modelHintLp);

        // ---- SO / KO 来源：内置 / GitHub / 本地 ---------------------------
        TextView assetTitle = new TextView(this);
        assetTitle.setText("SO / KO 来源");
        assetTitle.setTextColor(C_TEXT);
        assetTitle.setTextSize(13);
        assetTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams assetTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        assetTitleLp.topMargin = dp(12);
        card.addView(assetTitle, assetTitleLp);

        LinearLayout assetRow = new LinearLayout(this);
        assetRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams assetRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        assetRowLp.topMargin = dp(6);
        card.addView(assetRow, assetRowLp);

        final String[] assetKeys = {"builtin", "github", "local"};
        final String[] assetNames = {"内置", "GitHub", "本地"};
        mAssetPills = new TextView[assetKeys.length];
        for (int i = 0; i < assetKeys.length; i++) {
            final String key = assetKeys[i];
            TextView pill = new TextView(this);
            pill.setTextSize(13);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(10), dp(7), dp(10), dp(8));
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) {
                plp.leftMargin = dp(6);
            }
            pill.setOnClickListener(v -> onAssetSourcePicked(key));
            assetRow.addView(pill, plp);
            mAssetPills[i] = pill;
        }
        paintAssetPills();

        mAssetStatus = new TextView(this);
        mAssetStatus.setTextSize(11.5f);
        mAssetStatus.setTextColor(C_MUTED);
        mAssetStatus.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams assetStatusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        assetStatusLp.topMargin = dp(8);
        card.addView(mAssetStatus, assetStatusLp);

        LinearLayout assetBtns = new LinearLayout(this);
        assetBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams assetBtnsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        assetBtnsLp.topMargin = dp(8);
        card.addView(assetBtns, assetBtnsLp);
        final String[] btnTexts = {"GitHub 同步", "选 SO", "选 KO", "恢复内置"};
        final Runnable[] btnRuns = {
                this::startGithubSync,
                () -> pickAsset(true),
                () -> pickAsset(false),
                this::resetAssets,
        };
        for (int i = 0; i < btnTexts.length; i++) {
            TextView b = assetButton(btnTexts[i], btnRuns[i]);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) {
                blp.leftMargin = dp(5);
            }
            assetBtns.addView(b, blp);
        }
        refreshAssetStatus();

        TextView go = new TextView(this);
        go.setText("一键注入  ▶");
        go.setTextColor(0xFFFFFFFF);
        go.setTextSize(18);
        go.setLetterSpacing(0.08f);
        go.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(14), dp(16), dp(14), dp(18));
        InkUi.JaggedBox goBox = new InkUi.JaggedBox(mD);
        goBox.fill = C_RED;
        goBox.borderColor = C_INK;
        goBox.shadowDp = 6.5f;
        goBox.borderDp = 3f;
        goBox.jitterDp = 2.8f;
        goBox.seed = 41;
        go.setBackground(goBox);
        go.setClickable(true);
        go.setFocusable(true);
        InkUi.bounce(go);
        go.setOnClickListener(v -> startInject(lutBox.isChecked()));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(18);
        btnLp.rightMargin = dp(4);
        card.addView(go, btnLp);

        TextView quit = new TextView(this);
        quit.setText("退出插件");
        quit.setTextColor(C_INK);
        quit.setTextSize(15);
        quit.setLetterSpacing(0.08f);
        quit.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        quit.setGravity(Gravity.CENTER);
        quit.setPadding(dp(12), dp(14), dp(12), dp(16));
        InkUi.JaggedBox quitBox = new InkUi.JaggedBox(mD);
        quitBox.fill = 0xFFFFFFFF;
        quitBox.shadowDp = 4.5f;
        quitBox.borderDp = 2.6f;
        quitBox.jitterDp = 3f;
        quitBox.seed = 41;
        quit.setBackground(quitBox);
        quit.setClickable(true);
        quit.setFocusable(true);
        InkUi.bounce(quit);
        quit.setOnClickListener(v -> startQuit());
        LinearLayout.LayoutParams quitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quitLp.topMargin = dp(12);
        quitLp.rightMargin = dp(4);
        card.addView(quit, quitLp);

        body.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout logPanel = buildLogPanel(false);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        logLp.topMargin = dp(20);
        body.addView(logPanel, logLp);

        page.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.postDelayed(() -> {
            moreBtn.setOnClickListener(toggleDesc);
            lutMore.setOnClickListener(toggleLut);
        }, 450);
        page.post(() -> InkUi.staggerIn(body, 60));
        return page;
    }
    private LinearLayout buildInjectHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(20), dp(18), dp(6));
        header.setBackground(new android.graphics.drawable.LayerDrawable(new Drawable[]{new android.graphics.drawable.ColorDrawable(C_BG), new InkUi.Halftone(mD)}));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = backButton();
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView titleRed = new TextView(this);
        titleRed.setText("注入");
        titleRed.setTextColor(C_RED);
        titleRed.setTextSize(30);
        titleRed.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        titleRed.setIncludeFontPadding(false);
        titleRed.setTranslationX(dp(5));
        titleRed.setTranslationY(dp(5));

        TextView title = new TextView(this);
        title.setText("注入");
        title.setTextColor(C_INK);
        title.setTextSize(30);
        title.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        title.setIncludeFontPadding(false);

        FrameLayout titleStack = new FrameLayout(this);
        titleStack.setClipChildren(false);
        titleStack.addView(titleRed);
        titleStack.addView(title);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(8);
        top.addView(titleStack, titleLp);

        mInjectStatus = statusPill();
        top.addView(mInjectStatus);
        header.addView(top);

        View rule = new View(this);
        rule.setBackgroundColor(C_RED);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        ruleLp.topMargin = dp(8);
        header.addView(rule, ruleLp);

        View ruleInk = new View(this);
        ruleInk.setBackgroundColor(C_INK);
        LinearLayout.LayoutParams ruleInkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        ruleInkLp.topMargin = dp(2);
        header.addView(ruleInk, ruleInkLp);

        TextView sub = new TextView(this);
        sub.setText("全在本应用内完成，无需电脑");
        sub.setTextColor(C_MUTED);
        sub.setTextSize(11.5f);
        sub.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(7);
        header.addView(sub, subLp);
        return header;
    }

    private View buildPhotoPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0x00000000);
        page.addView(buildPhotoHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(2), dp(18), dp(12));
        InkUi.Shards pBed = new InkUi.Shards(mD);
        pBed.seed = 47;
        pBed.count = 10;
        pBed.minSizeDp = 20f;
        pBed.maxSizeDp = 46f;

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusCard.setPadding(dp(12), dp(12), dp(18), dp(16));
        InkUi.JaggedBox sBox = new InkUi.JaggedBox(mD);
        sBox.fill = C_CARD;
        sBox.shadowDp = 3.5f;
        sBox.jitterDp = 2.8f;
        sBox.seed = 73;

        InkUi.JaggedBox sUnder = new InkUi.JaggedBox(mD);
        sUnder.fill = C_RED;
        sUnder.borderColor = C_INK;
        sUnder.borderDp = 2.2f;
        sUnder.shadowDp = 0f;
        sUnder.jitterDp = 4.2f;
        sUnder.seed = 74;
        android.graphics.drawable.Drawable[] sLayers = {sUnder, sBox};
        android.graphics.drawable.LayerDrawable sStack =
                new android.graphics.drawable.LayerDrawable(sLayers);
        sStack.setLayerInset(1, 0, 0, dp(9), dp(9));
        statusCard.setBackground(sBox);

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
        InkUi.JaggedBox gBox = new InkUi.JaggedBox(mD);
        gBox.fill = C_CARD;
        gBox.shadowDp = 5f;
        gBox.jitterDp = 2.8f;
        gBox.seed = 89;

        InkUi.JaggedBox gUnder = new InkUi.JaggedBox(mD);
        gUnder.fill = C_RED;
        gUnder.borderColor = C_INK;
        gUnder.borderDp = 2.4f;
        gUnder.shadowDp = 0f;
        gUnder.jitterDp = 5.0f;
        gUnder.seed = 90;
        android.graphics.drawable.Drawable[] gLayers = {gUnder, gBox};
        android.graphics.drawable.LayerDrawable gStack =
                new android.graphics.drawable.LayerDrawable(gLayers);
        gStack.setLayerInset(1, dp(11), dp(11), 0, 0);
        group.setBackground(gBox);
        group.setPadding(0, 0, dp(7), dp(7));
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
        section.addView(sectionLabelTorn("相机照片", 93));
        View sectionSpacer = new View(this);
        section.addView(sectionSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        mPhotoCount = new TextView(this);
        mPhotoCount.setText("0 张");
        mPhotoCount.setTextColor(C_INK);
        mPhotoCount.setTextSize(10);
        mPhotoCount.setPadding(dp(9), dp(5), dp(11), dp(7));
        InkUi.TornBox cplate = new InkUi.TornBox(mD);
        cplate.fill = C_RED;
        cplate.ink = C_INK;
        cplate.borderDp = 2f;
        cplate.stepDp = 6f;
        cplate.depthDp = 2f;
        cplate.seed = 95;
        mPhotoCount.setBackground(cplate);
        mPhotoCount.setTextColor(0xFFFFFFFF);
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
        InkUi.TornBox torn = new InkUi.TornBox(mD);
        torn.fill = 0xFFFCFAF3;
        torn.borderDp = 3.5f;
        torn.stepDp = 11f;
        torn.depthDp = 5.5f;
        torn.seed = 77;
        InkUi.Halftone tornDots = new InkUi.Halftone(mD);
        tornDots.spacingDp = 7.5f;
        tornDots.radiusDp = 1.6f;
        tornDots.color = 0x205C1A82;
        empty.setBackground(new android.graphics.drawable.LayerDrawable(
                new Drawable[]{new android.graphics.drawable.ColorDrawable(C_BG), torn, tornDots}));

        InkUi.P5Star emptyStar = new InkUi.P5Star(mD);
        emptyStar.rim = C_RED;
        emptyStar.core = 0x005C1A82;
        emptyStar.rimDp = 5f;
        emptyStar.innerRatio = 0.45f;
        View starView = new View(this);
        starView.setBackground(emptyStar);
        LinearLayout.LayoutParams starLp = new LinearLayout.LayoutParams(dp(86), dp(86));
        starLp.bottomMargin = dp(2);
        empty.addView(starView, starLp);

        TextView noFrames = new TextView(this);
        noFrames.setText("NO FRAMES");
        noFrames.setTextColor(C_RED);
        noFrames.setTextSize(9);
        noFrames.setLetterSpacing(0.34f);
        noFrames.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        noFrames.setRotation(-7f);
        LinearLayout.LayoutParams nfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nfLp.bottomMargin = dp(7);
        empty.addView(noFrames, nfLp);

        TextView emptyTitle = new TextView(this);
        emptyTitle.setText("还没有照片");
        emptyTitle.setTextColor(C_INK);
        emptyTitle.setTextSize(17);
        emptyTitle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle);
        TextView emptySub = new TextView(this);
        emptySub.setText("连接相机后点上方「从相机导入照片」");
        emptySub.setTextColor(C_MUTED);
        emptySub.setTextSize(12);
        emptySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams emptySubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptySubLp.topMargin = dp(6);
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
        header.setPadding(dp(16), dp(20), dp(18), dp(6));
        header.setBackground(new android.graphics.drawable.LayerDrawable(new Drawable[]{new android.graphics.drawable.ColorDrawable(C_BG), new InkUi.Halftone(mD)}));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = backButton();
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView titleRedP = new TextView(this);
        titleRedP.setText("照片");
        titleRedP.setTextColor(C_RED);
        titleRedP.setTextSize(30);
        titleRedP.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        titleRedP.setIncludeFontPadding(false);
        titleRedP.setTranslationX(dp(5));
        titleRedP.setTranslationY(dp(5));

        TextView title = new TextView(this);
        title.setText("照片");
        title.setTextColor(C_INK);
        title.setTextSize(30);
        title.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        title.setIncludeFontPadding(false);

        FrameLayout titleStackP = new FrameLayout(this);
        titleStackP.setClipChildren(false);
        titleStackP.addView(titleRedP);
        titleStackP.addView(title);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(8);
        top.addView(titleStackP, titleLp);

        mExportAll = new TextView(this);
        mExportAll.setText("全部导出");
        mExportAll.setTextColor(C_INK);
        mExportAll.setTextSize(11);
        mExportAll.setLetterSpacing(0.08f);
        mExportAll.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        mExportAll.setGravity(Gravity.CENTER);
        mExportAll.setPadding(dp(11), dp(7), dp(11), dp(8));
        InkUi.InkBox eBox = new InkUi.InkBox(mD);
        eBox.fill = 0xFFFFFFFF;
        eBox.shadowDp = 3f;
        mExportAll.setBackground(eBox);
        mExportAll.setAlpha(0.35f);
        mExportAll.setEnabled(false);
        InkUi.bounce(mExportAll);
        mExportAll.setOnClickListener(v -> {
            if (!mPhotos.isEmpty()) {
                exportPhotos(new ArrayList<>(mPhotos));
            }
        });
        top.addView(mExportAll);
        header.addView(top);

        View rule = new View(this);
        rule.setBackgroundColor(C_RED);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        ruleLp.topMargin = dp(8);
        header.addView(rule, ruleLp);

        View ruleInk = new View(this);
        ruleInk.setBackgroundColor(C_INK);
        LinearLayout.LayoutParams ruleInkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        ruleInkLp.topMargin = dp(2);
        header.addView(ruleInk, ruleInkLp);

        TextView sub = new TextView(this);
        sub.setText("相机照片预览与单张保存");
        sub.setTextColor(C_MUTED);
        sub.setTextSize(11.5f);
        sub.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(7);
        header.addView(sub, subLp);
        return header;
    }

    private TextView backButton() {
        TextView back = new TextView(this);
        back.setText("◀");
        back.setTextColor(C_INK);
        back.setTextSize(15);
        back.setIncludeFontPadding(false);
        back.setGravity(Gravity.CENTER);
        InkUi.InkBox box = new InkUi.InkBox(mD);
        box.fill = 0xFFFFFFFF;
        box.shadowDp = 3.5f;
        box.radiusDp = 2f;
        back.setBackground(box);
        back.setClickable(true);
        back.setFocusable(true);
        InkUi.bounce(back);
        back.setOnClickListener(v -> showPage(PAGE_MAIN));
        return back;
    }

    private TextView statusPill() {
        TextView pill = new TextView(this);
        pill.setTextSize(10);
        pill.setLetterSpacing(0.14f);
        pill.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(11), dp(6), dp(11), dp(7));
        pill.setText("SCANNING");
        pill.setTextColor(0xFFFFFFFF);
        pill.setBackground(rounded(C_INK, 1, 0, 0));
        return pill;
    }

    private LinearLayout buildLogPanel(boolean photo) {
        LinearLayout logPanel = new LinearLayout(this);
        logPanel.setOrientation(LinearLayout.VERTICAL);
        InkUi.InkBox box = new InkUi.InkBox(mD);
        box.fill = 0xFFFFFFFF;
        box.shadowDp = 4.5f;
        logPanel.setBackground(box);
        logPanel.setPadding(0, 0, dp(7), dp(7));

        LinearLayout logHeader = new LinearLayout(this);
        logHeader.setOrientation(LinearLayout.HORIZONTAL);
        logHeader.setGravity(Gravity.CENTER_VERTICAL);
        logHeader.setPadding(dp(12), dp(9), dp(6), dp(9));

        View liveDot = new View(this);
        liveDot.setBackground(rounded(C_INK, 1, 0, 0));
        logHeader.addView(liveDot, new LinearLayout.LayoutParams(dp(7), dp(7)));

        TextView logTitle = new TextView(this);
        logTitle.setText("运行日志 / LOG");
        logTitle.setTextColor(C_INK);
        logTitle.setTextSize(10);
        logTitle.setLetterSpacing(0.1f);
        logTitle.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        LinearLayout.LayoutParams logTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        logTitleLp.leftMargin = dp(7);
        logHeader.addView(logTitle, logTitleLp);

        View headerSpacer = new View(this);
        logHeader.addView(headerSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(C_INK);
        clear.setTextSize(10);
        clear.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(dp(10), dp(5), dp(10), dp(6));
        clear.setBackground(rounded(0x00000000, 1, C_INK, 1));
        InkUi.bounce(clear);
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
        divider.setBackgroundColor(C_INK);
        logPanel.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1.5f))));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setPadding(dp(12), dp(8), dp(10), dp(8));

        TextView log = new TextView(this);
        log.setTextColor(C_LOG);
        log.setTextSize(10);
        log.setTypeface(Typeface.MONOSPACE);
        log.setLineSpacing(dp(2.5f), 1f);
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
        View out = mPage == PAGE_MAIN ? mMainPage
                : (mPage == PAGE_INJECT ? mInjectPage : mPhotoPage);
        View in = page == PAGE_MAIN ? mMainPage
                : (page == PAGE_INJECT ? mInjectPage : mPhotoPage);
        mPage = page;
        if (in == null) {
            return;
        }
        InkUi.swapPage(out == in ? null : out, in);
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
        label.setTextColor(C_INK);
        label.setTextSize(10);
        label.setLetterSpacing(0.16f);
        label.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        label.setPadding(dp(9), dp(6), dp(11), dp(8));
        label.setRotation(-0.8f);
        android.graphics.drawable.GradientDrawable plate =
                new android.graphics.drawable.GradientDrawable();
        plate.setColor(0xFFFFFFFF);
        plate.setStroke(dp(2), C_INK);
        label.setBackground(plate);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        lp.topMargin = dp(4);
        label.setLayoutParams(lp);
        return label;
    }

    private TextView sectionLabelTorn(String cn, int seed) {
        TextView label = new TextView(this);
        label.setText(cn);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(10);
        label.setLetterSpacing(0.16f);
        label.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        label.setPadding(dp(10), dp(6), dp(12), dp(8));
        label.setRotation(-1.8f);
        InkUi.TornBox plate = new InkUi.TornBox(mD);
        plate.fill = C_RED;
        plate.ink = C_INK;
        plate.borderDp = 2f;
        plate.stepDp = 6f;
        plate.depthDp = 2f;
        plate.seed = seed;
        label.setBackground(plate);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        lp.topMargin = dp(4);
        label.setLayoutParams(lp);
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
            line.setBackgroundColor(C_INK);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            lineLp.leftMargin = dp(58);
            lineLp.rightMargin = dp(7);
            parent.addView(line, lineLp);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(14), dp(11), dp(10), dp(11));
        row.setBackground(rounded(0x00000000, 0, 0, 0));
        row.setClickable(true);
        row.setFocusable(true);
        InkUi.bounce(row);
        row.setOnClickListener(v -> action.run());

        TextView badge = new TextView(this);
        badge.setText(badgeText);
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(13);
        badge.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(C_INK, 1, 0, 0));
        row.addView(badge, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = dp(13);
        row.addView(textBox, textLp);

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(C_TEXT);
        name.setTextSize(15);
        name.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        name.setIncludeFontPadding(false);
        textBox.addView(name);

        TextView desc = new TextView(this);
        desc.setText(subtitle);
        desc.setTextColor(C_MUTED);
        desc.setTextSize(11);
        desc.setIncludeFontPadding(false);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(3);
        textBox.addView(desc, descLp);

        TextView arrow = new TextView(this);
        arrow.setText("▶");
        arrow.setTextColor(C_INK);
        arrow.setTextSize(11);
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
                mInjectPage.postDelayed(() -> startInject(false), 600);
            }
        } else if ("quit".equals(startPage)) {
            showPage(PAGE_INJECT);
            if (intent.getBooleanExtra("autostart", false)) {
                mInjectPage.postDelayed(this::startQuit, 600);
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
        if (requestCode == REQ_PICK_SO || requestCode == REQ_PICK_KO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importAsset(data.getData(), requestCode == REQ_PICK_SO);
            }
            return;
        }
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
            mExportAll.setAlpha(photos.isEmpty() ? 0.35f : 1f);
            mExportAll.setTextColor(C_INK);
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
        int lum = (((fill >> 16) & 0xFF) * 77 + ((fill >> 8) & 0xFF) * 151
                + (fill & 0xFF) * 28) >> 8;
        boolean solid = lum < 110;
        String t = text == null ? "" : text;
        boolean hot = t.startsWith("READY") || t.contains("已连接") || t.contains("运行中");
        view.setText(text);
        view.setTextColor((solid || hot) ? 0xFFFFFFFF : C_INK);
        view.setBackground(rounded(hot ? C_RED : (solid ? C_INK : 0xFFFFFFF0),
                1, C_INK, 1.4f));
        InkUi.pop(view);
    }

    private int dp(float v) {
        return (int) (v * mD + 0.5f);
    }

    private void paintModelPill(TextView pill, String key, String name) {
        boolean on = key.equals(mModel);
        pill.setText(on ? ("● " + name) : name);
        pill.setTextColor(on ? 0xFFFFFFFF : C_TEXT);
        pill.setBackground(on
                ? rounded(C_RED, 3f, C_INK, 1.6f)
                : rounded(0x00000000, 3f, C_INK, 1.2f));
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

    // ------------------------------------------------------ local python runner

    private void startInject(boolean withLut) {
        runStep(true, withLut);
    }

    private void startQuit() {
        runStep(false, false);
    }

    /**
     * 完整链路：解压运行时 -> 找相机 -> (Mass Storage 时先切 Service Mode) -> 跑 m2/quit。
     * 全程在后台线程；USB fd 由 UsbBridge 打开并清掉 FD_CLOEXEC，python 子进程直接继承。
     */
    private void runStep(boolean inject, boolean withLut) {
        if (mInjectRunning) {
            log("上一轮还没结束，等它退出再点。");
            return;
        }
        mInjectRunning = true;
        setInjectPill("准备中", C_BLUE);
        new Thread(() -> {
            UsbBridge bridge = new UsbBridge(MainActivity.this);
            try {
                PythonRuntime.ensure(MainActivity.this, this::log);

                if (!bridge.available()) {
                    log("!! 系统没有 USB 服务");
                    setInjectPill("失败", 0xFFFF3B30);
                    return;
                }
                UsbBridge.LOGGER = this::log;
                log("Sony 设备：" + (bridge.describe().isEmpty() ? "未发现" : bridge.describe()));

                UsbDevice dev = bridge.findCamera();
                if (dev == null) {
                    log("!! 没找到相机：确认 OTG 已插、相机 USB 连接设为 Mass Storage");
                    setInjectPill("未连接", 0xFFFF3B30);
                    return;
                }

                if (UsbBridge.isMsc(dev)) {
                    if (!inject) {
                        log("相机在 Mass Storage 模式，插件本来就没在跑。");
                        setInjectPill("无需退出", C_GREEN);
                        return;
                    }
                    setInjectPill("切换模式", C_BLUE);
                    int fd = bridge.open(dev, 60000);
                    if (fd < 0) {
                        log("!! 相机授权被拒绝或打开失败");
                        setInjectPill("失败", 0xFFFF3B30);
                        return;
                    }
                    log(">>> m1_switch.py（Mass Storage -> Service Mode）");
                    int rc = PythonRuntime.run(MainActivity.this, "m1_switch.py", bridge.descriptor(),
                            false, 180, this::log);
                    bridge.close();
                    if (rc != 0) {
                        log("!! 切换失败 rc=" + rc);
                        setInjectPill("失败", 0xFFFF3B30);
                        return;
                    }
                    setInjectPill("等待重枚举", C_BLUE);
                    dev = bridge.waitForService(30000);
                    if (dev == null) {
                        log("!! 相机没回到 Service Mode，拔插一次再试");
                        setInjectPill("失败", 0xFFFF3B30);
                        return;
                    }
                }

                int fd = bridge.open(dev, 60000);
                if (fd < 0) {
                    log("!! 打开 Service Mode 设备失败");
                    setInjectPill("失败", 0xFFFF3B30);
                    return;
                }
                String script = inject ? "m2_deploy.py" : "quit.py";
                setInjectPill(inject ? "注入中" : "退出中", C_BLUE);
                log(">>> " + script);
                java.util.List<String> extraArgs = new java.util.ArrayList<>();
                if (inject) {
                    // 本 APK 只支持 A7R3A，机型不再可选。
                    extraArgs.add("--model");
                    extraArgs.add("A7R3A");
                }
                int rc = PythonRuntime.run(MainActivity.this, script, bridge.descriptor(),
                        withLut, 900, this::log, extraArgs);
                bridge.close();
                if (rc == 0) {
                    setInjectPill(inject ? "注入完成" : "已退出", C_GREEN);
                    log(inject ? "[OK] 相机按 MENU -> 第 7 个标签" : "[OK] 插件已停用，菜单已还原；重启相机可彻底清除");
                } else {
                    setInjectPill("失败 rc=" + rc, 0xFFFF3B30);
                    log("!! " + script + " 退出码 " + rc);
                }
            } catch (Throwable t) {
                log("!! " + t);
                setInjectPill("异常", 0xFFFF3B30);
            } finally {
                bridge.close();
                mInjectRunning = false;
            }
        }, "a7r3-inject").start();
    }

    // ------------------------------------------------------ SO / KO source

    private TextView assetButton(String text, Runnable onClick) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(11.5f);
        b.setTextColor(C_INK);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(4), dp(7), dp(4), dp(8));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(rounded(0x00000000, 3f, C_INK, 1.2f));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private void paintAssetPills() {
        if (mAssetPills == null) {
            return;
        }
        final String[] keys = {"builtin", "github", "local"};
        final String[] names = {"内置", "GitHub", "本地"};
        for (int i = 0; i < mAssetPills.length && i < keys.length; i++) {
            boolean on = keys[i].equals(mAssetSource);
            mAssetPills[i].setText(on ? ("● " + names[i]) : names[i]);
            mAssetPills[i].setTextColor(on ? 0xFFFFFFFF : C_TEXT);
            mAssetPills[i].setBackground(on ? rounded(C_RED, 3f, C_INK, 1.6f)
                    : rounded(0x00000000, 3f, C_INK, 1.2f));
        }
    }

    private void setAssetSource(String key) {
        mAssetSource = key;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_ASSET_SOURCE, key).apply();
        paintAssetPills();
    }

    private void onAssetSourcePicked(String key) {
        if ("builtin".equals(key)) {
            resetAssets();
            return;
        }
        setAssetSource(key);
        if ("github".equals(key)) {
            startGithubSync();
        } else {
            pickAsset(true);
        }
    }

    private void resetAssets() {
        AssetStore.clear(this);
        setAssetSource("builtin");
        refreshAssetStatus();
        log("[*] SO / KO 已切回内置（随 APK 打包）");
    }

    private void refreshAssetStatus() {
        if (mAssetStatus != null) {
            mAssetStatus.setText(AssetStore.describe(this));
        }
    }

    private void startGithubSync() {
        if (mInjectRunning) {
            log("注入进行中，稍后再同步。");
            return;
        }
        setInjectPill("同步中", C_BLUE);
        if (mAssetStatus != null) {
            mAssetStatus.setText("正在从 GitHub 同步最新 SO / KO…");
        }
        new Thread(() -> {
            try {
                final String tag = AssetStore.syncFromGitHub(MainActivity.this, this::log);
                runOnUiThread(() -> {
                    setAssetSource("github");
                    refreshAssetStatus();
                    setInjectPill("就绪", C_GREEN);
                    log("[+] SO / KO 已同步: " + tag + " · "
                            + AssetStore.describe(MainActivity.this));
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    refreshAssetStatus();
                    setInjectPill("同步失败", 0xFFFF3B30);
                    log("!! GitHub 同步失败: " + t);
                });
            }
        }, "a7r3-gh-sync").start();
    }

    private void pickAsset(boolean isSo) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, isSo ? REQ_PICK_SO : REQ_PICK_KO);
        } catch (Throwable t) {
            log("!! 打不开文件选择器: " + t);
        }
    }

    private void importAsset(Uri uri, boolean isSo) {
        if (mAssetStatus != null) {
            mAssetStatus.setText("正在导入…");
        }
        new Thread(() -> {
            try {
                AssetStore.importUri(MainActivity.this, uri, isSo, this::log);
                runOnUiThread(() -> {
                    setAssetSource("local");
                    refreshAssetStatus();
                    log("[+] 当前 SO / KO：" + AssetStore.describe(MainActivity.this));
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    refreshAssetStatus();
                    log("!! 导入失败: " + t);
                });
            }
        }, "a7r3-asset").start();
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
