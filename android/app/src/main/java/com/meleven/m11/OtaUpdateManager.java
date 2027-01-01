package com.meleven.m11;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Full Automatic Self-Updater (UI OTA + In-App Native APK Auto-Download & PackageInstaller):
 * 1) UI-only updates (minApkCode <= installedApkCode):
 *    Silently downloads, validates, saves, and hot-applies web/mobile.html with ZERO user clicks!
 * 2) Native Android APK updates (minApkCode > installedApkCode):
 *    - Automatically downloads the signed APK in the background inside the app (no Chrome!).
 *    - Automatically commits it to Android's official PackageInstaller with:
 *        * setAppPackageName(self)
 *        * setRequireUserAction(USER_ACTION_NOT_REQUIRED) on Android 12+
 *        * setRequestUpdateOwnership(true) on Android 14+
 *    - If "Install unknown apps" permission isn't granted yet, caches the downloaded APK, prompts
 *      the user once to enable the toggle, and automatically installs immediately upon return!
 */
public class OtaUpdateManager {

    public interface Callback {
        void onOtaApplied(String newVersion, String notes);
        void onOtaStatus(String state, String msg, String currentVersion);
        void onUpdateAvailable(String kind, String remoteVersion, String downloadUrl, String notes);
        void onDownloadProgress(int pct, String msg);
        void onInstallPermissionNeeded(String remoteVersion, String notes);
    }

    private static final String PREFS = "meleven_auto_ota_v21";
    private static final String KEY_SEEDED_APK = "seeded_apk_code";
    private static final String KEY_UI_VER = "ota_ui_version";
    private static final String KEY_LAST_CHECK = "last_check_ms";
    private static final String KEY_PENDING_APK_PATH = "pending_apk_path";
    private static final String KEY_PENDING_APK_VER = "pending_apk_ver";
    private static final String KEY_PENDING_APK_CODE = "pending_apk_min_code";
    private static final String KEY_LAST_AUTO_PROMPT_VER = "last_auto_prompt_ver";
    private static final String OTA_FILE = "mobile_ota.html";

    private static final String API_MANIFEST_URL =
            "https://api.github.com/repos/tmelih356-star/Meleven-Plan/contents/web/ota.json";
    private static final String API_MOBILE_URL =
            "https://api.github.com/repos/tmelih356-star/Meleven-Plan/contents/web/mobile.html";
    private static final String VERSION_MANIFEST_URL =
            "https://raw.githubusercontent.com/tmelih356-star/Meleven-Plan/main/web/ota.json";
    private static final String FALLBACK_MOBILE_URL =
            "https://raw.githubusercontent.com/tmelih356-star/Meleven-Plan/main/web/mobile.html";
    public static final String RELEASES_PAGE_URL =
            "https://github.com/tmelih356-star/Meleven-Plan/releases/latest";

    private static volatile boolean checking = false;
    private static volatile boolean apkDownloading = false;

