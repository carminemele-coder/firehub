package com.carmine.firehub;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;

/** Controlla le release GitHub e installa la nuova versione dell'app. */
final class Updater {
    static final String ACTION_INSTALL = "com.carmine.firehub.INSTALL_STATUS";

    private Updater() {}

    static void toast(Activity a, String msg) {
        a.runOnUiThread(() -> Toast.makeText(a, msg, Toast.LENGTH_LONG).show());
    }

    static void check(Activity a, boolean manual) {
        new Thread(() -> {
            try {
                JSONObject r = new JSONObject(Net.get(
                        "https://api.github.com/repos/" + BuildConfig.REPO + "/releases/latest"));
                String tag = r.optString("tag_name", "");
                int remote = 0;
                try { remote = Integer.parseInt(tag.replaceAll("[^0-9]", "")); } catch (NumberFormatException ignored) {}
                String apk = null;
                JSONArray assets = r.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject as = assets.getJSONObject(i);
                        if (as.optString("name").endsWith(".apk")) apk = as.optString("browser_download_url");
                    }
                }
                final int rv = remote;
                final String url = apk;
                if (rv > BuildConfig.VERSION_CODE && url != null) {
                    a.runOnUiThread(() -> new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Aggiornamento disponibile")
                            .setMessage("Nuova versione " + rv + " (installata: " + BuildConfig.VERSION_CODE + "). Installare ora?")
                            .setPositiveButton("Installa", (d, w) -> install(a, url))
                            .setNegativeButton("Più tardi", null)
                            .show());
                } else if (manual) {
                    toast(a, "FireHub è già aggiornata (versione " + BuildConfig.VERSION_CODE + ")");
                }
            } catch (Exception e) {
                if (manual) toast(a, "Controllo aggiornamenti fallito: " + e.getMessage());
            }
        }).start();
    }

    static void install(Activity a, String url) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            toast(a, "Consenti a FireHub di installare app sconosciute, poi riprova");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e) {
                a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            }
            return;
        }
        toast(a, "Download dell'aggiornamento in corso…");
        new Thread(() -> {
            try {
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int id = pi.createSession(params);
                try (PackageInstaller.Session s = pi.openSession(id);
                     OutputStream out = s.openWrite("firehub.apk", 0, -1);
                     InputStream in = Net.open(url)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent i = new Intent(a, MainActivity.class).setAction(ACTION_INSTALL);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent pending = PendingIntent.getActivity(a, 0, i, flags);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    s.commit(pending.getIntentSender());
                }
            } catch (Exception e) {
                toast(a, "Aggiornamento fallito: " + e.getMessage());
            }
        }).start();
    }
}
