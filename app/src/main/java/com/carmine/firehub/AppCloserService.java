package com.carmine.firehub;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Servizio di accessibilità che, quando FireHub lo chiede, apre la pagina di ogni app
 * in Impostazioni e preme "Forza arresto" (e poi OK). Lo attivi una volta sola
 * da Impostazioni → Accessibilità.
 */
public class AppCloserService extends AccessibilityService {
    static volatile AppCloserService instance;

    private static final String[] STOP_LABELS = {"Forza arresto", "Arresto forzato", "Force stop"};
    private static final String[] CONFIRM_LABELS = {"OK"};
    private static final int MAX_TRIES = 4;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private int tries = 0;
    private boolean running = false;

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}

    /** Chiude in sequenza le app indicate. */
    void closeAll(List<String> pkgs) {
        if (running) return;
        queue.clear();
        queue.addAll(pkgs);
        running = true;
        next();
    }

    private void next() {
        String pkg = queue.poll();
        if (pkg == null) { finish(); return; }
        tries = 0;
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); }
        catch (Exception e) { next(); return; }
        h.postDelayed(this::tryStop, 1000);
    }

    private void tryStop() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo btn = root == null ? null : findClickable(root, STOP_LABELS);
        if (btn == null) { retry(); return; }
        btn.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        h.postDelayed(this::confirmAndBack, 700);
    }

    private void retry() {
        if (++tries < MAX_TRIES) h.postDelayed(this::tryStop, 500);
        else h.postDelayed(() -> { back(); next(); }, 300); // app già ferma o pagina non trovata
    }

    private void confirmAndBack() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            AccessibilityNodeInfo ok = findClickable(root, CONFIRM_LABELS);
            if (ok != null) ok.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        h.postDelayed(() -> { back(); h.postDelayed(this::next, 500); }, 600);
    }

    private void back() {
        performGlobalAction(GLOBAL_ACTION_BACK);
    }

    private void finish() {
        running = false;
        h.postDelayed(() -> {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
        }, 500);
    }

    /** Cerca un pulsante attivo con testo esatto (ignorando maiuscole). */
    private static AccessibilityNodeInfo findClickable(AccessibilityNodeInfo root, String[] labels) {
        for (String label : labels) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(label);
            if (nodes == null) continue;
            for (AccessibilityNodeInfo n : nodes) {
                CharSequence t = n.getText();
                if (t == null || !t.toString().trim().equalsIgnoreCase(label)) continue;
                AccessibilityNodeInfo c = n;
                while (c != null && !c.isClickable()) c = c.getParent();
                if (c != null && c.isEnabled()) return c;
            }
        }
        return null;
    }
}
