package com.meleven.m11;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Handler;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Automatic Over-The-Air (OTA) UI Updater + Clean Release Checker for Meleven Plan.
 * - Whenever the phone is online and the user opens the app, checks web/ota.json silently.
 * - For UI/feature updates (minApkCode <= installedApkCode), automatically downloads, validates,
 *   saves, and applies the latest mobile.html with ZERO user clicks and ZERO APK reinstall!
 * - For native Android APK upgrades (minApkCode > installedApkCode), alerts the user and opens
 *   the direct signed APK download in the browser (zero REQUEST_INSTALL_PACKAGES -> Play Protect clean!).
 */
public class OtaUpdateManager {

    public interface Callback {
        void onOtaApplied(String newVersion, String notes);
        void onOtaStatus(String state, String msg, String currentVersion);
        void onUpdateAvailable(String kind, String remoteVersion, String downloadUrl, String notes);
    }

    private static final String PREFS = "meleven_auto_ota_v21";
    private static final String KEY_SEEDED_APK = "seeded_apk_code";
    private static final String KEY_UI_VER = "ota_ui_version";
    private static final String KEY_LAST_CHECK = "last_check_ms";
    private static final String OTA_FILE = "mobile_ota.html";

    private static final String VERSION_MANIFEST_URL =
            "https://raw.githubusercontent.com/tmelih356-star/Meleven-Plan/main/web/ota.json";
    private static final String FALLBACK_MOBILE_URL =
            "https://raw.githubusercontent.com/tmelih356-star/Meleven-Plan/main/web/mobile.html";
    public static final String RELEASES_PAGE_URL =
            "https://github.com/tmelih356-star/Meleven-Plan/releases/latest";

    private static volatile boolean checking = false;

