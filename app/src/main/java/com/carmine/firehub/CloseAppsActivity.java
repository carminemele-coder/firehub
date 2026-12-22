package com.carmine.firehub;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Griglia delle app: verde = verrà chiusa, grigia = resta aperta. */
public class CloseAppsActivity extends Activity {
    private static final int GREEN = 0xFF2F855A;
    private static final int GRAY = 0xFF2D3748;
    private static final int ACCENT = 0xFFFF6A00;
    private static final int WHITE = 0xFFFFFFFF;

    // restano aperte di default, ma le puoi spuntare
    private static final String[] KEEP_OPEN_DEFAULT = {
            "com.nordvpn.android", "com.pecana.iptvextreme", "com.pecana.iptvextremepro"};
    // non compaiono mai: servono a far funzionare la TV
    private static final String[] NEVER_CLOSE_PREFIX = {
            "com.android.", "com.amazon.tv.launcher", "com.amazon.venezia", "com.amazon.tv.settings",
            "com.amazon.tv.ime", "com.amazon.tv.systemui", "com.amazon.device.software.ota", "com.amazon.webview"};

    private final List<String> labels = new ArrayList<>();
    private final List<String> pkgs = new ArrayList<>();
    private boolean[] sel;
    private TextView go;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("firehub", MODE_PRIVATE);
        if (AppCloserService.instance == null) {
            Toast.makeText(this, "Attiva FireHub nei servizi di accessibilità, poi riprova", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            finish();
            return;
        }
        buildList();
        setContentView(buildLayout());
    }

    private boolean neverClose(String pkg) {
        if (pkg.equals(getPackageName())) return true;
        for (String p : NEVER_CLOSE_PREFIX) if (pkg.startsWith(p)) return true;
        return false;
    }

    private void buildList() {
        PackageManager pm = getPackageManager();
        List<String[]> items = new ArrayList<>(); // {label, pkg}
        Set<String> seen = new HashSet<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (neverClose(pkg) || !seen.add(pkg)) continue;
                items.add(new String[]{ri.loadLabel(pm).toString(), pkg});
            }
        }
        // servizi Amazon in background, anche senza icona
        for (String pkg : runningPackages()) {
            if (!pkg.startsWith("com.amazon.") || neverClose(pkg) || !seen.add(pkg)) continue;
            try {
                items.add(new String[]{pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString(), pkg});
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        Collections.sort(items, new Comparator<String[]>() {
            @Override public int compare(String[] x, String[] y) { return x[0].compareToIgnoreCase(y[0]); }
        });

        Set<String> defaultOff = new HashSet<>(Arrays.asList(KEEP_OPEN_DEFAULT));
        for (String[] it : items) if (it[1].startsWith("com.amazon.")) defaultOff.add(it[1]);
        Set<String> off = prefs.contains("closeOff")
                ? prefs.getStringSet("closeOff", new HashSet<String>())
                : defaultOff;

        sel = new boolean[items.size()];
        for (int i = 0; i < items.size(); i++) {
            labels.add(items.get(i)[0]);
            pkgs.add(items.get(i)[1]);
            sel[i] = !off.contains(items.get(i)[1]);
        }
    }

    private View buildLayout() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF101418);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(48), dp(28), dp(48), dp(28));

        TextView title = text("Chiudi app", 34, true, WHITE);
        title.setTextColor(ACCENT);
        root.addView(title);
        TextView sub = text("Verde: verrà chiusa.  Grigia: resta aperta.  Premi una tessera per cambiare.", 18, false, WHITE);
        sub.setAlpha(0.75f);
        sub.setPadding(0, dp(6), 0, dp(16));
        root.addView(sub);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        for (int i = 0; i < pkgs.size(); i++) {
            grid.addView(makeTile(i), tileParams());
        }
        // centra la griglia orizzontalmente
        LinearLayout gridRow = new LinearLayout(this);
        gridRow.setOrientation(LinearLayout.HORIZONTAL);
        gridRow.setGravity(Gravity.CENTER_HORIZONTAL);
        gridRow.addView(grid);
        root.addView(gridRow);

        go = text("", 24, true, WHITE);
        go.setGravity(Gravity.CENTER);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(ACCENT);
        gd.setCornerRadius(dp(16));
        go.setBackground(gd);
        go.setPadding(dp(40), dp(16), dp(40), dp(16));
        go.setFocusable(true);
        go.setClickable(true);
        go.setOnFocusChangeListener((v, has) -> {
            gd.setStroke(has ? dp(4) : 0, WHITE);
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(120).start();
        });
        go.setOnClickListener(v -> pulisci());
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        bottom.setPadding(0, dp(24), 0, 0);
        bottom.addView(go);
        root.addView(bottom);

        sv.addView(root);
        updateGo();
        return sv;
    }

    private GridLayout.LayoutParams tileParams() {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = dp(260);
        lp.height = dp(100);
        lp.setMargins(dp(8), dp(8), dp(8), dp(8));
        return lp;
    }

    private View makeTile(final int idx) {
        final TextView tv = new TextView(this);
        tv.setText(labels.get(idx));
        tv.setTextColor(WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(2);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        final GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(14));
        gd.setColor(sel[idx] ? GREEN : GRAY);
        tv.setBackground(gd);
        tv.setFocusable(true);
        tv.setClickable(true);
        tv.setOnClickListener(v -> {
            sel[idx] = !sel[idx];
            gd.setColor(sel[idx] ? GREEN : GRAY);
            updateGo();
        });
        tv.setOnFocusChangeListener((v, has) -> {
            gd.setStroke(has ? dp(4) : 0, WHITE);
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(120).start();
        });
        return tv;
    }

    private void updateGo() {
        int n = 0;
        for (boolean b : sel) if (b) n++;
        go.setText("Pulisci  (" + n + ")");
    }

    private void pulisci() {
        List<String> toClose = new ArrayList<>();
        Set<String> newOff = new HashSet<>();
        for (int i = 0; i < pkgs.size(); i++) {
            if (sel[i]) toClose.add(pkgs.get(i)); else newOff.add(pkgs.get(i));
        }
        prefs.edit().putStringSet("closeOff", newOff).apply();
        AppCloserService svc = AppCloserService.instance;
        if (svc != null) svc.closeAll(toClose);
        finish();
    }

    /** Legge /proc e restituisce i pacchetti che hanno un processo in esecuzione. */
    private static Set<String> runningPackages() {
        Set<String> out = new HashSet<>();
        File[] procs = new File("/proc").listFiles();
        if (procs == null) return out;
        for (File f : procs) {
            if (!f.getName().matches("\\d+")) continue;
            try (BufferedReader r = new BufferedReader(new FileReader(new File(f, "cmdline")))) {
                String line = r.readLine();
                if (line == null) continue;
                int nul = line.indexOf('\0');
                String name = nul >= 0 ? line.substring(0, nul) : line;
                int colon = name.indexOf(':');
                if (colon >= 0) name = name.substring(0, colon);
                if (name.contains(".")) out.add(name);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private TextView text(String s, int sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
