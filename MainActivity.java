package com.decompiler.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import jadx.api.JadxArgs;
import jadx.api.JadxDecompiler;
import jadx.api.impl.NoOpCodeCache;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {

    static final int BG = 0xFF0B1220, CARD = 0xFF151E32, CARD2 = 0xFF1B2640;
    static final int ACC = 0xFF22D3EE, ACC2 = 0xFF6366F1, OK = 0xFF34D399, BAD = 0xFFF87171;
    static final int TXT = 0xFFE5E7EB, MUTED = 0xFF94A3B8, AMBER = 0xFFF59E0B;

    static final String FOLDER = "Kouamé compilé";

    static final String[] STAGES = {
            "Analyse de l'APK",
            "Décompilation du code",
            "Compression en ZIP",
            "Enregistrement dans Kouamé compilé"
    };

    static final String[] STAGE_SHORT = {"Analyse", "Décompilation", "Compression", "Enregistrement"};
    // part de chaque étape dans l'anneau global
    static final float[] STAGE_START = {0f, 0.08f, 0.85f, 0.97f};
    static final float[] STAGE_END = {0.08f, 0.85f, 0.97f, 1f};

    /** Petite barre de progression façon "téléchargement". */
    static class MiniBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value = 0f, phase = 0f;
        private boolean indet = false;
        private int solid = 0;

        MiniBar(Context c) { super(c); }

        void set(float v) {
            value = Math.max(0f, Math.min(1f, v));
            indet = false;
            invalidate();
        }

        void setIndeterminate(boolean b) { indet = b; invalidate(); }

        void setSolid(int color) { solid = color; invalidate(); }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = h / 2f;
            p.setShader(null);
            p.setColor(0xFF0F172A);
            r.set(0, 0, w, h);
            c.drawRoundRect(r, rad, rad, p);
            if (solid != 0) p.setColor(solid);
            else p.setShader(new LinearGradient(0, 0, Math.max(1f, w), 0, ACC2, ACC, Shader.TileMode.CLAMP));
            if (indet) {
                float seg = w * 0.35f;
                float x = (w + seg) * phase - seg;
                r.set(Math.max(0f, x), 0, Math.min(w, x + seg), h);
                if (r.right > r.left) c.drawRoundRect(r, rad, rad, p);
                phase += 0.012f;
                if (phase > 1f) phase = 0f;
                postInvalidateOnAnimation();
            } else if (value > 0f) {
                r.set(0, 0, Math.max(h, w * value), h);
                c.drawRoundRect(r, rad, rad, p);
            }
        }
    }

    static class AppItem {
        String name, pkg, apk, sizeText;
        boolean system;
        Drawable icon;
    }

    static class Holder {
        ImageView icon;
        TextView name, pkg, size, badge, btn;
        View stripe;
    }

    static class Cancelled extends RuntimeException {
        Cancelled() { super("Annulé"); }
    }

    private final List<AppItem> all = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private BaseAdapter adapter;
    private TextView countTv, emptyTv;
    private final TextView[] chips = new TextView[3];
    private int mode = 0;
    private String query = "";

    // overlay de progression
    private FrameLayout overlay;
    private ImageView ovIcon;
    private TextView ovName, ovPkg, ovStatus, btnCancel, btnOpen, btnShare;
    private RingView ring;
    private final TextView[] stageViews = new TextView[4];
    private final TextView[] stagePct = new TextView[4];
    private final TextView[] stageDetail = new TextView[4];
    private final MiniBar[] stageBars = new MiniBar[4];
    private int curStage = 0;
    private volatile boolean fastMode = true;
    private volatile String currentPkg = "";

    static final String[] LIB_PREFIXES = {
            "android.", "androidx.", "kotlin.", "kotlinx.", "java.", "javax.", "j$.", "com.android.",
            "com.google.", "com.facebook.", "com.squareup.", "okhttp3.", "okio.", "retrofit2.",
            "io.reactivex.", "rx.", "org.apache.", "org.jetbrains.", "org.intellij.", "org.json.",
            "org.slf4j.", "org.bouncycastle.", "org.greenrobot.", "org.chromium.", "org.conscrypt.",
            "com.bumptech.", "com.fasterxml.", "com.airbnb.", "com.unity3d.", "com.applovin.",
            "com.ironsource.", "com.mbridge.", "com.vungle.", "com.chartboost.", "com.adcolony.",
            "com.inmobi.", "com.startapp.", "com.appsflyer.", "com.adjust.", "com.amazon.",
            "io.sentry.", "io.grpc.", "io.netty.", "dagger.", "butterknife.", "coil.", "com.bytedance.",
            "com.pangle.", "com.tencent.", "com.huawei.", "com.mopub.", "com.moloco.", "com.smaato.",
            "com.fyber.", "com.my.target.", "com.yandex.", "com.criteo.", "net.pubnative."
    };

    private static boolean isLib(String cls, String appPkg) {
        if (appPkg != null && !appPkg.isEmpty() && cls.startsWith(appPkg + ".")) return false;
        for (String p : LIB_PREFIXES) if (cls.startsWith(p)) return true;
        return false;
    }
    private volatile long lastUi = 0;

    // progression "rampante" pour les étapes sans callback (chargement jadx)
    private int creepStage = -1;
    private float creepP, creepTo;
    private String creepDetail;
    private long creepT0;
    private final Runnable creepTick = new Runnable() {
        @Override public void run() {
            if (creepStage < 0) return;
            creepP += (creepTo - creepP) * 0.01f;
            Runtime rt = Runtime.getRuntime();
            long used = (rt.totalMemory() - rt.freeMemory()) >> 20;
            long max = rt.maxMemory() >> 20;
            String d = creepDetail + "\nÉcoulé : " + fmtDur((SystemClock.uptimeMillis() - creepT0) / 1000)
                    + " · Mémoire : " + used + " / " + max + " Mo";
            if (used > max * 0.92) d += "\n⚠ Mémoire presque saturée : application très volumineuse";
            updateStage(creepStage, creepP, d);
            ui.postDelayed(this, 500);
        }
    };

    private volatile boolean busy = false;
    private volatile boolean cancelled = false;
    private Thread worker;
    private Uri resultUri;

    // ------------------------------------------------------------------ UI helpers

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView tv(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    private void pressFx(View v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                x.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                x.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            return false;
        });
    }

    private TextView pill(String text, int c1, int c2, float textSp) {
        TextView t = tv(text, textSp, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{c1, c2});
        g.setCornerRadius(dp(24));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), g, round(0xFFFFFFFF, 24)));
        t.setClickable(true);
        pressFx(t);
        return t;
    }

    // ------------------------------------------------------------------ onCreate

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF1E3A8A);
        getWindow().setNavigationBarColor(BG);

        FrameLayout main = new FrameLayout(this);
        main.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // ----- en-tête
        HeaderView header = new HeaderView(this, dp(28));
        header.setPadding(dp(20), dp(22), dp(20), dp(26));
        TextView title = tv("Décompileur", 28, 0xFFFFFFFF, true);
        TextView sub = tv("Choisissez une application et récupérez son code source", 13, 0xCCFFFFFF, false);
        sub.setPadding(0, dp(4), 0, 0);
        countTv = tv("Chargement…", 12, 0xFFFFFFFF, true);
        countTv.setBackground(round(0x33FFFFFF, 14));
        countTv.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.topMargin = dp(12);
        header.addView(title);
        header.addView(sub);
        header.addView(countTv, clp);
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // ----- corps
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(14), dp(12), 0);

        EditText search = new EditText(this);
        search.setHint("🔍  Rechercher une application…");
        search.setHintTextColor(MUTED);
        search.setTextColor(TXT);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackground(round(CARD, 16));
        search.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.leftMargin = dp(2);
        slp.rightMargin = dp(2);
        body.addView(search, slp);

        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(2), dp(10), 0, dp(6));
        String[] chipNames = {"Toutes", "Installées", "Système"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView c = tv(chipNames[i], 12, MUTED, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(16), dp(7), dp(16), dp(7));
            c.setClickable(true);
            pressFx(c);
            c.setOnClickListener(v -> {
                mode = idx;
                refreshChips();
                applyFilter();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            chipRow.addView(c, lp);
            chips[i] = c;
        }
        refreshChips();
        body.addView(chipRow);

        FrameLayout listHolder = new FrameLayout(this);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        emptyTv = tv("Aucune application trouvée", 14, MUTED, false);
        emptyTv.setGravity(Gravity.CENTER);
        listHolder.addView(list, new FrameLayout.LayoutParams(-1, -1));
        listHolder.addView(emptyTv, new FrameLayout.LayoutParams(-1, -1));
        list.setEmptyView(emptyTv);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int pos, View cv, ViewGroup parent) {
                if (cv == null) {
                    cv = buildRow();
                    cv.setAlpha(0f);
                    cv.animate().alpha(1f).setDuration(260).start();
                }
                Holder h = (Holder) cv.getTag();
                final AppItem a = shown.get(pos);
                h.icon.setImageDrawable(a.icon);
                h.name.setText(a.name);
                h.pkg.setText(a.pkg);
                h.size.setText(a.sizeText);
                int col = a.system ? AMBER : ACC;
                ((GradientDrawable) h.stripe.getBackground()).setColor(col);
                h.badge.setText(a.system ? "SYSTÈME" : "INSTALLÉE");
                h.badge.setTextColor(col);
                h.badge.setBackground(round((col & 0x00FFFFFF) | 0x26000000, 8));
                h.btn.setOnClickListener(v -> confirm(a));
                return cv;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> confirm(shown.get(pos)));
        body.addView(listHolder, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable e) {
                query = e.toString();
                applyFilter();
            }
        });

        main.addView(root, new FrameLayout.LayoutParams(-1, -1));
        buildOverlay(main);
        setContentView(main);

        // animation d'entrée
        header.setAlpha(0f);
        header.setTranslationY(-dp(30));
        header.animate().alpha(1f).translationY(0f).setDuration(450).start();

        askStorageOnce();
        new Thread(this::loadApps).start();
    }

    private boolean storageOk() {
        return Build.VERSION.SDK_INT >= 29
                || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** À l'ouverture : propose l'enregistrement automatique dans « Kouamé compilé ». */
    private void askStorageOnce() {
        final android.content.SharedPreferences sp = getSharedPreferences("prefs", MODE_PRIVATE);
        if (sp.getBoolean("auto_save", false) && storageOk()) return;
        ui.post(() -> new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Enregistrement automatique")
                .setMessage("Les codes décompilés seront enregistrés automatiquement (en ZIP) dans le dossier « "
                        + FOLDER + " » de Téléchargements.\n\nAutoriser ?")
                .setCancelable(false)
                .setPositiveButton("Autoriser", (d, w) -> {
                    sp.edit().putBoolean("auto_save", true).apply();
                    if (!storageOk()) {
                        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
                    }
                })
                .setNegativeButton("Plus tard", null)
                .show());
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 1 && !storageOk()) {
            Toast.makeText(this, "Sans autorisation, l'enregistrement dans « " + FOLDER + " » est impossible",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void refreshChips() {
        for (int i = 0; i < 3; i++) {
            boolean sel = i == mode;
            chips[i].setTextColor(sel ? 0xFF06202A : MUTED);
            chips[i].setBackground(round(sel ? ACC : CARD2, 20));
        }
    }

    // ------------------------------------------------------------------ ligne de liste

    private View buildRow() {
        Holder h = new Holder();

        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(2), dp(5), dp(2), dp(5));
        wrap.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(round(CARD, 18));
        card.setPadding(dp(10), dp(12), dp(12), dp(12));

        h.stripe = new View(this);
        h.stripe.setBackground(round(ACC, 3));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(4), dp(44));
        slp.rightMargin = dp(10);
        card.addView(h.stripe, slp);

        h.icon = new ImageView(this);
        h.icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(46), dp(46));
        ilp.rightMargin = dp(12);
        card.addView(h.icon, ilp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        h.name = tv("", 15, TXT, true);
        h.name.setSingleLine(true);
        h.name.setEllipsize(TextUtils.TruncateAt.END);
        h.pkg = tv("", 11, MUTED, false);
        h.pkg.setSingleLine(true);
        h.pkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        h.badge = tv("", 9, ACC, true);
        h.badge.setPadding(dp(7), dp(2), dp(7), dp(2));
        h.size = tv("", 11, MUTED, false);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.leftMargin = dp(8);
        meta.addView(h.badge);
        meta.addView(h.size, mlp);
        LinearLayout.LayoutParams mt = new LinearLayout.LayoutParams(-2, -2);
        mt.topMargin = dp(5);
        col.addView(h.name);
        col.addView(h.pkg);
        col.addView(meta, mt);
        card.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

        h.btn = pill("Décompiler", ACC2, ACC, 12);
        h.btn.setPadding(dp(14), dp(9), dp(14), dp(9));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = dp(8);
        card.addView(h.btn, blp);

        wrap.addView(card, new LinearLayout.LayoutParams(-1, -2));
        wrap.setTag(h);
        return wrap;
    }

    // ------------------------------------------------------------------ overlay de progression

    private void buildOverlay(FrameLayout main) {
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xF2070D18);
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(dp(18), dp(18), dp(18), dp(18));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackground(round(CARD, 26));
        panel.setPadding(dp(20), dp(14), dp(20), dp(20));

        View bar = new View(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ACC2, ACC});
        bg.setCornerRadius(dp(3));
        bar.setBackground(bg);
        panel.addView(bar, new LinearLayout.LayoutParams(dp(56), dp(5)));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ovIcon = new ImageView(this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(52), dp(52));
        ilp.rightMargin = dp(12);
        top.addView(ovIcon, ilp);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        ovName = tv("", 17, 0xFFFFFFFF, true);
        ovName.setSingleLine(true);
        ovName.setEllipsize(TextUtils.TruncateAt.END);
        ovPkg = tv("", 11, MUTED, false);
        ovPkg.setSingleLine(true);
        ovPkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        names.addView(ovName);
        names.addView(ovPkg);
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(14);
        panel.addView(top, tlp);

        ring = new RingView(this);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(190), dp(190));
        rlp.topMargin = dp(12);
        panel.addView(ring, rlp);

        LinearLayout stages = new LinearLayout(this);
        stages.setOrientation(LinearLayout.VERTICAL);
        stages.setBackground(round(CARD2, 16));
        stages.setPadding(dp(16), dp(12), dp(16), dp(12));
        for (int i = 0; i < 4; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));

            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            stageViews[i] = tv("", 13, MUTED, false);
            stagePct[i] = tv("", 12, MUTED, true);
            head.addView(stageViews[i], new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(stagePct[i], new LinearLayout.LayoutParams(-2, -2));
            row.addView(head, new LinearLayout.LayoutParams(-1, -2));

            stageBars[i] = new MiniBar(this);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(5));
            blp.topMargin = dp(6);
            row.addView(stageBars[i], blp);

            stageDetail[i] = tv("", 11, MUTED, false);
            stageDetail[i].setVisibility(View.GONE);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
            dlp.topMargin = dp(4);
            row.addView(stageDetail[i], dlp);

            stages.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.topMargin = dp(10);
        panel.addView(stages, stlp);

        ovStatus = tv("", 12, MUTED, false);
        ovStatus.setGravity(Gravity.CENTER);
        ovStatus.setTextIsSelectable(true);
        LinearLayout.LayoutParams oslp = new LinearLayout.LayoutParams(-1, -2);
        oslp.topMargin = dp(10);
        panel.addView(ovStatus, oslp);

        btnOpen = pill("Ouvrir le dossier Téléchargements", ACC2, ACC, 14);
        btnShare = pill("Partager le ZIP", 0xFF10B981, OK, 14);
        btnCancel = pill("Annuler", 0xFF334155, 0xFF475569, 14);
        for (TextView t : new TextView[]{btnOpen, btnShare, btnCancel}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(10);
            panel.addView(t, lp);
        }

        btnOpen.setOnClickListener(v -> {
            try {
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
            } catch (Exception e) {
                Toast.makeText(this, "Ouvrez Téléchargements > Kouamé compilé sur votre téléphone", Toast.LENGTH_LONG).show();
            }
        });
        btnShare.setOnClickListener(v -> {
            if (resultUri == null) return;
            try {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("application/zip");
                i.putExtra(Intent.EXTRA_STREAM, resultUri);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Partager le code source"));
            } catch (Exception e) {
                Toast.makeText(this, "Partage impossible", Toast.LENGTH_SHORT).show();
            }
        });
        btnCancel.setOnClickListener(v -> {
            if (busy) {
                cancelled = true;
                if (worker != null) worker.interrupt();
                btnCancel.setEnabled(false);
                btnCancel.setAlpha(0.5f);
                btnCancel.setText("Annulation…");
                ovStatus.setText("Annulation en cours, un instant…");
            } else {
                hideOverlay();
            }
        });

        wrap.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        sv.addView(wrap, new FrameLayout.LayoutParams(-1, -2));
        overlay.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        main.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showOverlay(AppItem a) {
        ovIcon.setImageDrawable(a.icon);
        ovName.setText(a.name);
        ovPkg.setText(a.pkg);
        ring.setError(false);
        ring.setIndeterminate(true);
        ring.setLabel("Préparation");
        setStage(0);
        ovStatus.setTextColor(MUTED);
        ovStatus.setText("Analyse de l'APK…");
        btnCancel.setText("Annuler");
        btnCancel.setEnabled(true);
        btnCancel.setAlpha(1f);
        btnOpen.setVisibility(View.GONE);
        btnShare.setVisibility(View.GONE);
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(220).start();
    }

    private void hideOverlay() {
        overlay.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> overlay.setVisibility(View.GONE)).start();
    }

    private void setStage(int s) {
        stopCreep();
        curStage = s;
        for (int i = 0; i < 4; i++) {
            TextView t = stageViews[i];
            MiniBar bar = stageBars[i];
            bar.setSolid(0);
            if (i < s) {
                t.setText("✔   " + STAGES[i]);
                t.setTextColor(OK);
                stagePct[i].setText("100 %");
                stagePct[i].setTextColor(OK);
                bar.set(1f);
                bar.setSolid(OK);
                stageDetail[i].setVisibility(View.GONE);
            } else if (i == s) {
                t.setText("●   " + STAGES[i] + "…");
                t.setTextColor(ACC);
                stagePct[i].setText("0 %");
                stagePct[i].setTextColor(ACC);
                bar.setIndeterminate(true);
                stageDetail[i].setText("");
                stageDetail[i].setVisibility(View.GONE);
            } else {
                t.setText("○   " + STAGES[i]);
                t.setTextColor(MUTED);
                stagePct[i].setText("");
                bar.set(0f);
                stageDetail[i].setVisibility(View.GONE);
            }
        }
    }

    /** Met à jour la barre de l'étape (thread UI). p entre 0 et 1. */
    private void updateStage(int st, float p, String detail) {
        if (st != curStage || st < 0 || st > 3) return;
        p = Math.max(0f, Math.min(1f, p));
        stageBars[st].set(p);
        stagePct[st].setText((int) (p * 100f) + " %");
        if (detail != null) {
            stageDetail[st].setText(detail);
            stageDetail[st].setVisibility(View.VISIBLE);
        }
        ring.setProgress(STAGE_START[st] + (STAGE_END[st] - STAGE_START[st]) * p);
        ring.setLabel(STAGE_SHORT[st]);
    }

    /** Appelable depuis le thread de travail (limité à ~8 mises à jour / seconde). */
    private void postStage(final int st, final float p, final String detail, boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastUi < 120) return;
        lastUi = now;
        ui.post(() -> updateStage(st, p, detail));
    }

    private void startCreep(int st, float from, float to, String detail) {
        creepStage = st;
        creepP = from;
        creepTo = to;
        creepDetail = detail;
        creepT0 = SystemClock.uptimeMillis();
        ui.removeCallbacks(creepTick);
        ui.post(creepTick);
    }

    private void stopCreep() {
        creepStage = -1;
        ui.removeCallbacks(creepTick);
    }

    private static String fmtDur(long sec) {
        if (sec < 60) return sec + " s";
        return (sec / 60) + " min " + (sec % 60) + " s";
    }

    @Override
    public void onBackPressed() {
        if (overlay.getVisibility() == View.VISIBLE) {
            if (busy) btnCancel.performClick();
            else hideOverlay();
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ liste des applications

    private void loadApps() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> infos = pm.getInstalledApplications(0);
        List<AppItem> tmp = new ArrayList<>();
        for (ApplicationInfo ai : infos) {
            if (ai.sourceDir == null) continue;
            AppItem it = new AppItem();
            it.name = String.valueOf(pm.getApplicationLabel(ai));
            it.pkg = ai.packageName;
            it.apk = ai.sourceDir;
            it.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            try {
                it.icon = ai.loadIcon(pm);
            } catch (Throwable ignored) {
                it.icon = pm.getDefaultActivityIcon();
            }
            it.sizeText = fmtSize(new File(ai.sourceDir).length());
            tmp.add(it);
        }
        Collections.sort(tmp, (x, y) -> {
            if (x.system != y.system) return x.system ? 1 : -1;
            return x.name.toLowerCase(Locale.ROOT).compareTo(y.name.toLowerCase(Locale.ROOT));
        });
        ui.post(() -> {
            all.clear();
            all.addAll(tmp);
            countTv.setText(all.size() + " applications détectées");
            applyFilter();
        });
    }

    private String fmtSize(long b) {
        if (b >= 1048576L) return String.format(Locale.getDefault(), "%.1f Mo", b / 1048576.0);
        return String.format(Locale.getDefault(), "%d Ko", Math.max(1, b / 1024));
    }

    private void applyFilter() {
        String s = query.trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (AppItem a : all) {
            if (mode == 1 && a.system) continue;
            if (mode == 2 && !a.system) continue;
            if (s.isEmpty() || a.name.toLowerCase(Locale.ROOT).contains(s)
                    || a.pkg.toLowerCase(Locale.ROOT).contains(s)) {
                shown.add(a);
            }
        }
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------ décompilation

    private void confirm(final AppItem a) {
        if (busy) {
            Toast.makeText(this, "Une décompilation est déjà en cours", Toast.LENGTH_SHORT).show();
            return;
        }
        final android.content.SharedPreferences sp = getSharedPreferences("prefs", MODE_PRIVATE);
        final android.widget.CheckBox cb = new android.widget.CheckBox(this);
        cb.setText("Mode rapide : ignorer les bibliothèques (Google, Facebook, AndroidX, pubs…)");
        cb.setTextColor(0xFFE2E8F0);
        cb.setChecked(sp.getBoolean("fast", true));
        cb.setPadding(dp(8), dp(8), dp(8), dp(8));
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        box.addView(cb);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.name)
                .setMessage("Décompiler cette application et enregistrer le code source (ZIP) dans le dossier « Kouamé compilé » (Téléchargements) ?\n\nTaille de l'APK : " + a.sizeText)
                .setView(box)
                .setPositiveButton("Décompiler", (d, w) -> {
                    fastMode = cb.isChecked();
                    currentPkg = a.pkg;
                    sp.edit().putBoolean("fast", fastMode).apply();
                    startDecompile(a);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void startDecompile(final AppItem a) {
        if (busy) return;
        if (!storageOk()) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            return;
        }
        busy = true;
        cancelled = false;
        resultUri = null;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showOverlay(a);

        worker = new Thread(null, () -> {
            final File out = new File(getCacheDir(), "dec_" + a.pkg);
            final File zip = new File(getCacheDir(), a.pkg + "_source.zip");
            try {
                deleteRec(out);
                out.mkdirs();
                try {
                    boolean big = new File(a.apk).length() > 60L * 1024 * 1024;
                    runJadx(a.apk, out, big, true);
                } catch (Cancelled c) {
                    throw c;
                } catch (Throwable first) {
                    if (cancelled) throw new Cancelled();
                    android.util.Log.e("Decompileur", "Échec 1", first);
                    ui.post(() -> {
                        stopCreep();
                        ring.setIndeterminate(true);
                        ring.setLabel("Nouvel essai");
                        setStage(0);
                        ovStatus.setText("Nouvelle tentative sans les ressources…");
                    });
                    deleteRec(out);
                    out.mkdirs();
                    try {
                        runJadx(a.apk, out, true, false);
                    } catch (Cancelled c2) {
                        throw c2;
                    } catch (Throwable second) {
                        android.util.Log.e("Decompileur", "Échec 2", second);
                        throw new Exception("Essai 1 : " + describe(first)
                                + "\nEssai 2 : " + describe(second));
                    }
                }
                if (cancelled) throw new Cancelled();

                // ---- ZIP
                ui.post(() -> {
                    setStage(2);
                    ring.setProgress(STAGE_START[2]);
                    ring.setLabel("Compression");
                    ovStatus.setText("Création de l'archive ZIP…");
                });
                zipDir(out, zip);
                if (cancelled) throw new Cancelled();

                // ---- Export
                ui.post(() -> {
                    setStage(3);
                    ring.setProgress(STAGE_START[3]);
                    ring.setLabel("Enregistrement");
                    ovStatus.setText("Copie dans Kouamé compilé…");
                });
                final Uri uri = saveToDownloads(zip, a.pkg + "_source.zip");
                resultUri = uri;
                final String where = "Téléchargements/" + FOLDER + "/" + a.pkg + "_source.zip";

                ui.post(() -> {
                    ring.setProgress(1f);
                    ring.setLabel("Terminé");
                    setStage(4);
                    ovStatus.setTextColor(OK);
                    ovStatus.setText("Code source prêt :\n" + where);
                    btnCancel.setText("Fermer");
                    btnOpen.setVisibility(View.VISIBLE);
                    if (uri != null) btnShare.setVisibility(View.VISIBLE);
                });
            } catch (Throwable e) {
                final boolean wasCancelled = cancelled || e instanceof Cancelled;
                String m = e instanceof OutOfMemoryError
                        ? "Mémoire insuffisante : cette application est trop volumineuse."
                        : (e instanceof Exception && e.getClass() == Exception.class
                                ? String.valueOf(e.getMessage()) : describe(e));
                if (m.length() > 700) m = m.substring(0, 700) + "…";
                final String msg = m;
                ui.post(() -> {
                    stopCreep();
                    int cs = Math.max(0, Math.min(3, curStage));
                    stageBars[cs].set(stageBars[cs].value);
                    if (!wasCancelled) stageBars[cs].setSolid(BAD);
                    ring.setError(!wasCancelled);
                    ring.setIndeterminate(false);
                    ring.setLabel(wasCancelled ? "Annulé" : "Échec");
                    ovStatus.setTextColor(wasCancelled ? MUTED : BAD);
                    ovStatus.setText(wasCancelled ? "Décompilation annulée." : "Erreur : " + msg);
                    btnCancel.setEnabled(true);
                    btnCancel.setAlpha(1f);
                    btnCancel.setText("Fermer");
                });
            } finally {
                deleteRec(out);
                zip.delete();
                ui.post(() -> {
                    busy = false;
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                });
            }
        }, "decompile", 256L * 1024 * 1024);
        worker.start();
    }

    private static String describe(Throwable t) {
        String r = t.getClass().getSimpleName() + ": " + t.getMessage();
        Throwable root = t;
        int guard = 0;
        while (root.getCause() != null && root.getCause() != root && guard++ < 10) root = root.getCause();
        if (root != t) r += "  ← " + root.getClass().getSimpleName() + ": " + root.getMessage();
        StackTraceElement[] st = root.getStackTrace();
        if (st.length > 0) r += "  @ " + st[0];
        return r;
    }

    /** Étape 1a : lecture complète de l'APK avec progression réelle (octets lus). */
    private void scanApk(String apk) throws Exception {
        byte[] buf = new byte[32768];
        try (ZipFile z = new ZipFile(apk)) {
            long total = 0;
            int files = 0, dex = 0;
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                files++;
                total += Math.max(0, e.getSize());
                if (e.getName().endsWith(".dex")) dex++;
            }
            final int nFiles = files, nDex = dex;
            final long tot = Math.max(1, total);
            long read = 0;
            int i = 0;
            en = z.entries();
            while (en.hasMoreElements()) {
                if (cancelled) throw new Cancelled();
                ZipEntry e = en.nextElement();
                i++;
                try (InputStream in = z.getInputStream(e)) {
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        read += r;
                        if (cancelled) throw new Cancelled();
                    }
                }
                postStage(0, 0.5f * Math.min(1f, (float) read / tot),
                        i + " / " + nFiles + " fichiers · " + fmtSize(read) + " / " + fmtSize(tot)
                                + " · " + nDex + " dex", false);
            }
        }
    }

    private void runJadx(String apk, File out, boolean skipRes, boolean scan) throws Exception {
        if (scan) scanApk(apk);
        if (cancelled) throw new Cancelled();
        final String what = skipRes ? "Chargement des classes (sans ressources)…" : "Chargement des classes et ressources…";
        ui.post(() -> startCreep(0, scan ? 0.5f : 0f, 0.97f,
                what + "\nPeut durer plusieurs minutes sur une grosse application."));

        JadxArgs args = new JadxArgs();
        args.setInputFile(new File(apk));
        args.setOutDir(out);
        args.setSkipResources(skipRes);
        args.setThreadsCount(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors())));
        if (fastMode) {
            final String appPkg = currentPkg;
            try {   // par réflexion : sans risque si la méthode n'existe pas dans cette version
                java.util.function.Predicate<String> keep = cls -> !isLib(cls, appPkg);
                JadxArgs.class.getMethod("setClassFilter", java.util.function.Predicate.class)
                        .invoke(args, keep);
            } catch (Throwable t) {
                android.util.Log.w("Decompileur", "Filtre de classes indisponible", t);
            }
        }
        args.setShowInconsistentCode(true);
        args.setCodeCache(new NoOpCodeCache());   // ne garde pas tout le code en mémoire
        args.setDebugInfo(false);
        args.setInlineMethods(false);
        args.setReplaceConsts(false);
        try (JadxDecompiler d = new JadxDecompiler(args)) {
            d.load();
            if (cancelled) throw new Cancelled();
            ui.post(() -> {
                setStage(1);
                ovStatus.setText("Décompilation du code Java…");
            });
            final long t0 = SystemClock.uptimeMillis();
            d.save(300, (done, total) -> {
                if (cancelled) throw new Cancelled();
                float f = total > 0 ? (float) done / total : 0f;
                String det = done + " / " + total + " classes";
                long el = (SystemClock.uptimeMillis() - t0) / 1000;
                if (f > 0.03f && f < 1f) {
                    det += " · reste ~" + fmtDur((long) (el * (1f - f) / f));
                }
                postStage(1, f, det, total > 0 && done >= total);
            });
        }
    }

    private void zipDir(File dir, File zip) throws Exception {
        List<File> files = new ArrayList<>();
        collect(dir, files);
        int n = Math.max(1, files.size());
        long totalBytes = 0;
        for (File f : files) totalBytes += f.length();
        final long tot = Math.max(1, totalBytes);
        long done = 0;
        byte[] buf = new byte[16384];
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            int i = 0;
            for (File f : files) {
                if (cancelled) throw new Cancelled();
                String rel = dir.toURI().relativize(f.toURI()).getPath();
                zos.putNextEntry(new ZipEntry(rel));
                try (InputStream in = new FileInputStream(f)) {
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        zos.write(buf, 0, r);
                        done += r;
                    }
                }
                zos.closeEntry();
                i++;
                postStage(2, (float) done / tot,
                        i + " / " + n + " fichiers · " + fmtSize(done) + " / " + fmtSize(tot), i == n);
            }
        }
    }

    private void collect(File f, List<File> acc) {
        File[] kids = f.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) collect(k, acc);
            else acc.add(k);
        }
    }

    private Uri saveToDownloads(File zip, String name) throws Exception {
        byte[] buf = new byte[16384];
        final long tot = Math.max(1, zip.length());
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            v.put(MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER);
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            try (OutputStream os = getContentResolver().openOutputStream(u);
                 InputStream in = new FileInputStream(zip)) {
                copyWithProgress(in, os, buf, tot);
            }
            return u;
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), FOLDER);
            dir.mkdirs();
            try (OutputStream os = new FileOutputStream(new File(dir, name));
                 InputStream in = new FileInputStream(zip)) {
                copyWithProgress(in, os, buf, tot);
            }
            return null;
        }
    }

    private void copyWithProgress(InputStream in, OutputStream os, byte[] buf, long tot) throws Exception {
        long done = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            if (cancelled) throw new Cancelled();
            os.write(buf, 0, n);
            done += n;
            postStage(3, (float) done / tot, fmtSize(done) + " / " + fmtSize(tot), false);
        }
        postStage(3, 1f, fmtSize(tot) + " / " + fmtSize(tot), true);
    }

    private void deleteRec(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        f.delete();
    }
}
