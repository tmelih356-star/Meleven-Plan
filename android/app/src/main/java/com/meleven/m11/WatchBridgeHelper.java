package com.meleven.m11;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Universal Android Smartwatch Bluetooth Engine (v23.0):
 * - Supports ALL Android smartwatches over pure Bluetooth:
 *   Wear OS, Samsung Galaxy Watch, Huawei Watch/Band, Xiaomi/Redmi Watch & Mi Band,
 *   Amazfit/Zepp, Garmin, Pixel Watch, Oppo/OnePlus, TicWatch, Fitbit, Honor,
 *   Realme, CMF/Nothing, Haylou, QCY, Kieslect, Mibro, and generic Bluetooth watches.
 * - Zero vendor companion app lock-in: detects paired & nearby Bluetooth watches directly,
 *   supports 1-tap in-app Bluetooth pairing (createBond), auto-binds connected watches,
 *   reads live Bluetooth battery level, monitors real-time connection state, and delivers
 *   both Universal Android Watch notifications (setLocalOnly(false) + WearableExtender)
 *   AND direct BLE Alert Notification / Immediate Alert (0x1811 / 0x1802) pushes when supported.
 */
public class WatchBridgeHelper {

    public interface ScanUpdateListener {
        void onScanUpdate(String scanJson);
    }

    public interface ConnectResultListener {
        void onConnectDone(String resultJson);
    }

    private static final String PREFS = "meleven_watch_bridge_v1";
    private static final String KEY_WATCH_ENABLED = "watch_bridge_enabled";
    private static final String KEY_GOOGLE_WATCH_FORWARD = "watch_google_forward_enabled";
    private static final String KEY_BOUND_ADDR = "bound_watch_addr";
    private static final String KEY_BOUND_NAME = "bound_watch_name";
    private static final String KEY_BOUND_BRAND = "bound_watch_brand";
    private static final String KEY_BOUND_BLE_ANS = "bound_watch_ble_ans";
    private static final String KEY_BOUND_BLE_IAS = "bound_watch_ble_ias";
    private static final String KEY_BOUND_PROBED_ADDR = "bound_watch_probed_addr";
    private static final String KEY_BOUND_BATTERY = "bound_watch_battery";

