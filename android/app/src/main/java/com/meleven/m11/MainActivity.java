package com.meleven.m11;

import android.accounts.AccountManager;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.Calendar;

/**
 * Meleven Plan — Clean Standalone Personal Android App:
 * - Smart Planner & Multi-Time/Day Exact Alarms
 * - Samsung Galaxy Watch 6 / Wear OS Bridged Notifications (+15 min Snooze & Dismiss)
 * - Direct Mobile Google Account Sync (Live Gmail/Calendar/Google Alerts + CalendarContract)
 * - Multi-Account TLS IMAP Email Inbox
 * - 7-Day Auto-Pruning Phone Notification Vault
 * - Dynamic Color-Synced Adaptive Logo #03 & Live Theme Studio
 */
public class MainActivity extends Activity {

    private static final String PREFS = "meleven_plan_prefs";
    private static final String KEY_ASKED_NOTIF = "asked_notif_perm_v18";
    private static final int REQ_NOTIF_PERM = 1001;
    private static final int REQ_FILE_CHOOSER = 2001;
    private static final int REQ_GOOGLE_ACCOUNT_PICKER = 4001;
    private static final int REQ_CALENDAR_PERM = 4002;
    private static final int REQ_BT_CONNECT_PERM = 4003;
    private static final int REQ_BT_ENABLE = 4004;
    private static final int REQ_VOICE_INPUT = 4005;
    private static final int REQ_RECORD_AUDIO_PERM = 4006;

    private WebView webView;
    private M11VoiceEngine m11VoiceEngine;
    private boolean pendingStartVoiceAfterPerm = false;
    private ValueCallback<Uri[]> filePathCallback;
    private String pendingReleaseUrl = OtaUpdateManager.RELEASES_PAGE_URL;
    private String pendingApkVersion = "";
    private String pendingApkNotes = "";
    private String pendingOpenTab = "";
    private boolean launchOtaTriggered = false;
    private boolean waitingInstallPermReturn = false;
    private boolean pendingAutoWatchConnect = false;
    private boolean btReceiverRegistered = false;
    private long lastBackPressMs = 0L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static volatile MainActivity foregroundActivity = null;

    public static void notifyInstallUiProgress(int pct, String msg) {
        MainActivity fg = foregroundActivity;
        if (fg == null) return;
        fg.mainHandler.post(() -> {
            if (fg.webView != null) {
                fg.webView.evaluateJavascript(
                        "if(window.onAndroidApkProgress){window.onAndroidApkProgress(" + pct + ",'" + jsEscape(msg) + "');}",
                        null
                );
            }
        });
    }

    public static void notifyInstallUiState(String state, String msg) {
        MainActivity fg = foregroundActivity;
        if (fg == null) return;
        fg.mainHandler.post(() -> {
            if (fg.webView != null) {
                String curVer = OtaUpdateManager.getCurrentUiVersion(fg, fg.getApkVersionName());
                fg.webView.evaluateJavascript(
                        "if(window.onAndroidOtaStatus){window.onAndroidOtaStatus('" + jsEscape(state) + "','" + jsEscape(msg) + "','" + jsEscape(curVer) + "');}",
                        null
                );
            }
        });
    }