    private static File getOtaFile(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "ota");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, OTA_FILE);
    }

    private static File getUpdatesDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        return dir;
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

    public static boolean canInstallPackages(Context ctx) {
        if (ctx == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        try {
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void openInstallPermissionSettings(Context ctx) {
        if (ctx == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                Toast.makeText(ctx, "'Bu kaynaktan izin ver' anahtarını AÇ, geri dönünce güncelleme otomatik kurulur!", Toast.LENGTH_LONG).show();
            }
        } catch (Exception ignored) {}
    }

    public static void clearCachedUpdateApks(Context ctx) {
        if (ctx == null) return;
        try {
            File dir = getUpdatesDir(ctx);
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f != null && f.isFile()) f.delete();
                }
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_PENDING_APK_PATH)
                    .remove(KEY_PENDING_APK_VER)
                    .remove(KEY_PENDING_APK_CODE)
                    .apply();
        } catch (Exception ignored) {}
    }

    public static boolean hasReadyPendingApk(Context ctx, int currentApkCode) {
        if (ctx == null) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String p = sp.getString(KEY_PENDING_APK_PATH, "");
        int minCode = sp.getInt(KEY_PENDING_APK_CODE, 0);
        if (p == null || p.isEmpty() || minCode <= currentApkCode) {
            if (minCode > 0 && minCode <= currentApkCode) clearCachedUpdateApks(ctx);
            return false;
        }
        File f = new File(p);
        return isValidApkFile(f);
    }

    public static String getCurrentUiVersion(Context ctx, String fallbackApkName) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String v = sp.getString(KEY_UI_VER, "");
        if (v != null && !v.isEmpty()) return v;
        return (fallbackApkName != null && !fallbackApkName.isEmpty()) ? (fallbackApkName + ".0") : "24.0.0";
    }

    public static String readCachedOtaHtmlIfNewer(Context ctx, int apkVersionCode, String apkVersionName) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int seededApk = sp.getInt(KEY_SEEDED_APK, 0);
            File f = getOtaFile(ctx);

            if (apkVersionCode > seededApk) {
                if (f.exists()) f.delete();
                clearCachedUpdateApks(ctx);
                sp.edit()
                        .putInt(KEY_SEEDED_APK, apkVersionCode)
                        .putString(KEY_UI_VER, (apkVersionName != null ? apkVersionName : "24.0") + ".0")
                        .apply();
                return null;
            }

            if (f.isFile() && f.length() > 20_000 && f.length() < 2_500_000) {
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
        return (System.currentTimeMillis() - last) > 8_000L;
    }

    /**
     * Zero-cache, zero-rate-limit instant check via GitHub Releases HTTP 302 redirect!
     * Unlike raw.githubusercontent.com (which Fastly CDN caches for up to 5 minutes),
     * /releases/latest points to the new tag the EXACT second the APK release finishes publishing.
     */
    private static String fetchLatestReleaseTag() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(RELEASES_PAGE_URL).openConnection();
            c.setRequestMethod("HEAD");
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("User-Agent", "MelevenPlan/30.0");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                if (loc != null) {
                    int idx = loc.lastIndexOf("/tag/");
                    if (idx >= 0) {
                        String tag = loc.substring(idx + 5).trim();
                        int q = tag.indexOf('?');
                        if (q >= 0) tag = tag.substring(0, q);
                        return tag;
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return "";
    }

    private static int parseVersionCodeFromTag(String tag) {
        if (tag == null) return 0;
        String clean = tag.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        String[] parts = clean.split("\\.");
        if (parts.length == 0) return 0;
        try {
            int maj = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
            int min = parts.length > 1 ? Integer.parseInt(parts[1].replaceAll("[^0-9]", "")) : 0;
            return maj * 10 + Math.min(9, Math.max(0, min));
        } catch (Exception ignored) {
            return 0;
        }
    }

    /**
     * Checks GitHub Releases latest tag FIRST (0-second cache, guaranteed APK attached),
     * then ota.json for release notes or UI-only hot-updates:
     * - If native APK update -> automatically downloads APK in-app AND installs via PackageInstaller!
     * - If UI-only update -> downloads and applies silently with 0 taps.
     */
    public static void checkAndApplyAutoAsync(
            Context ctx,
            Handler mainHandler,
            int currentApkCode,
            String currentApkName,
            boolean manual,
            Callback cb
    ) {
        if (checking || apkDownloading) return;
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

        final Context appCtx = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                SharedPreferences sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                sp.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply();

                // STEP 1: Read ota.json via zero-cache GitHub Contents API first (instant, honors minApkCode so UI-only updates NEVER trigger Play Protect APK scan!)
                JSONObject manifest = null;
                try {
                    String apiManifest = httpGetGithubRaw(API_MANIFEST_URL, 6500);
                    if (apiManifest != null && apiManifest.trim().startsWith("{")) {
                        manifest = new JSONObject(apiManifest);
                    }
                } catch (Exception ignored) {}
                if (manifest == null) {
                    try {
                        String rawManifest = httpGetString(VERSION_MANIFEST_URL + "?t=" + System.currentTimeMillis(), 7000);
                        if (rawManifest != null && rawManifest.trim().startsWith("{")) {
                            manifest = new JSONObject(rawManifest);
                        }
                    } catch (Exception ignored) {}
                }

                // Fallback to zero-cache Releases redirect if manifest endpoints were unreachable
                if (manifest == null) {
                    String latestTag = fetchLatestReleaseTag();
                    int releaseApkCode = parseVersionCodeFromTag(latestTag);
                    if (releaseApkCode > currentApkCode && !latestTag.isEmpty()) {
                        String cleanVer = latestTag.startsWith("v") || latestTag.startsWith("V") ? latestTag.substring(1) : latestTag;
                        String releaseApkUrl = "https://github.com/tmelih356-star/Meleven-Plan/releases/download/" + latestTag + "/Meleven-Plan.apk";
                        String releaseNotes = "Meleven Plan " + latestTag + " hazır — otomatik indiriliyor...";
                        if (cb != null) {
                            mainHandler.post(() -> cb.onUpdateAvailable("apk", cleanVer, releaseApkUrl, releaseNotes));
                        }
                        checking = false;
                        downloadAndInstallApkAsync(appCtx, mainHandler, releaseApkUrl, cleanVer, releaseApkCode, releaseNotes, manual, cb);
                        return;
                    }
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("error", "Güncelleme sunucusuna ulaşılamadı (v" + curVer + ").", curVer));
                    }
                    return;
                }

                String remoteVer = manifest.optString("uiVersion", "").trim();
                int minApk = manifest.optInt("minApkCode", 0);
                String mobileUrl = manifest.optString("mobileUrl", FALLBACK_MOBILE_URL).trim();
                if (mobileUrl.isEmpty()) mobileUrl = FALLBACK_MOBILE_URL;
                String apkUrl = manifest.optString("apkUrl", "").trim();
                String releaseUrl = manifest.optString("releaseUrl", RELEASES_PAGE_URL).trim();
                String notes = manifest.optString("notes", "").trim();

                if (remoteVer.isEmpty()) {
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("uptodate", "✅ Uygulaman güncel (v" + curVer + ")", curVer));
                    }
                    return;
                }

                // CASE 1: Native Android APK upgrade ONLY when minApkCode > currentApkCode!
                // Wait for GitHub Releases latest tag >= minApk so mid-build pushes never 404.
                if (minApk > currentApkCode) {
                    String latestTag = fetchLatestReleaseTag();
                    int releaseApkCode = parseVersionCodeFromTag(latestTag);
                    String targetUrl = apkUrl;
                    String targetVer = remoteVer;
                    int targetCode = minApk;
                    if (releaseApkCode >= minApk && !latestTag.isEmpty()) {
                        targetUrl = "https://github.com/tmelih356-star/Meleven-Plan/releases/download/" + latestTag + "/Meleven-Plan.apk";
                        targetCode = releaseApkCode;
                    } else if (releaseApkCode > currentApkCode && !latestTag.isEmpty()) {
                        // A slightly older published release is ready while the newest build is still compiling
                        targetUrl = "https://github.com/tmelih356-star/Meleven-Plan/releases/download/" + latestTag + "/Meleven-Plan.apk";
                        targetVer = latestTag.startsWith("v") || latestTag.startsWith("V") ? latestTag.substring(1) : latestTag;
                        targetCode = releaseApkCode;
                    }
                    if (targetUrl != null && targetUrl.startsWith("https://")) {
                        final String fVer = targetVer;
                        final String fUrl = targetUrl;
                        final String fNotes = notes;
                        if (cb != null) {
                            mainHandler.post(() -> cb.onUpdateAvailable("apk", fVer, fUrl, fNotes));
                        }
                        checking = false;
                        downloadAndInstallApkAsync(appCtx, mainHandler, fUrl, fVer, targetCode, fNotes, manual, cb);
                        return;
                    }
                }

                // CASE 2: Already on latest UI & APK version
                if (remoteVer.equals(curVer)) {
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("uptodate", "✅ Uygulaman en güncel sürümde (v" + curVer + ")", curVer));
                    }
                    return;
                }

                // CASE 3: Silent Instant UI Hot-OTA (NO APK install, ZERO Play Protect scan popup, 0 taps!)
                if (manual && cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("downloading", "⚡ v" + remoteVer + " sessizce güncelleniyor...", curVer));
                }
                String html = null;
                try {
                    html = httpGetGithubRaw(API_MOBILE_URL, 14000);
                } catch (Exception ignored) {}
                if (!isValidMobileHtml(html)) {
                    html = httpGetString(mobileUrl + "?t=" + System.currentTimeMillis(), 15000);
                }
                if (!isValidMobileHtml(html)) {
                    if (manual && cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("error", "Güncelleme doğrulanamadı, mevcut sürüm korundu.", curVer));
                    }
                    return;
                }

                File target = getOtaFile(appCtx);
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
        }, "Meleven-AutoOtaCheck").start();
    }

    /**
     * Automatically downloads the signed APK to private cache and commits it into Android's PackageInstaller.
     */
    public static void downloadAndInstallApkAsync(
            Context ctx,
            Handler mainHandler,
            String apkUrl,
            String remoteVer,
            int minApkCode,
            String notes,
            boolean userInitiated,
            Callback cb
    ) {
        if (ctx == null || apkUrl == null || !apkUrl.startsWith("https://")) return;
        if (apkDownloading) return;
        apkDownloading = true;

        final Context appCtx = ctx.getApplicationContext();
        final String safeVer = (remoteVer != null && !remoteVer.isEmpty()) ? remoteVer : "yeni";

        new Thread(() -> {
            try {
                File dir = getUpdatesDir(appCtx);
                String safeName = "meleven_" + safeVer.replaceAll("[^0-9A-Za-z._-]", "_") + ".apk";
                File apkFile = new File(dir, safeName);

                // Reuse already-downloaded valid APK if present!
                if (!isValidApkFile(apkFile)) {
                    if (cb != null) {
                        mainHandler.post(() -> cb.onDownloadProgress(5, "⬇️ Meleven Plan v" + safeVer + " otomatik indiriliyor..."));
                    }
                    downloadFileWithProgress(apkUrl, apkFile, (pct) -> {
                        if (cb != null) {
                            mainHandler.post(() -> cb.onDownloadProgress(pct, "⬇️ v" + safeVer + " otomatik indiriliyor... %" + pct));
                        }
                    });
                }

                if (!isValidApkFile(apkFile)) {
                    if (apkFile.exists()) apkFile.delete();
                    if (cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("apk_needed", "⚠️ APK indirilemedi — tekrar dene.", safeVer));
                    }
                    return;
                }

                // Persist ready APK so if user grants permission now, onResume installs it immediately!
                SharedPreferences sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                sp.edit()
                        .putString(KEY_PENDING_APK_PATH, apkFile.getAbsolutePath())
                        .putString(KEY_PENDING_APK_VER, safeVer)
                        .putInt(KEY_PENDING_APK_CODE, minApkCode)
                        .apply();

                // Check "Install unknown apps" permission for this app
                if (!canInstallPackages(appCtx)) {
                    if (cb != null) {
                        mainHandler.post(() -> {
                            cb.onInstallPermissionNeeded(safeVer, notes != null ? notes : "");
                            cb.onOtaStatus("perm_needed", "🔓 v" + safeVer + " indirildi! Otomatik kurulum iznini 1 kez aç.", safeVer);
                        });
                    }
                    if (userInitiated) {
                        mainHandler.post(() -> openInstallPermissionSettings(appCtx));
                    }
                    return;
                }

                // Avoid spamming confirmation popup repeatedly on every resume if user just dismissed it for same version
                String lastAutoVer = sp.getString(KEY_LAST_AUTO_PROMPT_VER, "");
                if (!userInitiated && safeVer.equals(lastAutoVer)) {
                    if (cb != null) {
                        mainHandler.post(() -> cb.onOtaStatus("apk_needed", "⚡ v" + safeVer + " hazır — kurmak için Yükle'ye dokun!", safeVer));
                    }
                    return;
                }
                sp.edit().putString(KEY_LAST_AUTO_PROMPT_VER, safeVer).apply();

                if (cb != null) {
                    mainHandler.post(() -> cb.onDownloadProgress(98, "⚙️ Meleven Plan v" + safeVer + " otomatik kuruluyor..."));
                }
                commitApkViaPackageInstaller(appCtx, apkFile);
            } catch (Exception e) {
                if (cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("apk_needed", "⚠️ İndirme hatası: " + e.getMessage(), safeVer));
                }
            } finally {
                apkDownloading = false;
            }
        }, "Meleven-ApkAutoDownload").start();
    }

    /**
     * Immediately installs an already-downloaded pending APK once permission is granted (called onResume!).
     */
    public static boolean tryInstallPendingApkNow(Context ctx, Handler mainHandler, Callback cb) {
        if (ctx == null || apkDownloading || !canInstallPackages(ctx)) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String path = sp.getString(KEY_PENDING_APK_PATH, "");
        String ver = sp.getString(KEY_PENDING_APK_VER, "yeni");
        if (path == null || path.isEmpty()) return false;
        File apkFile = new File(path);
        if (!isValidApkFile(apkFile)) return false;

        final Context appCtx = ctx.getApplicationContext();
        sp.edit().putString(KEY_LAST_AUTO_PROMPT_VER, ver).apply();
        if (cb != null) {
            mainHandler.post(() -> cb.onDownloadProgress(98, "⚙️ Meleven Plan v" + ver + " kuruluyor..."));
        }
        new Thread(() -> {
            try {
                commitApkViaPackageInstaller(appCtx, apkFile);
            } catch (Exception e) {
                if (cb != null) {
                    mainHandler.post(() -> cb.onOtaStatus("apk_needed", "⚠️ Kurulum başlatılamadı: " + e.getMessage(), ver));
                }
            }
        }, "Meleven-PendingInstall").start();
        return true;
    }

    /**
     * Official Android PackageInstaller self-update session:
     * - Streams APK directly into OS PackageInstaller (zero FileProvider / external storage needed!)
     * - Sets USER_ACTION_NOT_REQUIRED (API 31+) & setRequestUpdateOwnership(true) (API 34+)
     *   so Android 12-15 silently installs subsequent self-updates without prompting!
     * - Falls back cleanly via UpdateInstallReceiver to Android's native 1-tap "Güncelle" dialog when required.
     */
    private static void commitApkViaPackageInstaller(Context appCtx, File apkFile) throws Exception {
        PackageInstaller piMgr = appCtx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
        );
        params.setAppPackageName(appCtx.getPackageName());
        params.setSize(apkFile.length());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        if (Build.VERSION.SDK_INT >= 34) {
            params.setRequestUpdateOwnership(true);
        }

        int sessionId = piMgr.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = piMgr.openSession(sessionId);
            try (InputStream in = new BufferedInputStream(new FileInputStream(apkFile), 32768);
                 OutputStream out = session.openWrite("meleven_plan_update.apk", 0, apkFile.length())) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            }

            // Explicit Broadcast Intent + FLAG_MUTABLE (required on API 31-35 so OS attaches EXTRA_STATUS & EXTRA_INTENT!)
            Intent cbIntent = new Intent(appCtx, UpdateInstallReceiver.class);
            cbIntent.setAction(UpdateInstallReceiver.ACTION_INSTALL_RESULT);
            int pFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                pFlags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pending = PendingIntent.getBroadcast(appCtx, sessionId, cbIntent, pFlags);
            session.commit(pending.getIntentSender());
        } catch (Exception e) {
            try { piMgr.abandonSession(sessionId); } catch (Exception ignored) {}
            throw e;
        } finally {
            if (session != null) {
                try { session.close(); } catch (Exception ignored) {}
            }
        }
    }

    private interface ProgressSink {
        void onProgress(int pct);
    }

    private static void downloadFileWithProgress(String urlStr, File destFile, ProgressSink sink) throws Exception {
        File tmp = new File(destFile.getParentFile(), destFile.getName() + ".part");
        HttpURLConnection conn = null;
        String currentUrl = urlStr;
        // Follow up to 5 HTTPS redirects manually too (GitHub Releases redirects to objects.githubusercontent.com!)
        for (int hop = 0; hop < 6; hop++) {
            conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", "MelevenPlan/24.0");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new RuntimeException("Redirect missing location");
                currentUrl = loc;
                continue;
            }
            if (code != 200) {
                conn.disconnect();
                throw new RuntimeException("HTTP " + code);
            }
            break;
        }
        if (conn == null) throw new RuntimeException("Connection failed");

        try {
            long total = conn.getContentLengthLong();
            long read = 0;
            int lastPct = -1;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 32768);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    read += n;
                    if (total > 0 && sink != null) {
                        int pct = (int) Math.min(95, (read * 95L) / total);
                        if (pct >= lastPct + 4) {
                            lastPct = pct;
                            sink.onProgress(pct);
                        }
                    }
                }
                fos.flush();
            }
            if (destFile.exists()) destFile.delete();
            if (!tmp.renameTo(destFile)) {
                try (FileInputStream fis = new FileInputStream(tmp);
                     FileOutputStream fos = new FileOutputStream(destFile)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = fis.read(buf)) > 0) fos.write(buf, 0, n);
                    fos.flush();
                }
                tmp.delete();
            }
        } finally {
            conn.disconnect();
            if (tmp.exists()) tmp.delete();
        }
    }

    private static boolean isValidApkFile(File f) {
        if (f == null || !f.isFile() || f.length() < 80_000L) return false;
        try (FileInputStream fis = new FileInputStream(f)) {
            int b0 = fis.read();
            int b1 = fis.read();
            return b0 == 'P' && b1 == 'K'; // Standard APK (ZIP) magic bytes
        } catch (Exception ignored) {
            return false;
        }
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

    private static String httpGetGithubRaw(String urlStr, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(6500);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("Accept", "application/vnd.github.v3.raw");
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("User-Agent", "MelevenPlan/32.0");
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

    private static String httpGetString(String urlStr, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(7000);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("User-Agent", "MelevenPlan/24.0");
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
