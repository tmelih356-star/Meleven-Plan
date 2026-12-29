package com.meleven.m11;

import android.app.Notification;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Captures incoming Android phone notifications (WhatsApp, Instagram, SMS, Bank, Mail, Google, etc.)
 * into a private 7-day on-device JSON vault, attributes connected mobile Google account notifications
 * (Gmail, Calendar, Tasks, Security, Drive, Meet, etc.), and optionally relays Google alerts to Watch 6.
 */
public class MelevenNotificationListener extends NotificationListenerService {

    private static final String VAULT_FILE = "notif_vault.json";
    private static final long SEVEN_DAYS_MS = 7L * 24L * 3600L * 1000L;
    private static final int MAX_ITEMS = 400;
    private static final Object LOCK = new Object();

    private static volatile MelevenNotificationListener activeInstance = null;

    public static boolean isEnabled(Context ctx) {
        try {
            String flat = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(ctx.getPackageName());
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        activeInstance = this;
        try {
            syncActiveGoogleNotifications(this);
        } catch (Exception ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        if (activeInstance == this) activeInstance = null;
        super.onListenerDisconnected();
    }

    /**
     * Pulls any currently-active status-bar notifications from Gmail / Google Calendar / Google apps
     * immediately when the user connects a Google account or taps Sync!
     */
    public static int syncActiveGoogleNotifications(Context ctx) {
        MelevenNotificationListener inst = activeInstance;
        if (inst == null) return 0;
        int captured = 0;
        try {
            StatusBarNotification[] active = inst.getActiveNotifications();
            if (active == null) return 0;
            for (StatusBarNotification sbn : active) {
                if (sbn == null) continue;
                String pkg = sbn.getPackageName();
                if (!GoogleAccountManager.isGooglePackage(pkg)) continue;
                if (inst.processStatusBarNotification(sbn, false)) {
                    captured++;
                }
            }
        } catch (Exception ignored) {}
        return captured;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        processStatusBarNotification(sbn, true);
    }

    private boolean processStatusBarNotification(StatusBarNotification sbn, boolean allowWatchRelay) {
        try {
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.isEmpty() || pkg.equals(getPackageName())) return false;
            if ("android".equals(pkg) || "com.android.systemui".equals(pkg)) return false;

            Notification n = sbn.getNotification();
            if (n == null) return false;
            int flags = n.flags;
            if ((flags & Notification.FLAG_ONGOING_EVENT) != 0) return false;
            if ((flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;

            Bundle ex = n.extras;
            if (ex == null) return false;
            CharSequence titleCs = ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence bigCs = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            CharSequence textCs = ex.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence subCs = ex.getCharSequence(Notification.EXTRA_SUB_TEXT);
            CharSequence sumCs = ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT);
            CharSequence infoCs = ex.getCharSequence(Notification.EXTRA_INFO_TEXT);
            CharSequence[] textLines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);

            String title = titleCs != null ? titleCs.toString().trim() : "";
            String subText = subCs != null ? subCs.toString().trim() : "";
            String summaryText = sumCs != null ? sumCs.toString().trim() : "";
            String infoText = infoCs != null ? infoCs.toString().trim() : "";

            String body = "";
            if (bigCs != null && bigCs.toString().trim().length() > 0) {
                body = bigCs.toString().trim();
            } else if (textCs != null && textCs.toString().trim().length() > 0) {
                body = textCs.toString().trim();
            } else if (textLines != null && textLines.length > 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(textLines.length, 4); i++) {
                    if (textLines[i] == null) continue;
                    String ln = textLines[i].toString().trim();
                    if (!ln.isEmpty()) {
                        if (sb.length() > 0) sb.append(" · ");
                        sb.append(ln);
                    }
                }
                body = sb.toString();
            } else if (!subText.isEmpty()) {
                body = subText;
            }
            if (title.isEmpty() && body.isEmpty()) return false;

            String appName = resolveAppName(this, pkg);
            long ts = sbn.getPostTime() > 0 ? sbn.getPostTime() : System.currentTimeMillis();
            if (title.length() > 160) title = title.substring(0, 160);
            if (body.length() > 600) body = body.substring(0, 600);

            String chId = "";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && n.getChannelId() != null) {
                chId = n.getChannelId();
            }

            // Attribute to directly-connected mobile Google account(s) & optionally relay to Samsung Watch 6!
            String matchedGoogleAcc = GoogleAccountManager.handleIncomingNotification(
                    this, pkg, title, body, subText, summaryText, infoText, sbn.getTag(), chId, ts, allowWatchRelay
            );

            saveCaptured(this, pkg, appName, title, body, ts, matchedGoogleAcc);
            MainActivity act = MainActivity.getForegroundActivity();
            if (act != null) {
                act.notifyCapturedNotificationsChanged();
                if (matchedGoogleAcc != null) {
                    act.notifyGoogleAccountDataChanged();
                }
            }
            return matchedGoogleAcc != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String resolveAppName(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence lbl = pm.getApplicationLabel(ai);
            if (lbl != null && lbl.toString().trim().length() > 0) {
                return lbl.toString().trim();
            }
        } catch (Exception ignored) {
        }
        int dot = pkg.lastIndexOf('.');
        return dot >= 0 && dot < pkg.length() - 1 ? pkg.substring(dot + 1) : pkg;
    }

