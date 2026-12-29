package com.meleven.m11;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Clean, read-only GitHub release version checker for Meleven Plan.
 * Never downloads or executes remote code or APKs inside the app (Play Protect clean!).
 * Opens the official GitHub Releases page in the user's browser when a newer version is available.
 */
public class OtaUpdateManager {

    public interface Callback {
        void onOtaStatus(String state, String msg, String currentVersion);
        void onUpdateAvailable(String kind, String remoteVersion, String releasePageUrl, String notes);
    }

    private static final String PREFS = "meleven_ver_check_v19";
    private static final String KEY_LAST_CHECK = "last_check_ms";

    private static final String VERSION_MANIFEST_URL =
            "https://raw.githubusercontent.com/tmelih356-star/Meleven-Plan/main/web/ota.json";
    public static final String RELEASES_PAGE_URL =
            "https://github.com/tmelih356-star/Meleven-Plan/releases/latest";

    private static volatile boolean checking = false;

    public static boolean shouldAutoCheck(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long last = sp.getLong(KEY_LAST_CHECK, 0L);
        return (System.currentTimeMillis() - last) > 120_000L;
    }

    public static void checkVersionAsync(
            Context ctx,
            Handler mainHandler,
            int currentApkCode,
            String currentApkName,
            boolean manual,
            Callback cb
    ) {
        if (checking) return;
        checking = true;
        final String curVer = currentApkName != null ? currentApkName : "19.0";
        if (manual && cb != null) {
            mainHandler.post(() -> cb.onOtaStatus("checking", "🔄 Yeni sürüm kontrol ediliyor...", curVer));
        }

        new Thread(() -> {
            try {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                        .apply();

                String manifestStr = httpGetString(VERSION_MANIFEST_URL + "?t=" + System.currentTimeMillis(), 8000);
                JSONObject manifest = new JSONObject(manifestStr);
                String remoteVer = manifest.optString("uiVersion", "").trim();
                int remoteCode = manifest.optInt("minApkCode", 0);
                String releaseUrl = manifest.optString("releaseUrl", RELEASES_PAGE_URL).trim();
                if (releaseUrl.isEmpty()) releaseUrl = RELEASES_PAGE_URL;
                String notes = manifest.optString("notes", "").trim();

                if (remoteCode > currentApkCode && !remoteVer.isEmpty()) {
                    if (cb != null) {
                        String finalUrl = releaseUrl;
                        String msg = "⬆ Yeni sürüm hazır (v" + remoteVer + ") — tarayıcıda indirmek için Yükle'ye dokun!";
                        mainHandler.post(() -> {
                            cb.onUpdateAvailable("release", remoteVer, finalUrl, notes);
                            cb.onOtaStatus("apk_needed", msg, curVer);
                        });
                    }
                    return;
                }

                if (manual && cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("uptodate", "✅ Uygulaman güncel (v" + curVer + ")", curVer));
                }
            } catch (Exception e) {
                if (manual && cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("error", "İnternet bağlantısı yok (v" + curVer + ").", curVer));
                }
            } finally {
                checking = false;
            }
        }).start();
    }

    public static void openReleasesInBrowser(Context ctx, String url) {
        try {
            String target = (url != null && url.startsWith("https://")) ? url : RELEASES_PAGE_URL;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    private static String httpGetString(String urlStr, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(7000);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("User-Agent", "MelevenPlan/19.0");
            int code = c.getResponseCode();
            if (code != 200) throw new RuntimeException("HTTP " + code);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[4096];
                int n;
                while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
            }
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }
}