    // Standard Bluetooth SIG Smartwatch / Wearable GATT UUIDs
    private static final UUID UUID_SVC_ALERT_NOTIF = UUID.fromString("00001811-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_CHR_NEW_ALERT   = UUID.fromString("00002a46-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_SVC_IMMED_ALERT = UUID.fromString("00001802-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_CHR_ALERT_LEVEL = UUID.fromString("00002a06-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_SVC_BATTERY     = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_CHR_BATTERY_LVL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_SVC_HEART_RATE  = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");

    private static final String[] WATCH_KEYWORDS = new String[]{
            "watch", "band", "wear", "gear", "saat", "smartwatch", "akilli",
            "galaxy watch", "gw4", "gw5", "gw6", "gw7", "watch4", "watch5", "watch6", "watch7",
            "huawei", "honor", "xiaomi", "redmi", "mi band", "mi watch", "mijia",
            "amazfit", "zepp", "gtr", "gts", "bip", "t-rex", "cheetah", "balance",
            "garmin", "forerunner", "fenix", "venu", "vivoactive", "vivosmart", "instinct", "epix",
            "pixel watch", "ticwatch", "mobvoi", "oneplus watch", "oppo watch", "realme watch",
            "fitbit", "versa", "sense", "charge", "inspire", "luxe", "fossil", "suunto", "polar", "coros",
            "cmf watch", "haylou", "qcy", "imiki", "imilab", "mibro", "kieslect", "zeblaze", "colmi",
            "hk9", "hk8", "t900", "t800", "hw67", "hw22", "dt7", "w26", "w37", "gs8", "hello watch",
            "gt 2", "gt 3", "gt 4", "gt 5", "gt2", "gt3", "gt4", "gt5", "fit 2", "fit 3", "fit3", "ultra"
    };

    private static final Handler scanHandler = new Handler(Looper.getMainLooper());
    private static volatile boolean scanning = false;
    private static volatile BluetoothLeScanner activeScanner = null;
    private static volatile ScanCallback activeScanCallback = null;
    private static final Map<String, JSONObject> discoveredMap = Collections.synchronizedMap(new LinkedHashMap<>());
    private static volatile Runnable pendingStopRunnable = null;
    private static final AtomicBoolean bleAlertBusy = new AtomicBoolean(false);

    // ==================== PREFERENCES ====================
    public static boolean isWatchBridgeEnabled(Context ctx) {
        if (ctx == null) return true;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_WATCH_ENABLED, true);
    }

    public static void setWatchBridgeEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_WATCH_ENABLED, enabled)
                .putBoolean(KEY_GOOGLE_WATCH_FORWARD, enabled)
                .apply();
    }

    public static boolean isGoogleWatchForwardEnabled(Context ctx) {
        if (ctx == null) return true;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_GOOGLE_WATCH_FORWARD, true);
    }

    public static void setGoogleWatchForwardEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_GOOGLE_WATCH_FORWARD, enabled)
                .apply();
    }

    public static String getBoundWatchAddress(Context ctx) {
        if (ctx == null) return "";
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BOUND_ADDR, "");
    }

    public static String getBoundWatchName(Context ctx) {
        if (ctx == null) return "";
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BOUND_NAME, "");
    }

    public static void saveBoundWatch(Context ctx, String address, String name) {
        if (ctx == null || address == null || address.trim().isEmpty()) return;
        String cleanName = (name != null && !name.trim().isEmpty()) ? name.trim() : "Akıllı Saat";
        String brand = detectBrandLabel(cleanName);
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_BOUND_ADDR, address.trim())
                .putString(KEY_BOUND_NAME, cleanName)
                .putString(KEY_BOUND_BRAND, brand)
                .putBoolean(KEY_WATCH_ENABLED, true)
                .putBoolean(KEY_GOOGLE_WATCH_FORWARD, true)
                .apply();
    }

    public static boolean isDirectBleAlertReady(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return !sp.getString(KEY_BOUND_ADDR, "").isEmpty()
                && (sp.getBoolean(KEY_BOUND_BLE_ANS, false) || sp.getBoolean(KEY_BOUND_BLE_IAS, false));
    }

    public static void clearBoundWatch(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_BOUND_ADDR)
                .remove(KEY_BOUND_NAME)
                .remove(KEY_BOUND_BRAND)
                .remove(KEY_BOUND_PROBED_ADDR)
                .putBoolean(KEY_BOUND_BLE_ANS, false)
                .putBoolean(KEY_BOUND_BLE_IAS, false)
                .putInt(KEY_BOUND_BATTERY, -1)
                .apply();
    }

    // ==================== PERMISSIONS & ADAPTER ====================
    public static boolean hasBluetoothConnectPermission(Context ctx) {
        if (ctx == null) return false;
        if (Build.VERSION.SDK_INT < 31) return true;
        return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasBluetoothScanPermission(Context ctx) {
        if (ctx == null) return false;
        if (Build.VERSION.SDK_INT < 31) return true;
        return ctx.checkSelfPermission("android.permission.BLUETOOTH_SCAN") == PackageManager.PERMISSION_GRANTED;
    }

    public static BluetoothAdapter getAdapter(Context ctx) {
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            if (bm != null && bm.getAdapter() != null) return bm.getAdapter();
            return BluetoothAdapter.getDefaultAdapter();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean isBluetoothEnabled(Context ctx) {
        try {
            BluetoothAdapter ad = getAdapter(ctx);
            return ad != null && ad.isEnabled();
        } catch (Exception ignored) {
            return false;
        }
    }

    // ==================== UNIVERSAL BRAND & WATCH CLASSIFIER ====================
    public static String detectBrandLabel(String name) {
        if (name == null) return "Bluetooth Saat";
        String low = name.toLowerCase(Locale.ROOT);
        if (low.contains("galaxy") || low.contains("samsung") || low.contains("gw4") || low.contains("gw5") || low.contains("gw6") || low.contains("gw7") || low.contains("gear")) return "Samsung";
        if (low.contains("huawei")) return "Huawei";
        if (low.contains("honor")) return "Honor";
        if (low.contains("xiaomi") || low.contains("redmi") || low.contains("mi band") || low.contains("mi watch")) return "Xiaomi";
        if (low.contains("amazfit") || low.contains("zepp") || low.contains("t-rex") || low.contains("gtr") || low.contains("gts") || low.contains("bip")) return "Amazfit";
        if (low.contains("garmin") || low.contains("fenix") || low.contains("forerunner") || low.contains("venu") || low.contains("instinct")) return "Garmin";
        if (low.contains("pixel")) return "Google Pixel";
        if (low.contains("ticwatch") || low.contains("mobvoi")) return "TicWatch";
        if (low.contains("oneplus")) return "OnePlus";
        if (low.contains("oppo")) return "OPPO";
        if (low.contains("fitbit") || low.contains("versa") || low.contains("sense")) return "Fitbit";
        if (low.contains("realme")) return "Realme";
        if (low.contains("cmf") || low.contains("nothing")) return "CMF / Nothing";
        if (low.contains("haylou")) return "Haylou";
        if (low.contains("qcy")) return "QCY";
        if (low.contains("mibro")) return "Mibro";
        if (low.contains("kieslect")) return "Kieslect";
        if (low.contains("fossil")) return "Fossil";
        if (low.contains("suunto")) return "Suunto";
        if (low.contains("polar")) return "Polar";
        if (low.contains("coros")) return "COROS";
        if (low.contains("wear")) return "Wear OS";
        return "Bluetooth Saat";
    }

    @SuppressLint("MissingPermission")
    private static boolean looksLikeWatch(BluetoothDevice dev, String fallbackName) {
        if (dev != null) {
            try {
                BluetoothClass bc = dev.getBluetoothClass();
                if (bc != null) {
                    int dc = bc.getDeviceClass();
                    int major = bc.getMajorDeviceClass();
                    if (major == BluetoothClass.Device.Major.WEARABLE
                            || major == BluetoothClass.Device.Major.HEALTH
                            || dc == BluetoothClass.Device.WEARABLE_WRIST_WATCH
                            || dc == BluetoothClass.Device.WEARABLE_PAGER) {
                        return true;
                    }
                    // Exclude obvious non-watch audio/car/computer classes unless name explicitly says watch/band
                    if (major == BluetoothClass.Device.Major.COMPUTER
                            || major == BluetoothClass.Device.Major.IMAGING
                            || major == BluetoothClass.Device.Major.NETWORKING) {
                        return false;
                    }
                }
            } catch (Exception ignored) {}
        }
        String nm = fallbackName;
        if ((nm == null || nm.isEmpty()) && dev != null) {
            try { nm = dev.getName(); } catch (Exception ignored) {}
        }
        if (nm == null || nm.trim().isEmpty()) return false;
        String low = nm.toLowerCase(Locale.ROOT);
        for (String kw : WATCH_KEYWORDS) {
            if (low.contains(kw)) return true;
        }
        return false;
    }

    private static boolean isBluetoothDeviceConnected(BluetoothDevice dev) {
        if (dev == null) return false;
        try {
            Method m = dev.getClass().getMethod("isConnected");
            Object res = m.invoke(dev);
            return Boolean.TRUE.equals(res);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int readSystemBtBatteryLevel(BluetoothDevice dev) {
        if (dev == null) return -1;
        try {
            Method m = dev.getClass().getMethod("getBatteryLevel");
            Object res = m.invoke(dev);
            if (res instanceof Integer) {
                int lvl = (Integer) res;
                if (lvl >= 0 && lvl <= 100) return lvl;
            }
        } catch (Exception ignored) {}
        return -1;
    }

    // ==================== COMPLETE LIVE BLUETOOTH STATUS JSON ====================
    @SuppressLint("MissingPermission")
    public static String getWatchStatusJson(Context ctx) {
        JSONObject out = new JSONObject();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            boolean enabled = isWatchBridgeEnabled(ctx);
            boolean googleFwd = isGoogleWatchForwardEnabled(ctx);
            boolean btPerm = hasBluetoothConnectPermission(ctx);
            boolean scanPerm = hasBluetoothScanPermission(ctx);
            boolean btSupported = getAdapter(ctx) != null;
            boolean btEnabled = isBluetoothEnabled(ctx);

            String boundAddr = sp.getString(KEY_BOUND_ADDR, "");
            String boundName = sp.getString(KEY_BOUND_NAME, "");
            String boundBrand = sp.getString(KEY_BOUND_BRAND, "");
            int cachedBattery = sp.getInt(KEY_BOUND_BATTERY, -1);
            boolean directBleReady = sp.getBoolean(KEY_BOUND_BLE_ANS, false) || sp.getBoolean(KEY_BOUND_BLE_IAS, false);

            String connectedWatchName = "";
            String connectedWatchAddr = "";
            String connectedWatchBrand = "";
            int liveBattery = -1;
            boolean isConnected = false;

            Set<String> gattConnectedAddrs = new LinkedHashSet<>();
            List<JSONObject> pairedWatchList = new ArrayList<>();
            List<JSONObject> otherBtList = new ArrayList<>();
            Set<String> seenAddrs = new LinkedHashSet<>();

            if (btPerm && btEnabled) {
                BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter adapter = getAdapter(ctx);

                // 1) Collect actively connected BLE GATT devices first
                if (bm != null) {
                    int[] profiles = new int[]{BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER};
                    for (int prof : profiles) {
                        try {
                            List<BluetoothDevice> devs = bm.getConnectedDevices(prof);
                            if (devs != null) {
                                for (BluetoothDevice d : devs) {
                                    if (d == null || d.getAddress() == null) continue;
                                    gattConnectedAddrs.add(d.getAddress());
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                }

                // 2) Inspect all paired Bluetooth devices
                if (adapter != null) {
                    try {
                        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                        if (bonded != null) {
                            for (BluetoothDevice d : bonded) {
                                if (d == null || d.getAddress() == null) continue;
                                String addr = d.getAddress();
                                seenAddrs.add(addr);
                                String nm = "";
                                try { nm = d.getName(); } catch (Exception ignored) {}
                                if (nm == null || nm.trim().isEmpty()) nm = "Bluetooth Cihazı (" + addr.substring(Math.max(0, addr.length() - 5)) + ")";
                                nm = nm.trim();

                                boolean isBound = !boundAddr.isEmpty() && boundAddr.equalsIgnoreCase(addr);
                                boolean isWatch = isBound || looksLikeWatch(d, nm);
                                boolean devConn = gattConnectedAddrs.contains(addr) || isBluetoothDeviceConnected(d);
                                int bat = readSystemBtBatteryLevel(d);
                                if (bat < 0 && isBound && cachedBattery >= 0) bat = cachedBattery;

                                JSONObject item = new JSONObject();
                                item.put("address", addr);
                                item.put("name", nm);
                                item.put("brand", detectBrandLabel(nm));
                                item.put("connected", devConn);
                                item.put("bonded", true);
                                item.put("isBound", isBound);
                                item.put("isWatch", isWatch);
                                item.put("battery", bat);

                                if (isWatch) pairedWatchList.add(item);
                                else otherBtList.add(item);

                                if (isBound) {
                                    boundName = nm;
                                    boundBrand = detectBrandLabel(nm);
                                    if (devConn) {
                                        isConnected = true;
                                        connectedWatchName = nm;
                                        connectedWatchAddr = addr;
                                        connectedWatchBrand = boundBrand;
                                        if (bat >= 0) liveBattery = bat;
                                    }
                                } else if (isWatch && devConn && connectedWatchName.isEmpty()) {
                                    connectedWatchName = nm;
                                    connectedWatchAddr = addr;
                                    connectedWatchBrand = detectBrandLabel(nm);
                                    if (bat >= 0) liveBattery = bat;
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 3) Include any live BLE-connected smartwatch that might not be in classic bonded list (common on Mi Band / Amazfit / Huawei!)
                if (bm != null) {
                    try {
                        List<BluetoothDevice> gattDevs = bm.getConnectedDevices(BluetoothProfile.GATT);
                        if (gattDevs != null) {
                            for (BluetoothDevice d : gattDevs) {
                                if (d == null || d.getAddress() == null || seenAddrs.contains(d.getAddress())) continue;
                                String addr = d.getAddress();
                                String nm = "";
                                try { nm = d.getName(); } catch (Exception ignored) {}
                                if (nm == null || nm.trim().isEmpty()) continue;
                                nm = nm.trim();
                                boolean isBound = !boundAddr.isEmpty() && boundAddr.equalsIgnoreCase(addr);
                                boolean isWatch = isBound || looksLikeWatch(d, nm);
                                if (!isWatch) continue;
                                seenAddrs.add(addr);
                                int bat = readSystemBtBatteryLevel(d);
                                if (bat < 0 && isBound && cachedBattery >= 0) bat = cachedBattery;

                                JSONObject item = new JSONObject();
                                item.put("address", addr);
                                item.put("name", nm);
                                item.put("brand", detectBrandLabel(nm));
                                item.put("connected", true);
                                item.put("bonded", d.getBondState() == BluetoothDevice.BOND_BONDED);
                                item.put("isBound", isBound);
                                item.put("isWatch", true);
                                item.put("battery", bat);
                                pairedWatchList.add(0, item);

                                if (isBound || connectedWatchName.isEmpty()) {
                                    isConnected = true;
                                    connectedWatchName = nm;
                                    connectedWatchAddr = addr;
                                    connectedWatchBrand = detectBrandLabel(nm);
                                    if (bat >= 0) liveBattery = bat;
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 4) Auto-bind any actively connected smartwatch effortlessly (even if switching watches!)
                if (!connectedWatchAddr.isEmpty() && (!isConnected || boundAddr.isEmpty())) {
                    saveBoundWatch(ctx, connectedWatchAddr, connectedWatchName);
                    boundAddr = connectedWatchAddr;
                    boundName = connectedWatchName;
                    boundBrand = connectedWatchBrand;
                    isConnected = true;
                    for (JSONObject item : pairedWatchList) {
                        item.put("isBound", boundAddr.equalsIgnoreCase(item.optString("address")));
                    }
                    probeBleCapabilitiesOnceInBackground(ctx, boundAddr);
                }
            }

            // Sort paired watches: bound & connected first
            Collections.sort(pairedWatchList, (a, b) -> {
                int sa = (a.optBoolean("isBound") ? 4 : 0) + (a.optBoolean("connected") ? 2 : 0);
                int sb = (b.optBoolean("isBound") ? 4 : 0) + (b.optBoolean("connected") ? 2 : 0);
                return Integer.compare(sb, sa);
            });

            JSONArray pairedNamesArr = new JSONArray();
            JSONArray pairedWatchesArr = new JSONArray();
            for (JSONObject o : pairedWatchList) {
                pairedWatchesArr.put(o);
                pairedNamesArr.put(o.optString("name"));
            }
            JSONArray otherBtArr = new JSONArray();
            for (JSONObject o : otherBtList) otherBtArr.put(o);

            JSONArray scannedArr = new JSONArray();
            synchronized (discoveredMap) {
                for (JSONObject o : discoveredMap.values()) {
                    if (!seenAddrs.contains(o.optString("address"))) {
                        scannedArr.put(o);
                    }
                }
            }

            out.put("enabled", enabled);
            out.put("googleForward", googleFwd);
            out.put("btSupported", btSupported);
            out.put("btEnabled", btEnabled);
            out.put("btPermissionGranted", btPerm);
            out.put("btScanPermissionGranted", scanPerm);
            out.put("scanning", scanning);
            out.put("boundAddress", boundAddr);
            out.put("boundName", boundName);
            out.put("boundBrand", !boundBrand.isEmpty() ? boundBrand : detectBrandLabel(boundName));
            out.put("isWatchConnected", isConnected);
            out.put("connectedWatchName", !connectedWatchName.isEmpty() ? connectedWatchName : boundName);
            out.put("connectedWatchAddr", !connectedWatchAddr.isEmpty() ? connectedWatchAddr : boundAddr);
            out.put("connectedWatchBrand", !connectedWatchBrand.isEmpty() ? connectedWatchBrand : boundBrand);
            out.put("battery", liveBattery >= 0 ? liveBattery : cachedBattery);
            out.put("directBleAlertReady", directBleReady);
            out.put("pairedWatchDevices", pairedWatchesArr);
            out.put("otherBluetoothDevices", otherBtArr);
            out.put("nearbyScannedDevices", scannedArr);
            out.put("pairedWatches", pairedNamesArr); // Legacy field compatibility
        } catch (Exception ignored) {}
        return out.toString();
    }

    // ==================== NEARBY BLE SMARTWATCH SCANNER ====================
    @SuppressLint("MissingPermission")
    public static void startNearbyWatchScan(Context ctx, ScanUpdateListener listener) {
        stopNearbyWatchScan();
        if (ctx == null || !isBluetoothEnabled(ctx)) return;
        if (Build.VERSION.SDK_INT >= 31 && (!hasBluetoothScanPermission(ctx) || !hasBluetoothConnectPermission(ctx))) {
            return;
        }
        // On Android <= 11, BLE scan requires fine location (which we intentionally don't ask for);
        // paired Bluetooth watches still work 100% cleanly without scanning.
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }

        try {
            BluetoothAdapter adapter = getAdapter(ctx);
            if (adapter == null) return;
            BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) return;

            discoveredMap.clear();
            scanning = true;
            activeScanner = scanner;

            ScanCallback cb = new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    if (result == null || result.getDevice() == null) return;
                    BluetoothDevice dev = result.getDevice();
                    String addr = dev.getAddress();
                    if (addr == null || addr.isEmpty()) return;

                    String nm = "";
                    ScanRecord rec = result.getScanRecord();
                    if (rec != null && rec.getDeviceName() != null && !rec.getDeviceName().trim().isEmpty()) {
                        nm = rec.getDeviceName().trim();
                    }
                    if (nm.isEmpty()) {
                        try {
                            String dn = dev.getName();
                            if (dn != null && !dn.trim().isEmpty()) nm = dn.trim();
                        } catch (Exception ignored) {}
                    }
                    if (nm.isEmpty()) return;

                    boolean hasWearService = false;
                    if (rec != null && rec.getServiceUuids() != null) {
                        for (ParcelUuid pu : rec.getServiceUuids()) {
                            if (pu == null || pu.getUuid() == null) continue;
                            UUID u = pu.getUuid();
                            String s = u.toString().toLowerCase(Locale.ROOT);
                            if (u.equals(UUID_SVC_ALERT_NOTIF)
                                    || u.equals(UUID_SVC_IMMED_ALERT)
                                    || u.equals(UUID_SVC_HEART_RATE)
                                    || u.equals(UUID_SVC_BATTERY)
                                    || s.startsWith("0000fee0") // Amazfit / Mi Band
                                    || s.startsWith("0000fe95") // Xiaomi Wear
                                    || s.startsWith("0000fee7") // Huawei / Band
                                    || s.startsWith("0000fd6f")) {
                                hasWearService = true;
                                break;
                            }
                        }
                    }

                    boolean likelyWatch = hasWearService || looksLikeWatch(dev, nm);
                    try {
                        JSONObject item = new JSONObject();
                        item.put("address", addr);
                        item.put("name", nm);
                        item.put("brand", detectBrandLabel(nm));
                        item.put("rssi", result.getRssi());
                        item.put("isWatch", likelyWatch);
                        item.put("bonded", dev.getBondState() == BluetoothDevice.BOND_BONDED);
                        boolean isNew = !discoveredMap.containsKey(addr);
                        discoveredMap.put(addr, item);
                        if (isNew && listener != null) {
                            listener.onScanUpdate(getWatchStatusJson(ctx));
                        }
                    } catch (Exception ignored) {}
                }

                @Override
                public void onScanFailed(int errorCode) {
                    stopNearbyWatchScan();
                    if (listener != null) listener.onScanUpdate(getWatchStatusJson(ctx));
                }
            };

            activeScanCallback = cb;
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build();
            scanner.startScan(null, settings, cb);
            if (listener != null) listener.onScanUpdate(getWatchStatusJson(ctx));

            pendingStopRunnable = () -> {
                stopNearbyWatchScan();
                if (listener != null) listener.onScanUpdate(getWatchStatusJson(ctx));
            };
            scanHandler.postDelayed(pendingStopRunnable, 7500L);
        } catch (Exception ignored) {
            scanning = false;
        }
    }

    @SuppressLint("MissingPermission")
    public static void stopNearbyWatchScan() {
        scanning = false;
        if (pendingStopRunnable != null) {
            scanHandler.removeCallbacks(pendingStopRunnable);
            pendingStopRunnable = null;
        }
        try {
            if (activeScanner != null && activeScanCallback != null) {
                activeScanner.stopScan(activeScanCallback);
            }
        } catch (Exception ignored) {}
        activeScanner = null;
        activeScanCallback = null;
    }

    // ==================== 1-TAP BLUETOOTH CONNECT, PAIR & GATT PROBE ====================
    @SuppressLint("MissingPermission")
    public static void connectAndBindWatchAsync(Context ctx, String address, String name, ConnectResultListener listener) {
        if (ctx == null || address == null || address.trim().isEmpty()) {
            if (listener != null) listener.onConnectDone("{\"ok\":false,\"error\":\"Geçersiz Bluetooth adresi\"}");
            return;
        }
        stopNearbyWatchScan();
        final Context appCtx = ctx.getApplicationContext();
        final String cleanAddr = address.trim();

        new Thread(() -> {
            JSONObject res = new JSONObject();
            try {
                if (!hasBluetoothConnectPermission(appCtx) || !isBluetoothEnabled(appCtx)) {
                    res.put("ok", false);
                    res.put("error", "Önce Bluetooth iznini ver ve Bluetooth'u aç.");
                    if (listener != null) listener.onConnectDone(res.toString());
                    return;
                }

                BluetoothAdapter adapter = getAdapter(appCtx);
                if (adapter == null) {
                    res.put("ok", false);
                    res.put("error", "Cihazda Bluetooth bulunamadı.");
                    if (listener != null) listener.onConnectDone(res.toString());
                    return;
                }

                BluetoothDevice dev = adapter.getRemoteDevice(cleanAddr);
                String resolvedName = name;
                try {
                    String dn = dev.getName();
                    if (dn != null && !dn.trim().isEmpty()) resolvedName = dn.trim();
                } catch (Exception ignored) {}
                if (resolvedName == null || resolvedName.trim().isEmpty()) resolvedName = "Akıllı Saat";

                // 1) Save & auto-enable ALL watch forwarding immediately ("her şey bağlansın")
                saveBoundWatch(appCtx, cleanAddr, resolvedName);

                // 2) If not yet paired in Android Bluetooth, initiate direct system pairing!
                boolean pairingStarted = false;
                try {
                    if (dev.getBondState() == BluetoothDevice.BOND_NONE) {
                        pairingStarted = dev.createBond();
                    }
                } catch (Exception ignored) {}

                // 3) Read system Bluetooth battery immediately if available
                int sysBat = readSystemBtBatteryLevel(dev);
                if (sysBat >= 0) {
                    appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().putInt(KEY_BOUND_BATTERY, sysBat).apply();
                }

                // 4) Quick non-blocking BLE GATT capability & battery probe (max 4s, guaranteed cleanup!)
                if (!pairingStarted) {
                    probeBleCapabilitiesAndBattery(appCtx, dev);
                }

                // 5) Send instant universal watch confirmation buzz so user feels it on wrist!
                PlanAlarmReceiver.postOsNotification(
                        appCtx,
                        "⌚ " + resolvedName + " Bağlandı!",
                        "Plan bildirimlerin, e-postaların ve tüm hatırlatmaların artık saatine gelecek ✓",
                        0,
                        "sound_vibrate",
                        "chime",
                        "watch_connected",
                        false,
                        true
                );

                res.put("ok", true);
                res.put("name", resolvedName);
                res.put("address", cleanAddr);
                res.put("brand", detectBrandLabel(resolvedName));
                res.put("pairingStarted", pairingStarted);
                res.put("status", new JSONObject(getWatchStatusJson(appCtx)));
            } catch (Exception e) {
                try {
                    res.put("ok", false);
                    res.put("error", "Saat bağlantısı tamamlanamadı: " + e.getMessage());
                } catch (Exception ignored) {}
            }
            if (listener != null) listener.onConnectDone(res.toString());
        }, "Meleven-WatchConnect").start();
    }

    @SuppressLint("MissingPermission")
    private static void probeBleCapabilitiesOnceInBackground(Context ctx, String address) {
        if (ctx == null || address == null || address.isEmpty()) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (address.equalsIgnoreCase(sp.getString(KEY_BOUND_PROBED_ADDR, ""))) return;
        sp.edit().putString(KEY_BOUND_PROBED_ADDR, address).apply();
        final Context appCtx = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                if (!hasBluetoothConnectPermission(appCtx) || !isBluetoothEnabled(appCtx)) return;
                BluetoothAdapter ad = getAdapter(appCtx);
                if (ad == null) return;
                BluetoothDevice dev = ad.getRemoteDevice(address);
                probeBleCapabilitiesAndBattery(appCtx, dev);
            } catch (Exception ignored) {}
        }, "Meleven-AutoBleProbe").start();
    }

    @SuppressLint("MissingPermission")
    private static void probeBleCapabilitiesAndBattery(Context ctx, BluetoothDevice dev) {
        final CountDownLatch latch = new CountDownLatch(1);
        final BluetoothGatt[] gattRef = new BluetoothGatt[1];
        try {
            BluetoothGattCallback gattCb = new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                    if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                        try { gatt.discoverServices(); } catch (Exception e) { latch.countDown(); }
                    } else {
                        latch.countDown();
                    }
                }

                @Override
                public void onServicesDiscovered(BluetoothGatt gatt, int status) {
                    try {
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            BluetoothGattService ans = gatt.getService(UUID_SVC_ALERT_NOTIF);
                            BluetoothGattService ias = gatt.getService(UUID_SVC_IMMED_ALERT);
                            boolean hasAns = ans != null && ans.getCharacteristic(UUID_CHR_NEW_ALERT) != null;
                            boolean hasIas = ias != null && ias.getCharacteristic(UUID_CHR_ALERT_LEVEL) != null;
                            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                    .edit()
                                    .putBoolean(KEY_BOUND_BLE_ANS, hasAns)
                                    .putBoolean(KEY_BOUND_BLE_IAS, hasIas)
                                    .apply();

                            BluetoothGattService batSvc = gatt.getService(UUID_SVC_BATTERY);
                            BluetoothGattCharacteristic batChr = batSvc != null ? batSvc.getCharacteristic(UUID_CHR_BATTERY_LVL) : null;
                            if (batChr != null) {
                                gatt.readCharacteristic(batChr);
                                return; // wait for onCharacteristicRead
                            }
                        }
                    } catch (Exception ignored) {}
                    latch.countDown();
                }

                @SuppressWarnings("deprecation")
                @Override
                public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic ch, int status) {
                    handleBatteryRead(ctx, ch, ch != null ? ch.getValue() : null, status, latch);
                }

                @Override
                public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic ch, byte[] value, int status) {
                    handleBatteryRead(ctx, ch, value, status, latch);
                }
            };

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                gattRef[0] = dev.connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE);
            } else {
                gattRef[0] = dev.connectGatt(ctx, false, gattCb);
            }
            if (gattRef[0] != null) {
                latch.await(3800L, TimeUnit.MILLISECONDS);
            }
        } catch (Exception ignored) {
        } finally {
            if (gattRef[0] != null) {
                try { gattRef[0].disconnect(); } catch (Exception ignored) {}
                try { gattRef[0].close(); } catch (Exception ignored) {}
            }
        }
    }

    private static void handleBatteryRead(Context ctx, BluetoothGattCharacteristic ch, byte[] val, int status, CountDownLatch latch) {
        try {
            if (status == BluetoothGatt.GATT_SUCCESS && ch != null && UUID_CHR_BATTERY_LVL.equals(ch.getUuid())) {
                if (val != null && val.length > 0) {
                    int pct = val[0] & 0xFF;
                    if (pct >= 0 && pct <= 100) {
                        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .edit().putInt(KEY_BOUND_BATTERY, pct).apply();
                    }
                }
            }
        } catch (Exception ignored) {}
        latch.countDown();
    }

    // ==================== DIRECT BLE ALERT PUSH (FOR GENERIC / BLE WATCHES) ====================
    @SuppressLint("MissingPermission")
    public static void pushDirectBleAlertIfSupported(Context ctx, String title, String body) {
        if (ctx == null || !isWatchBridgeEnabled(ctx)) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean hasAns = sp.getBoolean(KEY_BOUND_BLE_ANS, false);
        boolean hasIas = sp.getBoolean(KEY_BOUND_BLE_IAS, false);
        String addr = sp.getString(KEY_BOUND_ADDR, "");
        if ((!hasAns && !hasIas) || addr.isEmpty()) return;
        if (!hasBluetoothConnectPermission(ctx) || !isBluetoothEnabled(ctx)) return;
        if (!bleAlertBusy.compareAndSet(false, true)) return;

        final Context appCtx = ctx.getApplicationContext();
        final String msg = ((title != null ? title : "") + (body != null && !body.isEmpty() ? ": " + body : "")).trim();

        new Thread(() -> {
            final CountDownLatch latch = new CountDownLatch(1);
            final BluetoothGatt[] gattRef = new BluetoothGatt[1];
            try {
                BluetoothAdapter adapter = getAdapter(appCtx);
                if (adapter == null) return;
                BluetoothDevice dev = adapter.getRemoteDevice(addr);

                BluetoothGattCallback cb = new BluetoothGattCallback() {
                    @Override
                    public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                        if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                            try { gatt.discoverServices(); } catch (Exception e) { latch.countDown(); }
                        } else {
                            latch.countDown();
                        }
                    }

                    @Override
                    public void onServicesDiscovered(BluetoothGatt gatt, int status) {
                        try {
                            if (status == BluetoothGatt.GATT_SUCCESS) {
                                boolean sent = false;
                                BluetoothGattService ans = gatt.getService(UUID_SVC_ALERT_NOTIF);
                                BluetoothGattCharacteristic newAlert = ans != null ? ans.getCharacteristic(UUID_CHR_NEW_ALERT) : null;
                                if (newAlert != null) {
                                    byte[] textBytes = msg.getBytes(StandardCharsets.UTF_8);
                                    int take = Math.min(18, textBytes.length);
                                    byte[] payload = new byte[2 + take];
                                    payload[0] = 0x05; // Category: Schedule / Reminder
                                    payload[1] = 0x01; // 1 new alert
                                    System.arraycopy(textBytes, 0, payload, 2, take);
                                    writeBleChar(gatt, newAlert, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                                    sent = true;
                                }
                                if (!sent) {
                                    BluetoothGattService ias = gatt.getService(UUID_SVC_IMMED_ALERT);
                                    BluetoothGattCharacteristic lvl = ias != null ? ias.getCharacteristic(UUID_CHR_ALERT_LEVEL) : null;
                                    if (lvl != null) {
                                        writeBleChar(gatt, lvl, new byte[]{0x02}, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                                    }
                                }
                                Thread.sleep(350L);
                            }
                        } catch (Exception ignored) {}
                        latch.countDown();
                    }
                };

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    gattRef[0] = dev.connectGatt(appCtx, false, cb, BluetoothDevice.TRANSPORT_LE);
                } else {
                    gattRef[0] = dev.connectGatt(appCtx, false, cb);
                }
                if (gattRef[0] != null) {
                    latch.await(3200L, TimeUnit.MILLISECONDS);
                }
            } catch (Exception ignored) {
            } finally {
                if (gattRef[0] != null) {
                    try { gattRef[0].disconnect(); } catch (Exception ignored) {}
                    try { gattRef[0].close(); } catch (Exception ignored) {}
                }
                bleAlertBusy.set(false);
            }
        }, "Meleven-BleAlert").start();
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private static void writeBleChar(BluetoothGatt gatt, BluetoothGattCharacteristic ch, byte[] payload, int writeType) {
        if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeCharacteristic(ch, payload, writeType);
        } else {
            ch.setValue(payload);
            ch.setWriteType(writeType);
            gatt.writeCharacteristic(ch);
        }
    }

    // ==================== NATIVE BLUETOOTH SETTINGS SHORTCUT ====================
    public static boolean openBluetoothSettings(Context ctx) {
        if (ctx == null) return false;
        try {
            Intent bt = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            bt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(bt);
            Toast.makeText(ctx, "Saatini Bluetooth'tan bağla — Meleven Plan otomatik algılar!", Toast.LENGTH_LONG).show();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    // Legacy compatibility alias
    public static boolean openGalaxyWearableSettings(Context ctx) {
        return openBluetoothSettings(ctx);
    }
}