    private static File getOtaFile(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "ota");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, OTA_FILE);
    }

    public static boolean isOnline(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception ignored) {
            return true;
        }
    }

    public static String getCurrentUiVersion(Context ctx, String fallbackApkName) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String v = sp.getString(KEY_UI_VER, "");
        if (v != null && !v.isEmpty()) return v;
        return (fallbackApkName != null && !fallbackApkName.isEmpty()) ? (fallbackApkName + ".0") : "21.3.0";
    }

    /**
     * Returns the OTA-updated mobile.html content if one exists for the current APK version;
     * otherwise clears any stale OTA from an older APK and returns null so bundled assets load.
     */
    public static String readCachedOtaHtmlIfNewer(Context ctx, int apkVersionCode, String apkVersionName) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int seededApk = sp.getInt(KEY_SEEDED_APK, 0);
            File f = getOtaFile(ctx);

            if (apkVersionCode > seededApk) {
                // Fresh APK was installed -> clear old cached OTA so bundled assets take priority
                if (f.exists()) f.delete();
                sp.edit()
                        .putInt(KEY_SEEDED_APK, apkVersionCode)
                        .putString(KEY_UI_VER, (apkVersionName != null ? apkVersionName : "21.3") + ".0")
                        .apply();
                return null;
            }

            if (f.isFile() && f.length() > 20_000 && f.length() < 2_000_000) {
                try (FileInputStream fis = new FileInputStream(f)) {
                    byte[] buf = new byte[(int) f.length()];
                    int off = 0;
                    while (off < buf.length) {
                        int n = fis.read(buf, off, buf.length - off);
                        if (n <= 0) break;
                        off += n;
                    }
                    String html = new String(buf, 0, off, StandardCharsets.UTF_8);
                    if (isValidMobileHtml(html)) {
                        return html;
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static boolean shouldAutoCheck(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long last = sp.getLong(KEY_LAST_CHECK, 0L);
        return (System.currentTimeMillis() - last) > 30_000L; // 30s throttle on resume
    }

    public static void checkAndApplyAutoAsync(
            Context ctx,
            Handler mainHandler,
            int currentApkCode,
            String currentApkName,
            boolean manual,
            Callback cb
    ) {
        if (checking) return;
        final String curVer = getCurrentUiVersion(ctx, currentApkName);
        if (!isOnline(ctx)) {
            if (manual && cb != null) {
                mainHandler.post(() -> cb.onOtaStatus("error", "İnternet bağlantısı yok (v" + curVer + ").", curVer));
            }
            return;
        }
        checking = true;
        if (manual && cb != null) {
            mainHandler.post(() -> cb.onOtaStatus("checking", "🔄 Güncellemeler kontrol ediliyor...", curVer));
        }

        new Thread(() -> {
            try {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                sp.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply();

                String manifestStr = httpGetString(VERSION_MANIFEST_URL + "?t=" + System.currentTimeMillis(), 8000);
                JSONObject manifest = new JSONObject(manifestStr);
                String remoteVer = manifest.optString("uiVersion", "").trim();
                int minApk = manifest.optInt("minApkCode", 0);
                String mobileUrl = manifest.optString("mobileUrl", FALLBACK_MOBILE_URL).trim();
                if (mobileUrl.isEmpty()) mobileUrl = FALLBACK_MOBILE_URL;
                String apkUrl = manifest.optString("apkUrl", "").trim();
                String releaseUrl = manifest.optString("releaseUrl", RELEASES_PAGE_URL).trim();
                String downloadUrl = !apkUrl.isEmpty() ? apkUrl : (!releaseUrl.isEmpty() ? releaseUrl : RELEASES_PAGE_URL);
                String notes = manifest.optString("notes", "").trim();

                if (remoteVer.isEmpty()) {
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("uptodate", "✅ Uygulaman güncel (v" + curVer + ")", curVer));
                    }
                    return;
                }

                // Native APK update needed (only when Java/Manifest changes)
                if (minApk > currentApkCode) {
                    if (cb != null) {
                        String msg = "⬆ Yeni Meleven Plan v" + remoteVer + " APK hazır — indirmek için Yükle'ye dokun!";
                        mainHandler.post(() -> {
                            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                            cb.onUpdateAvailable("apk", remoteVer, downloadUrl, notes);
                            cb.onOtaStatus("apk_needed", msg, curVer);
                        });
                    }
                    return;
                }

                // Already on latest UI version
                if (remoteVer.equals(curVer)) {
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("uptodate", "✅ Uygulaman en güncel sürümde (v" + curVer + ")", curVer));
                    }
                    return;
                }

                // Newer UI update available -> download & apply AUTOMATICALLY on launch!
                if (manual && cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("downloading", "⚡ v" + remoteVer + " otomatik indiriliyor...", curVer));
                }
                String html = httpGetString(mobileUrl + "?t=" + System.currentTimeMillis(), 15000);
                if (!isValidMobileHtml(html)) {
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("error", "Güncelleme doğrulanamadı, mevcut sürüm korundu.", curVer));
                    }
                    return;
                }

                File target = getOtaFile(ctx);
                File tmp = new File(target.getParentFile(), OTA_FILE + ".tmp");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(html.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target)) {
                    try (FileOutputStream fos = new FileOutputStream(target)) {
                        fos.write(html.getBytes(StandardCharsets.UTF_8));
                        fos.flush();
                    }
                    tmp.delete();
                }

                sp.edit()
                        .putInt(KEY_SEEDED_APK, currentApkCode)
                        .putString(KEY_UI_VER, remoteVer)
                        .apply();

                if (cb != null) {
                    mainHandler.post(() -> cb.onOtaApplied(remoteVer, notes));
                }
            } catch (Exception e) {
                if (manual && cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("error", "Güncelleme kontrol edilemedi (v" + curVer + ").", curVer));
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

    private static boolean isValidMobileHtml(String html) {
        if (html == null || html.length() < 20_000) return false;
        String head = html.substring(0, Math.min(250, html.length())).toLowerCase();
        return head.contains("<!doctype html") && html.contains("</html>") && html.contains("STORAGE_KEY");
    }

    private static String httpGetString(String urlStr, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(7000);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("User-Agent", "MelevenPlan/21.3");
            int code = c.getResponseCode();
            if (code != 200) throw new RuntimeException("HTTP " + code);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
            }
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }
}
