package com.meleven.m11;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Samsung Galaxy Watch 6 / Wear OS Notification Bridge & Detection Helper.
 * - Controls whether Meleven Plan notifications bridge to paired watches (setLocalOnly(false) + WearableExtender)
 * - Detects paired/connected Galaxy Watch 6 / Wear OS devices & Samsung Galaxy Wearable manager app
 * - Provides 1-tap shortcut into Galaxy Wearable notification settings
 */
public class WatchBridgeHelper {

    private static final String PREFS = "meleven_watch_bridge_v1";
    private static final String KEY_WATCH_ENABLED = "watch_bridge_enabled";
    private static final String KEY_GOOGLE_WATCH_FORWARD = "watch_google_forward_enabled";

    private static final String PKG_GALAXY_WEARABLE = "com.samsung.android.app.watchmanager";
    private static final String PKG_WATCH6_PLUGIN = "com.samsung.android.waterplugin";
    private static final String PKG_GEAR_PLUGIN = "com.samsung.android.geargplugin";
    private static final String PKG_WEAR_OS = "com.google.android.wearable.app";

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

    public static boolean hasBluetoothConnectPermission(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean isPackageInstalled(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean looksLikeWatch(BluetoothDevice dev) {
        if (dev == null) return false;
        try {
            BluetoothClass bc = dev.getBluetoothClass();
            if (bc != null) {
                int dc = bc.getDeviceClass();
                if (dc == BluetoothClass.Device.WEARABLE_WRIST_WATCH
                        || dc == BluetoothClass.Device.WEARABLE_PAGER
                        || bc.getMajorDeviceClass() == BluetoothClass.Device.Major.WEARABLE) {
                    return true;
                }
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
        try {
            String name = dev.getName();
            if (name != null) {
                String low = name.toLowerCase(Locale.ROOT);
                return low.contains("watch")
                        || low.contains("galaxy watch")
                        || low.contains("wear")
                        || low.contains("gear")
                        || low.contains("saat")
                        || low.contains("gw6")
                        || low.contains("gw5")
                        || low.contains("gw7");
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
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

    public static String getWatchStatusJson(Context ctx) {
        JSONObject out = new JSONObject();
        try {
            boolean enabled = isWatchBridgeEnabled(ctx);
            boolean googleFwd = isGoogleWatchForwardEnabled(ctx);
            boolean gwInstalled = isPackageInstalled(ctx, PKG_GALAXY_WEARABLE);
            boolean pluginInstalled = isPackageInstalled(ctx, PKG_WATCH6_PLUGIN) || isPackageInstalled(ctx, PKG_GEAR_PLUGIN);
            boolean wearOsInstalled = isPackageInstalled(ctx, PKG_WEAR_OS);
            boolean btPerm = hasBluetoothConnectPermission(ctx);

            String connectedWatchName = "";
            boolean isConnected = false;
            Set<String> pairedWatches = new LinkedHashSet<>();

            if (btPerm) {
                try {
                    BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
                    BluetoothAdapter adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
                    if (adapter != null && adapter.isEnabled()) {
                        // 1) Check live BLE GATT connected watch devices first
                        if (bm != null) {
                            try {
                                List<BluetoothDevice> gattDevs = bm.getConnectedDevices(BluetoothProfile.GATT);
                                if (gattDevs != null) {
                                    for (BluetoothDevice d : gattDevs) {
                                        if (looksLikeWatch(d)) {
                                            String nm = d.getName();
                                            if (nm != null && !nm.trim().isEmpty()) {
                                                pairedWatches.add(nm.trim());
                                                if (connectedWatchName.isEmpty()) {
                                                    connectedWatchName = nm.trim();
                                                    isConnected = true;
                                                }
                                            }
                                        }
                                    }
                                }
                            } catch (SecurityException ignored) {
                            } catch (Exception ignored) {
                            }
                        }
                        // 2) Check bonded Bluetooth devices (Galaxy Watch 6 classic BT + HFP/A2DP link)
                        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                        if (bonded != null) {
                            for (BluetoothDevice d : bonded) {
                                if (!looksLikeWatch(d)) continue;
                                String nm = d.getName();
                                String clean = (nm != null && !nm.trim().isEmpty()) ? nm.trim() : "Akıllı Saat";
                                pairedWatches.add(clean);
                                if (isBluetoothDeviceConnected(d)) {
                                    connectedWatchName = clean;
                                    isConnected = true;
                                }
                            }
                        }
                    }
                } catch (SecurityException ignored) {
                } catch (Exception ignored) {
                }
            }

            out.put("enabled", enabled);
            out.put("googleForward", googleFwd);
            out.put("galaxyWearableInstalled", gwInstalled);
            out.put("watchPluginInstalled", pluginInstalled);
            out.put("wearOsInstalled", wearOsInstalled);
            out.put("btPermissionGranted", btPerm);
            out.put("isWatchConnected", isConnected);
            out.put("connectedWatchName", connectedWatchName);
            out.put("pairedWatches", new JSONArray(new ArrayList<>(pairedWatches)));
        } catch (Exception ignored) {
        }
        return out.toString();
    }

    public static boolean openGalaxyWearableSettings(Context ctx) {
        if (ctx == null) return false;
        PackageManager pm = ctx.getPackageManager();
        String[] pkgs = new String[]{PKG_GALAXY_WEARABLE, PKG_WEAR_OS};
        for (String pkg : pkgs) {
            try {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    Toast.makeText(
                            ctx,
                            "Saat ayarları → Bildirimler → Uygulama bildirimleri → Meleven Plan'ı AÇ!",
                            Toast.LENGTH_LONG
                    ).show();
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        try {
            Intent bt = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            bt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(bt);
            Toast.makeText(ctx, "Galaxy Watch 6 Bluetooth bağlantısını kontrol et!", Toast.LENGTH_LONG).show();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
