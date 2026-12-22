package com.carmine.firehub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Schermata principale di FireHub. Tutto ciò che si vede (riquadri, colori, testi, meteo)
 * viene da config.json nel repository GitHub, così Claude può cambiarlo senza ricompilare.
 */
public class MainActivity extends Activity {
    static final String CONFIG_URL =
            "https://raw.githubusercontent.com/" + BuildConfig.REPO + "/main/config.json";
    private static final long TICK_MS = 30_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private JSONObject config = new JSONObject();
    private TextView clockView, weatherView;
    private int textColor = Color.WHITE;
    private int ticks = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateClock();
            ticks++;
            if (ticks % 20 == 0) { refreshConfig(false); loadWeather(); } // ogni 10 minuti
            ui.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("firehub", MODE_PRIVATE);
        config = loadCached();
        render();
        refreshConfig(false);
        Updater.check(this, false);
        ui.postDelayed(tick, TICK_MS);
        handleInstallStatus(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleInstallStatus(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateClock();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
        super.onDestroy();
    }

    // ---------- configurazione ----------

    private JSONObject loadCached() {
        String s = prefs.getString("config", null);
        if (s == null) {
            try (InputStream in = getAssets().open("default_config.json")) {
                byte[] b = new byte[in.available()];
                int read = 0;
                while (read < b.length) {
                    int n = in.read(b, read, b.length - read);
                    if (n < 0) break;
                    read += n;
                }
                s = new String(b, 0, read, StandardCharsets.UTF_8);
            } catch (Exception e) {
                s = "{}";
            }
        }
        try { return new JSONObject(s); } catch (Exception e) { return new JSONObject(); }
    }

    private void refreshConfig(boolean manual) {
        io.execute(() -> {
            try {
                String body = Net.get(CONFIG_URL + "?t=" + System.currentTimeMillis());
                JSONObject c = new JSONObject(body);
                ui.post(() -> {
                    boolean changed = !body.equals(prefs.getString("config", ""));
                    prefs.edit().putString("config", body).apply();
                    config = c;
                    if (changed || manual) render();
                    if (manual) toast("Configurazione aggiornata");
                });
            } catch (Exception e) {
                if (manual) ui.post(() -> toast("Impossibile scaricare la configurazione: " + e.getMessage()));
            }
        });
    }

    // ---------- interfaccia ----------

    private void render() {
        JSONObject theme = config.optJSONObject("theme");
        if (theme == null) theme = new JSONObject();
        int bg = parseColor(theme.optString("background"), 0xFF101418);
        int accent = parseColor(theme.optString("accent"), 0xFFFF6A00);
        textColor = parseColor(theme.optString("text"), Color.WHITE);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(bg);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(48), dp(28), dp(48), dp(28));
        root.setClipChildren(false);
        sv.addView(root);

        // intestazione
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(config.optString("title", "FireHub"), 34, true);
        title.setTextColor(accent);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        weatherView = text("", 20, false);
        weatherView.setPadding(0, 0, dp(28), 0);
        header.addView(weatherView);
        clockView = text("", 30, true);
        header.addView(clockView);
        root.addView(header);

        String msg = config.optString("message", "");
        if (!msg.isEmpty()) {
            TextView m = text(msg, 20, false);
            m.setAlpha(0.85f);
            m.setPadding(0, dp(8), 0, 0);
            root.addView(m);
        }

        View firstTile = null;
        JSONArray rows = config.optJSONArray("rows");
        if (rows != null) {
            for (int r = 0; r < rows.length(); r++) {
                JSONObject row = rows.optJSONObject(r);
                if (row == null) continue;
                List<View> tiles = new ArrayList<>();
                JSONArray arr = row.optJSONArray("tiles");
                if (arr != null) {
                    for (int t = 0; t < arr.length(); t++) {
                        final JSONObject tile = arr.optJSONObject(t);
                        if (tile == null) continue;
                        tiles.add(makeTile(tile.optString("label", "?"), tile.optString("subtitle", ""),
                                parseColor(tile.optString("color"), accent), () -> runTile(tile)));
                    }
                }
                if (firstTile == null && !tiles.isEmpty()) firstTile = tiles.get(0);
                addRow(root, row.optString("title", ""), tiles);
            }
        }

        // riga di sistema, sempre presente
        List<View> sys = new ArrayList<>();
        sys.add(makeTile("Aggiorna configurazione", "scarica le modifiche di Claude", 0xFF2D3748, () -> refreshConfig(true)));
        sys.add(makeTile("Aggiornamenti app", "versione " + BuildConfig.VERSION_NAME, 0xFF2D3748, () -> Updater.check(this, true)));
        sys.add(makeTile("App installate", "nomi da dare a Claude", 0xFF2D3748, this::showInstalledApps));
        View closeTile = makeTile("Chiudi app", "tranne NordVPN e IPTV", 0xFF2D3748, this::showCloseDialog);
        ((TextView) closeTile).setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_close_apps, 0, 0);
        ((TextView) closeTile).setCompoundDrawablePadding(dp(4));
        sys.add(closeTile);
        sys.add(makeTile("Impostazioni Fire TV", "", 0xFF2D3748, () -> startSafely(new Intent(Settings.ACTION_SETTINGS))));
        if (firstTile == null) firstTile = sys.get(0);
        addRow(root, "Sistema", sys);

