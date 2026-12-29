package com.meleven.m11;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Clean On-Device 7-Day Notification Vault (zero sensitive system listener permissions!).
 * Stores all Meleven Plan alarms, Multi-Email (Gmail/IMAP) alerts, and connected Google Account
 * Calendar/Email notifications locally and automatically prunes entries older than 7 days.
 */
public class NotificationVaultStore {

    private static final String VAULT_FILE = "notif_vault.json";
    private static final long SEVEN_DAYS_MS = 7L * 24L * 3600L * 1000L;
    private static final int MAX_ITEMS = 400;
    private static final Object LOCK = new Object();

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
        } catch (Exception ignored) {}
        return out;
    }

    private static void writeUnlocked(Context ctx, JSONArray arr) {
        try (FileOutputStream fos = new FileOutputStream(vaultFile(ctx))) {
            fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception ignored) {}
    }

    public static void saveCaptured(Context ctx, String pkg, String appName, String title, String body, long ts) {
        saveCaptured(ctx, pkg, appName, title, body, ts, null);
    }

    public static void saveCaptured(Context ctx, String pkg, String appName, String title, String body, long ts, String googleAccount) {
        if (ctx == null) return;
        String safeTitle = title != null ? title.trim() : "";
        String safeBody = body != null ? body.trim() : "";
        if (safeTitle.isEmpty() && safeBody.isEmpty()) return;
        if (safeTitle.length() > 160) safeTitle = safeTitle.substring(0, 160);
        if (safeBody.length() > 600) safeBody = safeBody.substring(0, 600);

        synchronized (LOCK) {
            JSONArray cur = readPrunedUnlocked(ctx, null);
            for (int i = 0; i < Math.min(8, cur.length()); i++) {
                JSONObject prev = cur.optJSONObject(i);
                if (prev == null) continue;
                if (pkg.equals(prev.optString("pkg"))
                        && safeTitle.equals(prev.optString("title"))
                        && safeBody.equals(prev.optString("body"))
                        && Math.abs(ts - prev.optLong("ts", 0L)) < 8000L) {
                    return;
                }
            }
            JSONArray next = new JSONArray();
            try {
                JSONObject item = new JSONObject();
                item.put("id", "nv_" + ts + "_" + Math.abs((pkg + safeTitle).hashCode() % 10000));
                item.put("pkg", pkg);
                item.put("app", appName != null ? appName : "Meleven Plan");
                item.put("title", safeTitle);
                item.put("body", safeBody);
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

        MainActivity act = MainActivity.getForegroundActivity();
        if (act != null) {
            act.notifyCapturedNotificationsChanged();
        }
    }

    public static String getStoredJson(Context ctx) {
        synchronized (LOCK) {
            boolean[] pruned = new boolean[]{false};
            JSONArray arr = readPrunedUnlocked(ctx, pruned);
            if (pruned[0]) writeUnlocked(ctx, arr);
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
