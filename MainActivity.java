package com.decompiler.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {

    static final int BG = 0xFF0B1220, CARD = 0xFF151E32, CARD2 = 0xFF1B2640;
    static final int ACC = 0xFF22D3EE, ACC2 = 0xFF6366F1, OK = 0xFF34D399, BAD = 0xFFF87171;
    static final int TXT = 0xFFE5E7EB, MUTED = 0xFF94A3B8, AMBER = 0xFFF59E0B;

    static final String[] STAGES = {
            "Analyse de l'APK",
            "Décompilation du code",
            "Compression en ZIP",
            "Enregistrement dans Téléchargements"
    };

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

        if (Build.VERSION.SDK_INT < 29) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
        new Thread(this::loadApps).start();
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
            stageViews[i] = tv("", 13, MUTED, false);
            stageViews[i].setPadding(0, dp(4), 0, dp(4));
            stages.addView(stageViews[i]);
        }
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.topMargin = dp(10);
        panel.addView(stages, stlp);

        ovStatus = tv("", 12, MUTED, false);
        ovStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams oslp = new LinearLayout.LayoutParams(-1, -2);
        oslp.topMargin = dp(10);
        panel.addView(ovStatus, oslp);

        btnOpen = pill("Ouvrir Téléchargements", ACC2, ACC, 14);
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
                Toast.makeText(this, "Ouvrez le dossier Téléchargements de votre téléphone", Toast.LENGTH_LONG).show();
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
        for (int i = 0; i < 4; i++) {
            TextView t = stageViews[i];
            if (i < s) {
                t.setText("✔   " + STAGES[i]);
                t.setTextColor(OK);
            } else if (i == s) {
                t.setText("●   " + STAGES[i] + "…");
                t.setTextColor(ACC);
            } else {
                t.setText("○   " + STAGES[i]);
                t.setTextColor(MUTED);
            }
        }
    }

    private void postProgress(final float p, final String label) {
        ui.post(() -> {
            ring.setProgress(p);
            ring.setLabel(label);
        });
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
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.name)
                .setMessage("Décompiler cette application et enregistrer le code source (ZIP) dans Téléchargements ?\n\nTaille de l'APK : " + a.sizeText)
                .setPositiveButton("Décompiler", (d, w) -> startDecompile(a))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void startDecompile(final AppItem a) {
        if (busy) return;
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
                    runJadx(a.apk, out, false);
                } catch (Cancelled c) {
                    throw c;
                } catch (Throwable first) {
                    if (cancelled) throw new Cancelled();
                    ui.post(() -> {
                        ring.setIndeterminate(true);
                        ring.setLabel("Nouvel essai");
                        setStage(0);
                        ovStatus.setText("Nouvelle tentative sans les ressources…");
                    });
                    deleteRec(out);
                    out.mkdirs();
                    runJadx(a.apk, out, true);
                }
                if (cancelled) throw new Cancelled();

                // ---- ZIP
                ui.post(() -> {
                    setStage(2);
                    ring.setProgress(0.85f);
                    ring.setLabel("Compression");
                    ovStatus.setText("Création de l'archive ZIP…");
                });
                zipDir(out, zip);
                if (cancelled) throw new Cancelled();

                // ---- Export
                ui.post(() -> {
                    setStage(3);
                    ring.setProgress(0.97f);
                    ring.setLabel("Enregistrement");
                    ovStatus.setText("Copie dans Téléchargements…");
                });
                final Uri uri = saveToDownloads(zip, a.pkg + "_source.zip");
                resultUri = uri;
                final String where = "Téléchargements/" + a.pkg + "_source.zip";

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
                        : String.valueOf(e);
                if (m.length() > 220) m = m.substring(0, 220) + "…";
                final String msg = m;
                ui.post(() -> {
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

    private void runJadx(String apk, File out, boolean skipRes) throws Exception {
        JadxArgs args = new JadxArgs();
        args.setInputFile(new File(apk));
        args.setOutDir(out);
        args.setSkipResources(skipRes);
        args.setThreadsCount(2);
        args.setShowInconsistentCode(true);
        try (JadxDecompiler d = new JadxDecompiler(args)) {
            d.load();
            if (cancelled) throw new Cancelled();
            ui.post(() -> {
                setStage(1);
                ring.setProgress(0.08f);
                ring.setLabel("Décompilation");
                ovStatus.setText("Décompilation du code Java…");
            });
            d.save(300, (done, total) -> {
                if (cancelled) throw new Cancelled();
                float f = total > 0 ? (float) done / total : 0f;
                postProgress(0.08f + 0.77f * f, "Décompilation");
            });
        }
    }

    private void zipDir(File dir, File zip) throws Exception {
        List<File> files = new ArrayList<>();
        collect(dir, files);
        int n = Math.max(1, files.size());
        byte[] buf = new byte[16384];
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            int i = 0;
            for (File f : files) {
                if (cancelled) throw new Cancelled();
                String rel = dir.toURI().relativize(f.toURI()).getPath();
                zos.putNextEntry(new ZipEntry(rel));
                try (InputStream in = new FileInputStream(f)) {
                    int r;
                    while ((r = in.read(buf)) > 0) zos.write(buf, 0, r);
                }
                zos.closeEntry();
                i++;
                if (i % 20 == 0 || i == n) postProgress(0.85f + 0.12f * i / n, "Compression");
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
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            try (OutputStream os = getContentResolver().openOutputStream(u);
                 InputStream in = new FileInputStream(zip)) {
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            return u;
        } else {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            dir.mkdirs();
            try (OutputStream os = new FileOutputStream(new File(dir, name));
                 InputStream in = new FileInputStream(zip)) {
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            return null;
        }
    }

    private void deleteRec(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        f.delete();
    }
}