        setContentView(sv);
        firstTile.requestFocus();
        updateClock();
        loadWeather();
    }

    private void addRow(LinearLayout root, String title, List<View> tiles) {
        if (!title.isEmpty()) {
            TextView t = text(title, 22, true);
            t.setPadding(dp(4), dp(22), 0, dp(4));
            root.addView(t);
        }
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setPadding(dp(4), dp(10), dp(4), dp(10));
        line.setClipChildren(false);
        for (View v : tiles) line.addView(v);
        hsv.addView(line);
        root.addView(hsv);
    }

    private View makeTile(String label, String subtitle, int color, Runnable action) {
        TextView tv = new TextView(this);
        String txt = subtitle.isEmpty() ? label : label + "\n" + subtitle;
        tv.setText(txt);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, subtitle.isEmpty() ? 22 : 19);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(dp(14));
        tv.setBackground(gd);
        tv.setFocusable(true);
        tv.setClickable(true);
        tv.setOnClickListener(v -> action.run());
        tv.setOnFocusChangeListener((v, has) -> {
            gd.setStroke(has ? dp(4) : 0, textColor);
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f).setDuration(120).start();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(230), dp(130));
        lp.setMargins(dp(10), 0, dp(10), 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(textColor);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    // ---------- azioni dei riquadri ----------

    private void runTile(JSONObject t) {
        if (t.has("package")) {
            launchPackage(t.optString("package"));
        } else if (t.has("url")) {
            startSafely(new Intent(Intent.ACTION_VIEW, Uri.parse(t.optString("url"))));
        } else {
            switch (t.optString("action")) {
                case "refresh": refreshConfig(true); break;
                case "update": Updater.check(this, true); break;
                case "apps": showInstalledApps(); break;
                case "settings": startSafely(new Intent(Settings.ACTION_SETTINGS)); break;
                default: toast("Riquadro senza azione");
            }
        }
    }

    private void launchPackage(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) { toast("App non installata: " + pkg); return; }
        startSafely(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void startSafely(Intent i) {
        try { startActivity(i); }
        catch (ActivityNotFoundException e) { toast("Nessuna app può aprire questo elemento"); }
    }

    private void showInstalledApps() {
        PackageManager pm = getPackageManager();
        TreeMap<String, String> apps = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pkg = ri.activityInfo.packageName;
                apps.put(ri.loadLabel(pm) + "  —  " + pkg, pkg);
            }
        }
        final String[] labels = apps.keySet().toArray(new String[0]);
        final String[] pkgs = apps.values().toArray(new String[0]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("App installate (detta a Claude il nome dopo il trattino)")
                .setItems(labels, (d, w) -> launchPackage(pkgs[w]))
                .setNegativeButton("Chiudi", null)
                .show();
    }

    // ---------- chiudi app (servizio di accessibilità) ----------

    // Restano nella lista ma sono deselezionate di default (le tieni aperte finché non le spunti tu).
    private static final String[] KEEP_OPEN_DEFAULT = {
            "com.nordvpn.android", "com.pecana.iptvextreme", "com.pecana.iptvextremepro"};
    private static final String[] NEVER_CLOSE_PREFIX = {
            "com.android.", "com.amazon.tv.launcher", "com.amazon.venezia", "com.amazon.tv.settings",
            "com.amazon.tv.ime", "com.amazon.tv.systemui", "com.amazon.device.software.ota", "com.amazon.webview"};

    private boolean neverClose(String pkg) {
        if (pkg.equals(getPackageName())) return true;
        for (String p : NEVER_CLOSE_PREFIX) if (pkg.startsWith(p)) return true;
        return false;
    }

    private void showCloseDialog() {
        if (AppCloserService.instance == null) {
            toast("Attiva FireHub nei servizi di accessibilità, poi torna qui");
            startSafely(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        PackageManager pm = getPackageManager();
        Set<String> running = runningPackages();
        if (running.isEmpty()) toast("Non riesco a leggere le app attive: mostro tutte");
        TreeMap<String, String> apps = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (neverClose(pkg)) continue;
                if (!running.isEmpty() && !running.contains(pkg)) continue;
                apps.put(ri.loadLabel(pm) + "  —  " + pkg, pkg);
            }
        }
        // servizi Amazon in background (senza icona): elencati, ma senza spunta di default
        for (String pkg : running) {
            if (!pkg.startsWith("com.amazon.") || neverClose(pkg) || apps.containsValue(pkg)) continue;
            try {
                String label = pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
                apps.put(label + "  —  " + pkg, pkg);
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        if (apps.isEmpty()) { toast("Nessuna app attiva da chiudere"); return; }
        final String[] labels = apps.keySet().toArray(new String[0]);
        final String[] pkgs = apps.values().toArray(new String[0]);
        // di default senza spunta: NordVPN, IPTV e tutti i servizi Amazon
        Set<String> defaultOff = new HashSet<>(Arrays.asList(KEEP_OPEN_DEFAULT));
        for (String pkg : pkgs) if (pkg.startsWith("com.amazon.")) defaultOff.add(pkg);
        final Set<String> off = prefs.contains("closeOff")
                ? prefs.getStringSet("closeOff", new HashSet<>())
                : defaultOff;
        final boolean[] checked = new boolean[pkgs.length];
        for (int i = 0; i < pkgs.length; i++) checked[i] = !off.contains(pkgs[i]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("App attive (togli la spunta per tenerle aperte)")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Pulisci", (d, w) -> {
                    Set<String> newOff = new HashSet<>();
                    List<String> toClose = new ArrayList<>();
                    for (int i = 0; i < pkgs.length; i++) {
                        if (checked[i]) toClose.add(pkgs[i]); else newOff.add(pkgs[i]);
                    }
                    prefs.edit().putStringSet("closeOff", newOff).apply();
                    AppCloserService svc = AppCloserService.instance;
                    if (svc == null) { toast("Servizio di accessibilità non attivo"); return; }
                    svc.closeAll(toClose);
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    /** Legge /proc e restituisce i nomi dei pacchetti che hanno un processo in esecuzione. */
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

    // ---------- orologio e meteo ----------

    private void updateClock() {
        if (clockView == null) return;
        clockView.setText(new SimpleDateFormat("EEE d MMM  HH:mm", Locale.ITALY).format(new Date()));
    }

    private void loadWeather() {
        JSONObject w = config.optJSONObject("weather");
        if (w == null || !w.has("lat") || !w.has("lon")) { if (weatherView != null) weatherView.setText(""); return; }
        final String city = w.optString("city", "");
        final String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code&timezone=auto",
                w.optDouble("lat"), w.optDouble("lon"));
        final TextView target = weatherView;
        io.execute(() -> {
            try {
                JSONObject cur = new JSONObject(Net.get(url)).getJSONObject("current");
                String s = city + "  " + Math.round(cur.getDouble("temperature_2m")) + "°  "
                        + describe(cur.optInt("weather_code", -1));
                ui.post(() -> target.setText(s.trim()));
            } catch (Exception ignored) {}
        });
    }

    private static String describe(int code) {
        if (code == 0) return "sereno";
        if (code <= 2) return "poco nuvoloso";
        if (code == 3) return "nuvoloso";
        if (code == 45 || code == 48) return "nebbia";
        if (code >= 51 && code <= 57) return "pioviggine";
        if (code >= 61 && code <= 67) return "pioggia";
        if (code >= 71 && code <= 77) return "neve";
        if (code >= 80 && code <= 82) return "rovesci";
        if (code >= 85 && code <= 86) return "neve";
        if (code >= 95) return "temporale";
        return "";
    }

    // ---------- esito installazione aggiornamento ----------

    private void handleInstallStatus(Intent intent) {
        if (intent == null || !Updater.ACTION_INSTALL.equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) startSafely(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            toast("Aggiornamento installato");
        } else if (status != -999) {
            toast("Installazione non riuscita: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }

    // ---------- utilità ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static int parseColor(String s, int def) {
        try { return s == null || s.isEmpty() ? def : Color.parseColor(s); }
        catch (IllegalArgumentException e) { return def; }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