    private final BroadcastReceiver btStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String act = intent.getAction();
            if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(act)) {
                int st = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
                if (st == BluetoothDevice.BOND_BONDED) {
                    BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (dev != null && dev.getAddress() != null) {
                        String boundAddr = WatchBridgeHelper.getBoundWatchAddress(MainActivity.this);
                        if (boundAddr.equalsIgnoreCase(dev.getAddress())) {
                            WatchBridgeHelper.connectAndBindWatchAsync(MainActivity.this, dev.getAddress(), WatchBridgeHelper.getBoundWatchName(MainActivity.this), resJson -> {
                                final String safe = safeJson(resJson);
                                mainHandler.post(() -> {
                                    if (webView != null) {
                                        webView.evaluateJavascript("if(window.onNativeWatchConnected){window.onNativeWatchConnected(" + safe + ");}", null);
                                    }
                                });
                            });
                            return;
                        }
                    }
                }
            }
            pushWatchStatusToWeb(false);
        }
    };

    private void pushWatchStatusToWeb(boolean toastResult) {
        final String wJson = safeJson(WatchBridgeHelper.getWatchStatusJson(this));
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeWatchStatus){window.onNativeWatchStatus(" + wJson + "," + toastResult + ");}", null);
            }
        });
    }

    private void continueAutoWatchConnectFlow() {
        if (Build.VERSION.SDK_INT >= 31 && (!WatchBridgeHelper.hasBluetoothConnectPermission(this) || !WatchBridgeHelper.hasBluetoothScanPermission(this))) {
            pendingAutoWatchConnect = true;
            requestPermissions(new String[]{
                    "android.permission.BLUETOOTH_CONNECT",
                    "android.permission.BLUETOOTH_SCAN"
            }, REQ_BT_CONNECT_PERM);
            return;
        }
        if (!WatchBridgeHelper.isBluetoothEnabled(this)) {
            pendingAutoWatchConnect = true;
            try {
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT_ENABLE);
            } catch (Exception e) {
                WatchBridgeHelper.openBluetoothSettings(this);
            }
            return;
        }
        pendingAutoWatchConnect = false;
        pushWatchStatusToWeb(true);
        WatchBridgeHelper.startNearbyWatchScan(this, scanJson -> {
            final String safe = safeJson(scanJson);
            mainHandler.post(() -> {
                if (webView != null) {
                    webView.evaluateJavascript("if(window.onNativeBluetoothScanUpdate){window.onNativeBluetoothScanUpdate(" + safe + ");}", null);
                }
            });
        });
    }

    public static MainActivity getForegroundActivity() {
        return foregroundActivity;
    }

    public void notifyCapturedNotificationsChanged() {
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeNotifsUpdated){window.onNativeNotifsUpdated();}", null);
            }
        });
    }

    public void notifyGoogleAccountDataChanged() {
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeGoogleUpdated){window.onNativeGoogleUpdated();}", null);
            }
        });
    }

    public void notifyEmailsUpdated(String resJson) {
        final String safe = safeJson(resJson);
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeEmailsSynced){window.onNativeEmailsSynced(" + safe + ");}", null);
            }
        });
    }

    public void notifyM11TrackersSynced(String resJson) {
        final String safe = safeJson(resJson);
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeM11TrackersSynced){window.onNativeM11TrackersSynced(" + safe + ");}", null);
            }
        });
    }

    private void dispatchVoiceEventToWeb(String eventJson) {
        final String safe = safeJson(eventJson);
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeM11VoiceEvent){window.onNativeM11VoiceEvent(" + safe + ");}", null);
            }
        });
    }

    private void applySystemBarColors(String bgHex) {
        if (bgHex == null || bgHex.trim().isEmpty()) return;
        mainHandler.post(() -> {
            try {
                int c = Color.parseColor(bgHex.trim().startsWith("#") ? bgHex.trim() : ("#" + bgHex.trim()));
                getWindow().setStatusBarColor(c);
                getWindow().setNavigationBarColor(c);
                if (webView != null) webView.setBackgroundColor(c);
            } catch (Exception ignored) {}
        });
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Initialize notification channels, background email polling & M11 live trackers + voice engine
        PlanAlarmReceiver.ensureChannel(this);
        EmailSyncReceiver.ensureScheduled(this);
        M11TrackerReceiver.ensureScheduled(this);
        m11VoiceEngine = new M11VoiceEngine(this, this::dispatchVoiceEventToWeb);
        if (getIntent() != null && getIntent().hasExtra("open_tab")) {
            pendingOpenTab = getIntent().getStringExtra("open_tab");
        }

        // Ask Android 13+ notification permission once on first launch
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33 && !sp.getBoolean(KEY_ASKED_NOTIF, false)) {
            sp.edit().putBoolean(KEY_ASKED_NOTIF, true).apply();
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF_PERM);
            }
        }

        FrameLayout rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#070606"));
        setContentView(rootLayout);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#070606"));
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        ws.setTextZoom(100);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString(ws.getUserAgentString() + " MelevenPlan/19.0");

        webView.addJavascriptInterface(new AndroidBridge(), "M11Android");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                    filePathCallback = null;
                }
                filePathCallback = cb;
                try {
                    Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    String[] types = params != null ? params.getAcceptTypes() : null;
                    if (types != null && types.length > 0 && types[0] != null && !types[0].isEmpty()) {
                        intent.setType(types[0]);
                    } else {
                        intent.setType("*/*");
                    }
                    startActivityForResult(Intent.createChooser(intent, "Dosya Seç"), REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null) return false;
                String scheme = uri.getScheme();
                if ("file".equalsIgnoreCase(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (!launchOtaTriggered) {
                    launchOtaTriggered = true;
                    triggerOtaCheck(false);
                }
                if (pendingOpenTab != null && !pendingOpenTab.isEmpty()) {
                    final String tab = jsEscape(pendingOpenTab);
                    pendingOpenTab = "";
                    view.evaluateJavascript("if(window.switchTab){window.switchTab('" + tab + "');}", null);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    String failingUrl = request.getUrl() != null ? request.getUrl().toString() : "";
                    if (!failingUrl.startsWith("file://")) {
                        mainHandler.post(() -> loadOfflineStandalone());
                    }
                }
            }
        });

        rootLayout.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loadOfflineStandalone();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.hasExtra("open_tab")) {
            final String tab = jsEscape(intent.getStringExtra("open_tab"));
            if (webView != null && !tab.isEmpty()) {
                mainHandler.post(() -> webView.evaluateJavascript("if(window.switchTab){window.switchTab('" + tab + "');}", null));
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        foregroundActivity = this;
        if (!btReceiverRegistered) {
            try {
                IntentFilter f = new IntentFilter();
                f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
                f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
                f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
                f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(btStateReceiver, f, Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(btStateReceiver, f);
                }
                btReceiverRegistered = true;
            } catch (Exception ignored) {}
        }
        pushWatchStatusToWeb(false);
        // If user just granted "Install unknown apps" permission, immediately install the already-downloaded update!
        if (waitingInstallPermReturn && OtaUpdateManager.canInstallPackages(this)) {
            waitingInstallPermReturn = false;
            if (OtaUpdateManager.hasReadyPendingApk(this, getApkVersionCode())) {
                OtaUpdateManager.tryInstallPendingApkNow(this, mainHandler, makeOtaCallback());
            } else {
                triggerOtaCheck(true);
            }
        } else if (OtaUpdateManager.shouldAutoCheck(this)) {
            triggerOtaCheck(false);
        }
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.refreshInstallPermStatus){window.refreshInstallPermStatus();}if(window.drainPendingM11Plans){window.drainPendingM11Plans();}", null);
            }
        });
    }

    @Override
    protected void onPause() {
        if (foregroundActivity == this) foregroundActivity = null;
        WatchBridgeHelper.stopNearbyWatchScan();
        if (m11VoiceEngine != null) m11VoiceEngine.cancelListening();
        if (btReceiverRegistered) {
            try { unregisterReceiver(btStateReceiver); } catch (Exception ignored) {}
            btReceiverRegistered = false;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (m11VoiceEngine != null) {
            m11VoiceEngine.shutdown();
            m11VoiceEngine = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Switch dynamic Logo #03 launcher icon alias cleanly once user returns to Home screen
        LauncherIconManager.applyPendingIfNeeded(this, false);
    }

    private int getApkVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception ignored) {
            return 430;
        }
    }

    private String getApkVersionName() {
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return vn != null ? vn : "43.0";
        } catch (Exception ignored) {
            return "43.0";
        }
    }

    private OtaUpdateManager.Callback makeOtaCallback() {
        return new OtaUpdateManager.Callback() {
            @Override
            public void onOtaApplied(String newVersion, String notes) {
                String toastMsg = "✨ Meleven Plan otomatik güncellendi (v" + newVersion + ")!";
                Toast.makeText(MainActivity.this, toastMsg, Toast.LENGTH_LONG).show();
                loadOfflineStandalone();
            }

            @Override
            public void onOtaStatus(String state, String msg, String currentVersion) {
                if (webView != null) {
                    String js = "if(window.onAndroidOtaStatus){window.onAndroidOtaStatus('"
                            + jsEscape(state) + "','" + jsEscape(msg) + "','" + jsEscape(currentVersion) + "');}";
                    webView.evaluateJavascript(js, null);
                }
            }

            @Override
            public void onUpdateAvailable(String kind, String remoteVersion, String downloadUrl, String notes) {
                if (downloadUrl != null && !downloadUrl.isEmpty()) pendingReleaseUrl = downloadUrl;
                if (remoteVersion != null && !remoteVersion.isEmpty()) pendingApkVersion = remoteVersion;
                if (notes != null) pendingApkNotes = notes;
                if (webView != null) {
                    String js = "if(window.onAndroidUpdateBadge){window.onAndroidUpdateBadge('"
                            + jsEscape(kind) + "','" + jsEscape(remoteVersion) + "','" + jsEscape(notes) + "');}";
                    webView.evaluateJavascript(js, null);
                }
            }

            @Override
            public void onDownloadProgress(int pct, String msg) {
                if (webView != null) {
                    String js = "if(window.onAndroidApkProgress){window.onAndroidApkProgress("
                            + pct + ",'" + jsEscape(msg) + "');}";
                    webView.evaluateJavascript(js, null);
                }
            }

            @Override
            public void onInstallPermissionNeeded(String remoteVersion, String notes) {
                if (remoteVersion != null && !remoteVersion.isEmpty()) pendingApkVersion = remoteVersion;
                if (notes != null) pendingApkNotes = notes;
                if (webView != null) {
                    String js = "if(window.onAndroidInstallPermNeeded){window.onAndroidInstallPermNeeded('"
                            + jsEscape(remoteVersion) + "','" + jsEscape(notes) + "');}";
                    webView.evaluateJavascript(js, null);
                }
            }
        };
    }

    private void triggerOtaCheck(boolean manual) {
        OtaUpdateManager.checkAndApplyAutoAsync(
                this,
                mainHandler,
                getApkVersionCode(),
                getApkVersionName(),
                manual,
                makeOtaCallback()
        );
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                    int cnt = Math.min(3, data.getClipData().getItemCount());
                    results = new Uri[cnt];
                    for (int i = 0; i < cnt; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else {
                    Uri uri = data.getData();
                    if (uri != null) results = new Uri[]{uri};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        if (requestCode == REQ_VOICE_INPUT) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                java.util.ArrayList<String> spoken = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (spoken != null && !spoken.isEmpty() && spoken.get(0) != null) {
                    final String text = jsEscape(spoken.get(0).trim());
                    mainHandler.post(() -> {
                        if (webView != null) {
                            webView.evaluateJavascript("if(window.onNativeM11VoiceText){window.onNativeM11VoiceText('" + text + "');}", null);
                        }
                    });
                }
            }
            return;
        }
        if (requestCode == REQ_BT_ENABLE) {
            if (resultCode == Activity.RESULT_OK && pendingAutoWatchConnect) {
                continueAutoWatchConnectFlow();
            } else {
                pendingAutoWatchConnect = false;
                pushWatchStatusToWeb(false);
            }
            return;
        }
        if (requestCode == REQ_GOOGLE_ACCOUNT_PICKER) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                String email = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
                String resJson = GoogleAccountManager.addAccount(this, email);
                if (GoogleAccountManager.hasCalendarPermission(this)) {
                    new Thread(() -> {
                        GoogleAccountManager.syncGoogleCalendarEvents(MainActivity.this);
                        notifyGoogleAccountDataChanged();
                    }).start();
                }
                final String safe = safeJson(resJson);
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeGoogleAccountAdded){window.onNativeGoogleAccountAdded(" + safe + ");}", null);
                    }
                });
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CALENDAR_PERM) {
            if (grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                new Thread(() -> {
                    String calJson = safeJson(GoogleAccountManager.syncGoogleCalendarEvents(MainActivity.this));
                    mainHandler.post(() -> {
                        if (webView != null) {
                            webView.evaluateJavascript("if(window.onNativeGoogleCalendarSynced){window.onNativeGoogleCalendarSynced(" + calJson + ");}", null);
                        }
                    });
                }).start();
            } else {
                Toast.makeText(this, "Google Takvim izni reddedildi.", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (requestCode == REQ_BT_CONNECT_PERM) {
            if (pendingAutoWatchConnect && WatchBridgeHelper.hasBluetoothConnectPermission(this)) {
                continueAutoWatchConnectFlow();
            } else {
                pendingAutoWatchConnect = false;
                pushWatchStatusToWeb(true);
            }
            return;
        }
        if (requestCode == REQ_RECORD_AUDIO_PERM) {
            boolean granted = grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted && pendingStartVoiceAfterPerm && m11VoiceEngine != null) {
                pendingStartVoiceAfterPerm = false;
                m11VoiceEngine.startListening();
            } else {
                pendingStartVoiceAfterPerm = false;
                dispatchVoiceEventToWeb("{\"type\":\"error\",\"code\":\"perm\",\"message\":\"Mikrofon izni reddedildi — sesli konuşmak için izin vermelisin.\"}");
            }
        }
    }

    private void loadOfflineStandalone() {
        String otaHtml = OtaUpdateManager.readCachedOtaHtmlIfNewer(this, getApkVersionCode(), getApkVersionName());
        if (otaHtml != null && !otaHtml.isEmpty()) {
            webView.loadDataWithBaseURL("file:///android_asset/", otaHtml, "text/html", "UTF-8", null);
        } else {
            webView.loadUrl("file:///android_asset/mobile.html");
        }
    }

    private void scheduleSingleSlotAlarm(String slotKey, String title, String note, Calendar cal, String timeHm, String alertStyle, String soundTone, int repeatDays, boolean sendToWatch) {
        try {
            String basePlanId = slotKey != null ? slotKey.replaceFirst("_s\\d+$", "") : "";
            long epoch = System.currentTimeMillis();
            long trigMs = cal.getTimeInMillis();
            String style = alertStyle != null ? alertStyle : "sound_vibrate";
            String tone = (soundTone != null && !soundTone.isEmpty()) ? soundTone : "chime";
            String cleanNote = note != null ? note : "";

            Intent intent = new Intent(this, PlanAlarmReceiver.class);
            intent.putExtra(PlanAlarmReceiver.EXTRA_PLAN_ID, basePlanId);
            intent.putExtra(PlanAlarmReceiver.EXTRA_SLOT_KEY, slotKey);
            intent.putExtra(PlanAlarmReceiver.EXTRA_TITLE, title);
            intent.putExtra(PlanAlarmReceiver.EXTRA_NOTE, cleanNote);
            intent.putExtra(PlanAlarmReceiver.EXTRA_TIME, timeHm);
            intent.putExtra(PlanAlarmReceiver.EXTRA_ALERT_STYLE, style);
            intent.putExtra(PlanAlarmReceiver.EXTRA_SOUND_TONE, tone);
            intent.putExtra(PlanAlarmReceiver.EXTRA_REPEAT_DAYS, repeatDays);
            intent.putExtra(PlanAlarmReceiver.EXTRA_SEND_WATCH, sendToWatch);
            intent.putExtra(PlanAlarmReceiver.EXTRA_EPOCH, epoch);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(this, Math.abs(slotKey.hashCode()), intent, flags);

            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null) {
                PlanAlarmReceiver.scheduleExactClock(this, am, trigMs, pi);
                PlanAlarmReceiver.saveSlotToRegistry(this, basePlanId, slotKey, title, cleanNote, timeHm, style, tone, repeatDays, sendToWatch, trigMs, epoch);
            }
        } catch (Exception ignored) {}
    }

    private void scheduleNativeAlarmV3(String planId, String title, String datesJson, String weekdaysJson, String timesJson, String alertStyle, String soundTone) {
        scheduleNativeAlarmV4(planId, title, "", datesJson, weekdaysJson, timesJson, alertStyle, soundTone, true);
    }

    private void scheduleNativeAlarmV4(String planId, String title, String note, String datesJson, String weekdaysJson, String timesJson, String alertStyle, String soundTone, boolean sendToWatch) {
        if (planId == null || planId.isEmpty()) return;
        cancelNativeAlarm(planId);
        PlanAlarmReceiver.markPlanActive(this, planId);
        try {
            JSONArray timesArr = new JSONArray(timesJson != null ? timesJson : "[]");
            JSONArray datesArr = new JSONArray(datesJson != null ? datesJson : "[]");
            JSONArray wdsArr = new JSONArray(weekdaysJson != null ? weekdaysJson : "[]");
            int slotIdx = 0;

            for (int ti = 0; ti < timesArr.length() && slotIdx < 24; ti++) {
                String timeHm = timesArr.optString(ti, "");
                if (!timeHm.contains(":")) continue;
                String[] hm = timeHm.split(":");
                int hour = Integer.parseInt(hm[0].trim());
                int minute = Integer.parseInt(hm[1].trim());

                if (datesArr.length() > 0) {
                    for (int di = 0; di < datesArr.length() && slotIdx < 24; di++) {
                        String dIso = datesArr.optString(di, "").trim();
                        if (dIso.length() != 10) continue;
                        String[] ymd = dIso.split("-");
                        Calendar cal = Calendar.getInstance();
                        cal.set(Calendar.YEAR, Integer.parseInt(ymd[0]));
                        cal.set(Calendar.MONTH, Integer.parseInt(ymd[1]) - 1);
                        cal.set(Calendar.DAY_OF_MONTH, Integer.parseInt(ymd[2]));
                        cal.set(Calendar.HOUR_OF_DAY, hour);
                        cal.set(Calendar.MINUTE, minute);
                        cal.set(Calendar.SECOND, 0);
                        cal.set(Calendar.MILLISECOND, 0);
                        if (cal.getTimeInMillis() > System.currentTimeMillis()) {
                            scheduleSingleSlotAlarm(planId + "_s" + (slotIdx++), title, note, cal, timeHm, alertStyle, soundTone, 0, sendToWatch);
                        }
                    }
                } else if (wdsArr.length() > 0) {
                    for (int wi = 0; wi < wdsArr.length() && slotIdx < 24; wi++) {
                        int jsWd = wdsArr.optInt(wi, -1); // JS Date.getDay(): 0=Sun..6=Sat
                        if (jsWd < 0 || jsWd > 6) continue;
                        int calDow = jsWd + 1; // Calendar.SUNDAY=1..SATURDAY=7
                        Calendar cal = Calendar.getInstance();
                        cal.set(Calendar.HOUR_OF_DAY, hour);
                        cal.set(Calendar.MINUTE, minute);
                        cal.set(Calendar.SECOND, 0);
                        cal.set(Calendar.MILLISECOND, 0);
                        int diff = (calDow - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                        if (diff == 0 && cal.getTimeInMillis() <= System.currentTimeMillis()) diff = 7;
                        cal.add(Calendar.DAY_OF_YEAR, diff);
                        scheduleSingleSlotAlarm(planId + "_s" + (slotIdx++), title, note, cal, timeHm, alertStyle, soundTone, 7, sendToWatch);
                    }
                } else {
                    Calendar cal = Calendar.getInstance();
                    cal.set(Calendar.HOUR_OF_DAY, hour);
                    cal.set(Calendar.MINUTE, minute);
                    cal.set(Calendar.SECOND, 0);
                    cal.set(Calendar.MILLISECOND, 0);
                    if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1);
                    scheduleSingleSlotAlarm(planId + "_s" + (slotIdx++), title, note, cal, timeHm, alertStyle, soundTone, 1, sendToWatch);
                }
            }
        } catch (Exception ignored) {}
    }

    private void cancelNativeAlarm(String planId) {
        if (planId == null || planId.isEmpty()) return;
        PlanAlarmReceiver.markPlanCancelled(this, planId);
        try {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am == null) return;
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            Intent base = new Intent(this, PlanAlarmReceiver.class);
            am.cancel(PendingIntent.getBroadcast(this, Math.abs(planId.hashCode()), base, flags));
            for (int i = 0; i < 24; i++) {
                String k = planId + "_s" + i;
                am.cancel(PendingIntent.getBroadcast(this, Math.abs(k.hashCode()), base, flags));
            }
        } catch (Exception ignored) {}
    }

    private static String jsEscape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\r", "")
                .replace("\n", " ");
    }

    private static String safeJson(String json) {
        if (json == null || json.isEmpty()) return "{}";
        return json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript("window.closeM11VoiceIfOpen ? window.closeM11VoiceIfOpen() : false", val -> {
                if ("true".equals(val)) return;
                if (webView.canGoBack()) {
                    webView.goBack();
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastBackPressMs < 1800) {
                    MainActivity.super.onBackPressed();
                } else {
                    lastBackPressMs = now;
                    Toast.makeText(MainActivity.this, "Çıkmak için tekrar geri tuşuna bas", Toast.LENGTH_SHORT).show();
                }
            });
            return;
        }
        super.onBackPressed();
    }

    public class AndroidBridge {

        @JavascriptInterface
        public boolean isNativeApk() {
            return true;
        }

        // Legacy no-op compatibility hooks
        @JavascriptInterface
        public void setAutoConnect(boolean on) {}

        @JavascriptInterface
        public void setBgServiceEnabled(boolean on) {}

        @JavascriptInterface
        public void disconnectToOffline() {
            mainHandler.post(() -> loadOfflineStandalone());
        }

        // ===== PLAN ALARMS & NOTIFICATIONS =====
        @JavascriptInterface
        public void showOsNotification(String title, String body, int id) {
            PlanAlarmReceiver.postOsNotification(MainActivity.this, title, body, id);
        }

        @JavascriptInterface
        public void showPlanNotification(String title, String body, int id, String alertStyle, String soundTone) {
            PlanAlarmReceiver.postOsNotification(MainActivity.this, title, body, 0, alertStyle, soundTone, "manual_" + id, false, true);
        }

        @JavascriptInterface
        public boolean hasNotificationPermission() {
            if (Build.VERSION.SDK_INT < 33) return true;
            return checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface
        public void requestNotificationPermissionNow() {
            mainHandler.post(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF_PERM);
                } else {
                    openSystemNotificationSettings();
                }
            });
        }

        @JavascriptInterface
        public boolean canScheduleExactAlarms() {
            return PlanAlarmReceiver.canScheduleExact(MainActivity.this);
        }

        @JavascriptInterface
        public void openExactAlarmSettings() {
            mainHandler.post(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 31) {
                        Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } else {
                        openSystemNotificationSettings();
                    }
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public boolean isOnline() {
            return OtaUpdateManager.isOnline(MainActivity.this);
        }

        @JavascriptInterface
        public void schedulePlanAlarm(String planId, String title, String dateIso, String timeHm) {
            String dJson = (dateIso != null && dateIso.trim().length() == 10) ? ("[\"" + dateIso.trim() + "\"]") : "[]";
            String tJson = (timeHm != null && timeHm.contains(":")) ? ("[\"" + timeHm.trim() + "\"]") : "[]";
            scheduleNativeAlarmV3(planId, title, dJson, "[]", tJson, "sound_vibrate", "chime");
        }

        @JavascriptInterface
        public void schedulePlanAlarmV3(String planId, String title, String datesJson, String weekdaysJson, String timesJson, String alertStyle, String soundTone) {
            scheduleNativeAlarmV3(planId, title, datesJson, weekdaysJson, timesJson, alertStyle, soundTone);
        }

        @JavascriptInterface
        public void schedulePlanAlarmV4(String planId, String title, String note, String datesJson, String weekdaysJson, String timesJson, String alertStyle, String soundTone, boolean sendToWatch) {
            scheduleNativeAlarmV4(planId, title, note, datesJson, weekdaysJson, timesJson, alertStyle, soundTone, sendToWatch);
        }

        @JavascriptInterface
        public void cancelPlanAlarm(String planId) {
            cancelNativeAlarm(planId);
        }

        @JavascriptInterface
        public void resetAllNativePlanAlarms() {
            PlanAlarmReceiver.bumpResetEpoch(MainActivity.this);
        }

        @JavascriptInterface
        public void previewAlarmTone(String soundTone, String alertStyle) {
            PlanAlarmReceiver.playCustomAlarmToneAndVibrate(MainActivity.this, alertStyle, soundTone);
        }

        @JavascriptInterface
        public void vibratePhone(int ms) {
            try {
                int dur = Math.max(20, Math.min(800, ms));
                Vibrator vib = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    VibratorManager vm = (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    if (vm != null) vib = vm.getDefaultVibrator();
                } else {
                    vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                }
                if (vib == null || !vib.hasVibrator()) return;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build();
                    vib.vibrate(VibrationEffect.createOneShot(dur, VibrationEffect.DEFAULT_AMPLITUDE), attrs);
                } else {
                    vib.vibrate(dur);
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public boolean copyToPhoneClipboard(String text) {
            if (text == null) return false;
            mainHandler.post(() -> {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Meleven Plan", text));
                    }
                } catch (Exception ignored) {}
            });
            return true;
        }

        @JavascriptInterface
        public String readClipboardText() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip()) {
                    ClipData clip = cm.getPrimaryClip();
                    if (clip != null && clip.getItemCount() > 0) {
                        CharSequence cs = clip.getItemAt(0).coerceToText(MainActivity.this);
                        return cs != null ? cs.toString().trim() : "";
                    }
                }
            } catch (Exception ignored) {}
            return "";
        }

        @JavascriptInterface
        public void openSystemNotificationSettings() {
            mainHandler.post(() -> {
                try {
                    Intent intent = new Intent();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                    } else {
                        intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                    }
                    startActivity(intent);
                } catch (Exception ignored) {}
            });
        }

        // ===== AUTOMATIC SELF-UPDATER (UI OTA + IN-APP APK PACKAGEINSTALLER) =====
        @JavascriptInterface
        public void checkOtaNow() {
            mainHandler.post(() -> triggerOtaCheck(true));
        }

        @JavascriptInterface
        public String getOtaVersion() {
            return OtaUpdateManager.getCurrentUiVersion(MainActivity.this, getApkVersionName());
        }

        @JavascriptInterface
        public boolean canInstallApkUpdates() {
            return OtaUpdateManager.canInstallPackages(MainActivity.this);
        }

        @JavascriptInterface
        public void openInstallPermissionSettings() {
            waitingInstallPermReturn = true;
            mainHandler.post(() -> OtaUpdateManager.openInstallPermissionSettings(MainActivity.this));
        }

        @JavascriptInterface
        public void installLatestApkNow() {
            mainHandler.post(() -> {
                if (OtaUpdateManager.hasReadyPendingApk(MainActivity.this, getApkVersionCode())) {
                    if (!OtaUpdateManager.canInstallPackages(MainActivity.this)) {
                        waitingInstallPermReturn = true;
                        OtaUpdateManager.openInstallPermissionSettings(MainActivity.this);
                        return;
                    }
                    if (OtaUpdateManager.tryInstallPendingApkNow(MainActivity.this, mainHandler, makeOtaCallback())) {
                        return;
                    }
                }
                triggerOtaCheck(true);
            });
        }

        @JavascriptInterface
        public void openReleasesFallback() {
            mainHandler.post(() -> OtaUpdateManager.openReleasesInBrowser(MainActivity.this, pendingReleaseUrl));
        }

        // ===== 7-DAY NOTIFICATION VAULT (Plan, Gmail & Google Calendar) =====
        @JavascriptInterface
        public boolean isNotificationListenerEnabled() {
            return true;
        }

        @JavascriptInterface
        public void openNotificationListenerSettings() {
            openSystemNotificationSettings();
        }

        @JavascriptInterface
        public String getCapturedNotificationsJson() {
            return NotificationVaultStore.getStoredJson(MainActivity.this);
        }

        @JavascriptInterface
        public void deleteCapturedNotification(String id) {
            NotificationVaultStore.deleteById(MainActivity.this, id);
        }

        @JavascriptInterface
        public void clearCapturedNotifications() {
            NotificationVaultStore.clearAll(MainActivity.this);
        }

        // ===== MULTI-ACCOUNT TLS IMAP EMAIL CLIENT =====
        @JavascriptInterface
        public String getEmailAccountsJson() {
            return StandaloneImapClient.getPublicAccountsJson(MainActivity.this);
        }

        @JavascriptInterface
        public String getCachedEmailsJson() {
            return StandaloneImapClient.getCachedEmailsJson(MainActivity.this);
        }

        @JavascriptInterface
        public void addEmailAccountAsync(String email, String password, String label, String customHost, int customPort, String color) {
            new Thread(() -> {
                String resJson = safeJson(StandaloneImapClient.addAndTestAccount(MainActivity.this, email, password, label, customHost, customPort, color));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeEmailAddResult){window.onNativeEmailAddResult(" + resJson + ");}", null);
                    }
                });
            }).start();
        }

        @JavascriptInterface
        public void removeEmailAccount(String accountId) {
            StandaloneImapClient.removeAccount(MainActivity.this, accountId);
        }

        @JavascriptInterface
        public void syncAllEmailsAsync(boolean notifyNew) {
            syncAllEmailsWithOptionsAsync(notifyNew, "inbox", 50);
        }

        @JavascriptInterface
        public void syncAllEmailsWithOptionsAsync(boolean notifyNew, String folderMode, int limit) {
            new Thread(() -> {
                String resJson = safeJson(StandaloneImapClient.syncAllAccounts(MainActivity.this, notifyNew, folderMode, limit));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeEmailsSynced){window.onNativeEmailsSynced(" + resJson + ");}", null);
                    }
                });
            }).start();
        }

        @JavascriptInterface
        public void fetchEmailBodyAsync(String accountId, String uid) {
            fetchEmailBodyWithFolderAsync(accountId, uid, "INBOX");
        }

        @JavascriptInterface
        public void fetchEmailBodyWithFolderAsync(String accountId, String uid, String folder) {
            new Thread(() -> {
                String resJson = safeJson(StandaloneImapClient.fetchEmailBody(MainActivity.this, accountId, uid, folder));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeEmailBody){window.onNativeEmailBody(" + resJson + ");}", null);
                    }
                });
            }).start();
        }

        @JavascriptInterface
        public void markEmailReadAsync(String accountId, String uid, String folder, boolean seen) {
            new Thread(() -> {
                String resJson = safeJson(StandaloneImapClient.setEmailSeen(MainActivity.this, accountId, uid, folder, seen));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeEmailActionDone){window.onNativeEmailActionDone('seen'," + resJson + ");}", null);
                    }
                });
            }).start();
        }

        @JavascriptInterface
        public void deleteEmailAsync(String accountId, String uid, String folder) {
            new Thread(() -> {
                String resJson = safeJson(StandaloneImapClient.deleteEmail(MainActivity.this, accountId, uid, folder));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeEmailActionDone){window.onNativeEmailActionDone('delete'," + resJson + ");}", null);
                    }
                });
            }).start();
        }

        @JavascriptInterface
        public int getEmailBgSyncMinutes() {
            return EmailSyncReceiver.getIntervalMinutes(MainActivity.this);
        }

        @JavascriptInterface
        public void setEmailBgSyncMinutes(int mins) {
            EmailSyncReceiver.setIntervalMinutes(MainActivity.this, mins);
        }

        // ===== DYNAMIC LOGO #03 LAUNCHER ICON & SYSTEM THEME BRIDGE =====
        @JavascriptInterface
        public String setThemeLauncherColor(String accentHex, String bgHex) {
            applySystemBarColors(bgHex);
            return LauncherIconManager.queueThemeIcon(MainActivity.this, accentHex);
        }

        @JavascriptInterface
        public String getLauncherIconStatus() {
            return LauncherIconManager.getStatusJson(MainActivity.this);
        }

        @JavascriptInterface
        public void setDynamicLauncherIconEnabled(boolean enabled) {
            LauncherIconManager.setDynamicIconEnabled(MainActivity.this, enabled);
        }

        @JavascriptInterface
        public boolean applyLauncherIconNow() {
            return LauncherIconManager.applyPendingIfNeeded(MainActivity.this, true);
        }

        // ===== UNIVERSAL ANDROID SMARTWATCH BLUETOOTH BRIDGE =====
        @JavascriptInterface
        public String getWatchStatusJson() {
            return WatchBridgeHelper.getWatchStatusJson(MainActivity.this);
        }

        @JavascriptInterface
        public void setWatchBridgeEnabled(boolean enabled) {
            WatchBridgeHelper.setWatchBridgeEnabled(MainActivity.this, enabled);
        }

        @JavascriptInterface
        public void setGoogleWatchForwardEnabled(boolean enabled) {
            WatchBridgeHelper.setGoogleWatchForwardEnabled(MainActivity.this, enabled);
        }

        @JavascriptInterface
        public void startBluetoothWatchConnect() {
            mainHandler.post(() -> continueAutoWatchConnectFlow());
        }

        @JavascriptInterface
        public void stopBluetoothWatchScan() {
            mainHandler.post(() -> {
                WatchBridgeHelper.stopNearbyWatchScan();
                pushWatchStatusToWeb(false);
            });
        }

        @JavascriptInterface
        public void selectBluetoothWatch(String address, String name) {
            WatchBridgeHelper.connectAndBindWatchAsync(MainActivity.this, address, name, resJson -> {
                final String safe = safeJson(resJson);
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeWatchConnected){window.onNativeWatchConnected(" + safe + ");}", null);
                    }
                });
            });
        }

        @JavascriptInterface
        public void disconnectBluetoothWatch() {
            WatchBridgeHelper.clearBoundWatch(MainActivity.this);
            pushWatchStatusToWeb(false);
        }

        @JavascriptInterface
        public void openBluetoothSettings() {
            mainHandler.post(() -> WatchBridgeHelper.openBluetoothSettings(MainActivity.this));
        }

        @JavascriptInterface
        public void requestBluetoothWatchPermission() {
            mainHandler.post(() -> continueAutoWatchConnectFlow());
        }

        @JavascriptInterface
        public void openGalaxyWearableApp() {
            mainHandler.post(() -> WatchBridgeHelper.openBluetoothSettings(MainActivity.this));
        }

        @JavascriptInterface
        public void sendWatchTestNotification() {
            String wName = WatchBridgeHelper.getBoundWatchName(MainActivity.this);
            String head = !wName.isEmpty() ? ("⏰ Örnek Plan · " + wName) : "⏰ Örnek Plan · Saat Testi";
            PlanAlarmReceiver.postOsNotification(
                    MainActivity.this,
                    head,
                    "📅 Plan bildirimi saatine ulaştı! Buradan +15 dk erteleyebilir veya Tamam diyebilirsin.",
                    0,
                    "sound_vibrate",
                    "chime",
                    "watch_test",
                    false,
                    true
            );
        }

        // ===== DIRECT MOBILE GOOGLE ACCOUNT CONNECTION & NOTIFICATIONS =====
        @JavascriptInterface
        public void pickGoogleAccount() {
            mainHandler.post(() -> {
                try {
                    Intent intent = AccountManager.newChooseAccountIntent(
                            null,
                            null,
                            new String[]{"com.google"},
                            "Meleven Plan'a bağlamak istediğin Google hesabını seç",
                            null,
                            null,
                            null
                    );
                    startActivityForResult(intent, REQ_GOOGLE_ACCOUNT_PICKER);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Google hesap seçici açılamadı — e-postanı manuel ekleyebilirsin.", Toast.LENGTH_LONG).show();
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeGooglePickerFallback){window.onNativeGooglePickerFallback();}", null);
                    }
                }
            });
        }

        @JavascriptInterface
        public String addGoogleAccountManual(String email) {
            return GoogleAccountManager.addAccount(MainActivity.this, email);
        }

        @JavascriptInterface
        public void removeGoogleAccount(String email) {
            GoogleAccountManager.removeAccount(MainActivity.this, email);
        }

        @JavascriptInterface
        public String getGoogleAccountsJson() {
            return GoogleAccountManager.getAccountsJson(MainActivity.this);
        }

        @JavascriptInterface
        public String getGoogleNotificationsJson() {
            return GoogleAccountManager.getGoogleNotificationsJson(MainActivity.this);
        }

        @JavascriptInterface
        public void deleteGoogleNotification(String id) {
            GoogleAccountManager.deleteGoogleNotification(MainActivity.this, id);
        }

        @JavascriptInterface
        public void clearGoogleNotifications() {
            GoogleAccountManager.clearGoogleNotifications(MainActivity.this);
        }

        @JavascriptInterface
        public int syncActiveGoogleNotificationsNow() {
            if (GoogleAccountManager.hasCalendarPermission(MainActivity.this)) {
                new Thread(() -> {
                    GoogleAccountManager.syncGoogleCalendarEvents(MainActivity.this);
                    notifyGoogleAccountDataChanged();
                }).start();
            }
            new Thread(() -> {
                StandaloneImapClient.syncAllAccounts(MainActivity.this, true);
                notifyGoogleAccountDataChanged();
            }).start();
            return 1;
        }

        @JavascriptInterface
        public void requestGoogleCalendarSync() {
            mainHandler.post(() -> {
                if (!GoogleAccountManager.hasCalendarPermission(MainActivity.this)) {
                    requestPermissions(new String[]{"android.permission.READ_CALENDAR"}, REQ_CALENDAR_PERM);
                    return;
                }
                new Thread(() -> {
                    String calJson = safeJson(GoogleAccountManager.syncGoogleCalendarEvents(MainActivity.this));
                    mainHandler.post(() -> {
                        if (webView != null) {
                            webView.evaluateJavascript("if(window.onNativeGoogleCalendarSynced){window.onNativeGoogleCalendarSynced(" + calJson + ");}", null);
                        }
                    });
                }).start();
            });
        }

        @JavascriptInterface
        public String getGoogleCalendarEventsJson() {
            return GoogleAccountManager.getCachedCalendarEventsJson(MainActivity.this);
        }

        @JavascriptInterface
        public void openGoogleAppPasswordsPage() {
            mainHandler.post(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://myaccount.google.com/apppasswords"));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public boolean openGmailApp() {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage("com.google.android.gm");
                if (launch == null) return false;
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        // ===== M11 AI ASSISTANT, LIVE WEB/SPORTS/YOUTUBE TRACKERS & VOICE =====
        @JavascriptInterface
        public void askM11Async(String userMessage, String contextJson) {
            new Thread(() -> {
                String resJson = safeJson(M11AssistantEngine.handleUserPrompt(MainActivity.this, userMessage, contextJson));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeM11Reply){window.onNativeM11Reply(" + resJson + ");}", null);
                    }
                });
            }, "Meleven-M11Ask").start();
        }

        @JavascriptInterface
        public String getM11TrackersJson() {
            return M11TrackerStore.getTrackersJson(MainActivity.this);
        }

        @JavascriptInterface
        public String getM11MemoriesJson() {
            return M11TrackerStore.getMemoriesJson(MainActivity.this);
        }

        @JavascriptInterface
        public String saveM11Memory(String key, String label, String value, String category) {
            M11TrackerStore.upsertMemory(MainActivity.this, key, label, value, category);
            return M11TrackerStore.getMemoriesJson(MainActivity.this);
        }

        @JavascriptInterface
        public String deleteM11Memory(String idOrQuery) {
            M11TrackerStore.deleteMemoryByQuery(MainActivity.this, idOrQuery);
            return M11TrackerStore.getMemoriesJson(MainActivity.this);
        }

        @JavascriptInterface
        public String clearM11Memories() {
            M11TrackerStore.clearAllMemories(MainActivity.this);
            return "[]";
        }

        @JavascriptInterface
        public String getM11MissionLogsJson() {
            return M11TrackerStore.getMissionLogsJson(MainActivity.this);
        }

        @JavascriptInterface
        public void clearM11MissionLogs() {
            M11TrackerStore.clearMissionLogs(MainActivity.this);
        }

        @JavascriptInterface
        public boolean toggleM11Tracker(String trackerId) {
            return M11TrackerStore.toggleTrackerEnabled(MainActivity.this, trackerId);
        }

        @JavascriptInterface
        public boolean removeM11Tracker(String trackerId) {
            return M11TrackerStore.removeTracker(MainActivity.this, trackerId);
        }

        @JavascriptInterface
        public void createM11MissionAsync(String type, String query, int minutesBefore) {
            createM11MissionV2Async(type, query, "all", -1);
        }

        @JavascriptInterface
        public void createM11MissionV2Async(String type, String query, String scopeFilter, int autoDeleteAfterMin) {
            new Thread(() -> {
                String resJson = safeJson(M11AssistantEngine.createMissionDirectlyV2(MainActivity.this, type, query, scopeFilter, autoDeleteAfterMin));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeM11MissionCreated){window.onNativeM11MissionCreated(" + resJson + ");}", null);
                    }
                });
            }, "Meleven-M11CreateMission").start();
        }

        @JavascriptInterface
        public void syncSingleM11TrackerAsync(String trackerId) {
            new Thread(() -> {
                String resJson = safeJson(M11AssistantEngine.syncSingleTrackerNow(MainActivity.this, trackerId));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeM11TrackersSynced){window.onNativeM11TrackersSynced(" + resJson + ");}", null);
                    }
                });
            }, "Meleven-M11SingleSync").start();
        }

        @JavascriptInterface
        public void syncM11TrackersNowAsync() {
            new Thread(() -> {
                String resJson = safeJson(M11AssistantEngine.syncAllTrackersInBackground(MainActivity.this, false));
                mainHandler.post(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript("if(window.onNativeM11TrackersSynced){window.onNativeM11TrackersSynced(" + resJson + ");}", null);
                    }
                });
            }, "Meleven-M11Sync").start();
        }

        @JavascriptInterface
        public String consumePendingM11PlansJson() {
            return M11TrackerStore.consumePendingPlansJson(MainActivity.this);
        }

        @JavascriptInterface
        public void setM11GeminiKey(String apiKey) {
            M11TrackerStore.setGeminiApiKey(MainActivity.this, apiKey);
        }

        @JavascriptInterface
        public boolean hasM11GeminiKey() {
            return M11TrackerStore.hasGeminiApiKey(MainActivity.this);
        }

        @JavascriptInterface
        public String getM11GeminiModel() {
            return M11TrackerStore.getGeminiModel(MainActivity.this);
        }

        @JavascriptInterface
        public void setM11GeminiModel(String model) {
            M11TrackerStore.setGeminiModel(MainActivity.this, model);
        }

        @JavascriptInterface
        public void startM11VoiceInput() {
            mainHandler.post(() -> {
                if (m11VoiceEngine == null) {
                    m11VoiceEngine = new M11VoiceEngine(MainActivity.this, MainActivity.this::dispatchVoiceEventToWeb);
                }
                if (!m11VoiceEngine.hasMicPermission()) {
                    pendingStartVoiceAfterPerm = true;
                    dispatchVoiceEventToWeb("{\"type\":\"state\",\"state\":\"permission\"}");
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_RECORD_AUDIO_PERM);
                    }
                    return;
                }
                m11VoiceEngine.startListening();
            });
        }

        @JavascriptInterface
        public void stopM11VoiceInput() {
            if (m11VoiceEngine != null) m11VoiceEngine.stopListening();
        }

        @JavascriptInterface
        public void cancelM11VoiceInput() {
            if (m11VoiceEngine != null) m11VoiceEngine.cancelListening();
        }

        @JavascriptInterface
        public void speakM11Text(String text, String msgId) {
            if (m11VoiceEngine != null) m11VoiceEngine.speak(text, msgId);
        }

        @JavascriptInterface
        public void stopM11Speaking() {
            if (m11VoiceEngine != null) m11VoiceEngine.stopSpeaking();
        }

        @JavascriptInterface
        public void setM11VoiceConfig(String voiceName, float rate, float pitch) {
            if (m11VoiceEngine != null) m11VoiceEngine.setVoiceConfig(voiceName, rate, pitch);
        }

        @JavascriptInterface
        public String getM11VoiceInfoJson() {
            return m11VoiceEngine != null ? m11VoiceEngine.getVoiceInfoJson() : "{}";
        }

        @JavascriptInterface
        public boolean hasMicPermission() {
            return m11VoiceEngine != null && m11VoiceEngine.hasMicPermission();
        }

        @JavascriptInterface
        public boolean hasM11EmailControl() {
            return true;
        }

        @JavascriptInterface
        public boolean hasM11PlanDeleteV2() {
            return true;
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            if (url == null || (!url.startsWith("https://") && !url.startsWith("http://"))) return;
            mainHandler.post(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }
    }
}