    private static File vaultFile(Context ctx) {
        return new File(ctx.getFilesDir(), VAULT_FILE);
    }

    private static JSONArray readPrunedUnlocked(Context ctx, boolean[] prunedFlag) {
        JSONArray out = new JSONArray();
        long cutoff = System.currentTimeMillis() - SEVEN_DAYS_MS;
        File f = vaultFile(ctx);
        if (!f.isFile()) return out;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 2_000_000)];
            int n = fis.read(buf);
            if (n <= 0) return out;
            JSONArray raw = new JSONArray(new String(buf, 0, n, StandardCharsets.UTF_8));
            for (int i = 0; i < raw.length(); i++) {
                JSONObject o = raw.optJSONObject(i);
                if (o == null) continue;
                long ts = o.optLong("ts", 0L);
                if (ts > 0 && ts >= cutoff) {
                    out.put(o);
                } else if (prunedFlag != null && prunedFlag.length > 0) {
                    prunedFlag[0] = true;
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void writeUnlocked(Context ctx, JSONArray arr) {
        try (FileOutputStream fos = new FileOutputStream(vaultFile(ctx))) {
            fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception ignored) {
        }
    }

    public static void saveCaptured(Context ctx, String pkg, String appName, String title, String body, long ts) {
        saveCaptured(ctx, pkg, appName, title, body, ts, null);
    }

    public static void saveCaptured(Context ctx, String pkg, String appName, String title, String body, long ts, String googleAccount) {
        synchronized (LOCK) {
            JSONArray cur = readPrunedUnlocked(ctx, null);
            for (int i = 0; i < Math.min(6, cur.length()); i++) {
                JSONObject prev = cur.optJSONObject(i);
                if (prev == null) continue;
                if (pkg.equals(prev.optString("pkg"))
                        && title.equals(prev.optString("title"))
                        && body.equals(prev.optString("body"))
                        && Math.abs(ts - prev.optLong("ts", 0L)) < 6000L) {
                    return;
                }
            }
            JSONArray next = new JSONArray();
            try {
                JSONObject item = new JSONObject();
                item.put("id", "nv_" + ts + "_" + Math.abs((pkg + title).hashCode() % 10000));
                item.put("pkg", pkg);
                item.put("app", appName);
                item.put("title", title);
                item.put("body", body);
                item.put("ts", ts);
                item.put("expiresAt", ts + SEVEN_DAYS_MS);
                if (googleAccount != null && !googleAccount.isEmpty()) {
                    item.put("googleAccount", googleAccount);
                }
                next.put(item);
            } catch (Exception ignored) {
                return;
            }
            for (int i = 0; i < cur.length() && next.length() < MAX_ITEMS; i++) {
                next.put(cur.opt(i));
            }
            writeUnlocked(ctx, next);
        }
    }

    public static String getStoredJson(Context ctx) {
        synchronized (LOCK) {
            boolean[] pruned = new boolean[]{false};
            JSONArray arr = readPrunedUnlocked(ctx, pruned);
            if (pruned[0]) {
                writeUnlocked(ctx, arr);
            }
            return arr.toString();
        }
    }

    public static void deleteById(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        synchronized (LOCK) {
            JSONArray cur = readPrunedUnlocked(ctx, null);
            JSONArray next = new JSONArray();
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && !id.equals(o.optString("id"))) {
                    next.put(o);
                }
            }
            writeUnlocked(ctx, next);
        }
    }

    public static void clearAll(Context ctx) {
        synchronized (LOCK) {
            writeUnlocked(ctx, new JSONArray());
        }
    }
}
