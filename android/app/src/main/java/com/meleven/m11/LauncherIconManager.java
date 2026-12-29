package com.meleven.m11;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;

import org.json.JSONObject;

/**
 * Dynamic Launcher Icon & Notification Accent Manager for Meleven Plan.
 * Maps any UI theme color to the closest Logo #03 adaptive icon variant and switches
 * Android <activity-alias> launcher icons cleanly when the user leaves the app (onStop)
 * so Samsung One UI / Android Launcher never kills the active screen mid-edit.
 */
public class LauncherIconManager {

    private static final String PREFS = "meleven_launcher_icon_v1";
    private static final String KEY_ACTIVE = "active_icon_key";
    private static final String KEY_PENDING = "pending_icon_key";
    private static final String KEY_ACCENT_HEX = "accent_hex";
    private static final String KEY_DYNAMIC_ENABLED = "dynamic_icon_enabled";

    private static final String[][] ALIASES = new String[][]{
            {"orange",  "com.meleven.m11.LauncherOrange",  "Turuncu"},
            {"amber",   "com.meleven.m11.LauncherAmber",   "Amber"},
            {"emerald", "com.meleven.m11.LauncherEmerald", "Zümrüt"},
            {"aqua",    "com.meleven.m11.LauncherAqua",    "Aqua"},
            {"blue",    "com.meleven.m11.LauncherBlue",    "Mavi"},
            {"purple",  "com.meleven.m11.LauncherPurple",  "Mor"},
            {"crimson", "com.meleven.m11.LauncherCrimson", "Kızıl"},
            {"silver",  "com.meleven.m11.LauncherSilver",  "Gümüş"}
    };

    public static String mapHexToKey(String hex) {
        if (hex == null || hex.trim().isEmpty()) return "orange";
        try {
            String clean = hex.trim();
            if (!clean.startsWith("#")) clean = "#" + clean;
            int color = Color.parseColor(clean);
            float[] hsv = new float[3];
            Color.colorToHSV(color, hsv);
            float h = hsv[0];
            float s = hsv[1];
            float v = hsv[2];
            if (s < 0.18f || v < 0.14f) return "silver";
            if (h >= 332f || h < 14f) return "crimson";
            if (h < 34f) return "orange";
            if (h < 68f) return "amber";
            if (h < 156f) return "emerald";
            if (h < 200f) return "aqua";
            if (h < 252f) return "blue";
            return "purple";
        } catch (Exception ignored) {
            return "orange";
        }
    }

    public static String getTurkishLabel(String key) {
        for (String[] row : ALIASES) {
            if (row[0].equals(key)) return row[2];
        }
        return "Turuncu";
    }

    public static int getLargeIconRes(Context ctx) {
        String key = getDesiredIconKey(ctx);
        switch (key) {
            case "amber":   return R.mipmap.ic_launcher_amber;
            case "emerald": return R.mipmap.ic_launcher_emerald;
            case "aqua":    return R.mipmap.ic_launcher_aqua;
            case "blue":    return R.mipmap.ic_launcher_blue;
            case "purple":  return R.mipmap.ic_launcher_purple;
            case "crimson": return R.mipmap.ic_launcher_crimson;
            case "silver":  return R.mipmap.ic_launcher_silver;
            default:        return R.mipmap.ic_launcher_orange;
        }
    }

    public static int getAccentColorInt(Context ctx) {
        try {
            String hex = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_ACCENT_HEX, "#FF6A00");
            if (hex != null && !hex.isEmpty()) {
                return Color.parseColor(hex.startsWith("#") ? hex : ("#" + hex));
            }
        } catch (Exception ignored) {}
        return 0xFFFF6A00;
    }

    public static boolean isDynamicIconEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_DYNAMIC_ENABLED, true);
    }

    public static void setDynamicIconEnabled(Context ctx, boolean enabled) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putBoolean(KEY_DYNAMIC_ENABLED, enabled).apply();
        if (!enabled) {
            sp.edit().putString(KEY_PENDING, "orange").apply();
        } else {
            String hex = sp.getString(KEY_ACCENT_HEX, "#FF6A00");
            sp.edit().putString(KEY_PENDING, mapHexToKey(hex)).apply();
        }
    }

    public static String getDesiredIconKey(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean(KEY_DYNAMIC_ENABLED, true)) return "orange";
        String pend = sp.getString(KEY_PENDING, "");
        if (pend != null && !pend.isEmpty()) return pend;
        String act = sp.getString(KEY_ACTIVE, "orange");
        return (act != null && !act.isEmpty()) ? act : "orange";
    }

    /**
     * Records the user's chosen UI theme color and queues the matching launcher icon alias.
     * Actual PackageManager switch happens cleanly on MainActivity.onStop() (or immediate apply).
     */
    public static String queueThemeIcon(Context ctx, String accentHex) {
        String key = mapHexToKey(accentHex);
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean dynOn = sp.getBoolean(KEY_DYNAMIC_ENABLED, true);
        String targetKey = dynOn ? key : "orange";
        sp.edit()
                .putString(KEY_ACCENT_HEX, accentHex != null ? accentHex : "#FF6A00")
                .putString(KEY_PENDING, targetKey)
                .apply();
        JSONObject out = new JSONObject();
        try {
            out.put("ok", true);
            out.put("iconKey", targetKey);
            out.put("label", getTurkishLabel(targetKey));
            out.put("dynamicEnabled", dynOn);
            out.put("needsRestartToSee", !targetKey.equals(sp.getString(KEY_ACTIVE, "orange")));
        } catch (Exception ignored) {}
        return out.toString();
    }

    /**
     * Applies any pending launcher icon change safely via PackageManager.
     * Always enables the target alias FIRST, then disables all other aliases SECOND
     * so there is NEVER a moment without a launcher entry.
     */
    public static boolean applyPendingIfNeeded(Context ctx, boolean force) {
        if (ctx == null) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String targetKey = getDesiredIconKey(ctx);
        String currentActive = sp.getString(KEY_ACTIVE, "orange");
        if (!force && targetKey.equals(currentActive)) {
            return false;
        }
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName(); // com.meleven.plan

            // 1) Enable target alias FIRST
            String targetCls = null;
            for (String[] row : ALIASES) {
                if (row[0].equals(targetKey)) {
                    targetCls = row[1];
                    break;
                }
            }
            if (targetCls == null) targetCls = ALIASES[0][1];

            ComponentName targetCn = new ComponentName(pkg, targetCls);
            pm.setComponentEnabledSetting(
                    targetCn,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
            );

            // 2) Disable all OTHER aliases SECOND
            for (String[] row : ALIASES) {
                if (row[1].equals(targetCls)) continue;
                ComponentName otherCn = new ComponentName(pkg, row[1]);
                int st = pm.getComponentEnabledSetting(otherCn);
                if (st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                            otherCn,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                    );
                }
            }

            sp.edit()
                    .putString(KEY_ACTIVE, targetKey)
                    .putString(KEY_PENDING, targetKey)
                    .apply();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String getStatusJson(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String active = sp.getString(KEY_ACTIVE, "orange");
        String pending = getDesiredIconKey(ctx);
        JSONObject out = new JSONObject();
        try {
            out.put("activeKey", active);
            out.put("pendingKey", pending);
            out.put("label", getTurkishLabel(pending));
            out.put("dynamicEnabled", sp.getBoolean(KEY_DYNAMIC_ENABLED, true));
            out.put("accentHex", sp.getString(KEY_ACCENT_HEX, "#FF6A00"));
        } catch (Exception ignored) {}
        return out.toString();
    }
}
