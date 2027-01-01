package com.meleven.m11;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Persistent local storage for M11 AI Assistant (v26.0):
 * - Autonomous Missions / Trackers (YouTube Channels, Sports Teams, Live Turkey Agenda, Web Topics)
 *   with pause/resume toggle, last update preview, and deduplicated match keys
 * - Mission Activity Log (recent background actions & alerts executed by M11)
 * - Pending plans queue discovered in background (synced into WebView localStorage on resume)
 * - Direct Gemini 2.5 Pro / Flash API key & model selection
 */
public class M11TrackerStore {

    private static final String PREFS = "meleven_m11_ai_v25";
    private static final String KEY_TRACKERS = "trackers_json";
    private static final String KEY_PENDING_PLANS = "pending_plans_json";
    private static final String KEY_MISSION_LOGS = "mission_logs_json";
    private static final String KEY_GEMINI_KEY = "gemini_api_key";
    private static final String KEY_GEMINI_MODEL = "gemini_model_id";

    public static final String MODEL_GEMINI_PRO = "gemini-2.5-pro";
    public static final String MODEL_GEMINI_FLASH = "gemini-2.5-flash";

    public static synchronized JSONArray getTrackers(Context ctx) {
        if (ctx == null) return new JSONArray();
        try {
            String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TRACKERS, "[]");
            return new JSONArray(raw != null ? raw : "[]");
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    public static synchronized String getTrackersJson(Context ctx) {
        return getTrackers(ctx).toString();
    }

    public static synchronized int getActiveTrackerCount(Context ctx) {
        JSONArray arr = getTrackers(ctx);
        int cnt = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optBoolean("enabled", true)) cnt++;
        }
        return cnt;
    }

    public static synchronized int getTrackerCount(Context ctx) {
        return getActiveTrackerCount(ctx);
    }

    public static synchronized void saveTrackers(Context ctx, JSONArray arr) {
        if (ctx == null || arr == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TRACKERS, arr.toString())
                .apply();
    }

    public static synchronized JSONObject upsertTracker(Context ctx, JSONObject tracker) {
        if (ctx == null || tracker == null) return tracker;
        try {
            if (!tracker.has("enabled")) tracker.put("enabled", true);
            if (!tracker.has("createdAt")) tracker.put("createdAt", System.currentTimeMillis());

            JSONArray cur = getTrackers(ctx);
            String type = tracker.optString("type", "");
            String extId = tracker.optString("externalId", "");
            String normName = tracker.optString("name", "").trim().toLowerCase();
            boolean replaced = false;
            JSONArray next = new JSONArray();

            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o == null) continue;
                boolean same = type.equals(o.optString("type")) && (
                        (!extId.isEmpty() && extId.equalsIgnoreCase(o.optString("externalId")))
                                || (!normName.isEmpty() && normName.equals(o.optString("name", "").trim().toLowerCase()))
                );
                if (same) {
                    if (o.has("id") && !tracker.has("id")) tracker.put("id", o.optString("id"));
                    if (o.has("createdAt")) tracker.put("createdAt", o.optLong("createdAt"));
                    if (o.has("addedKeys") && !tracker.has("addedKeys")) tracker.put("addedKeys", o.optJSONArray("addedKeys"));
                    next.put(tracker);
                    replaced = true;
                } else {
                    next.put(o);
                }
            }
            if (!replaced) {
                if (!tracker.has("id") || tracker.optString("id").isEmpty()) {
                    tracker.put("id", "trk_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 900 + 100));
                }
                next.put(tracker);
            }
            saveTrackers(ctx, next);
            M11TrackerReceiver.ensureScheduled(ctx);
        } catch (Exception ignored) {}
        return tracker;
    }

    public static synchronized boolean toggleTrackerEnabled(Context ctx, String trackerId) {
        if (ctx == null || trackerId == null || trackerId.isEmpty()) return false;
        JSONArray cur = getTrackers(ctx);
        boolean changed = false;
        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o != null && trackerId.equals(o.optString("id"))) {
                try {
                    o.put("enabled", !o.optBoolean("enabled", true));
                    changed = true;
                } catch (Exception ignored) {}
                break;
            }
        }
        if (changed) {
            saveTrackers(ctx, cur);
            M11TrackerReceiver.ensureScheduled(ctx);
        }
        return changed;
    }

    public static synchronized boolean removeTracker(Context ctx, String trackerIdOrQuery) {
        if (ctx == null || trackerIdOrQuery == null || trackerIdOrQuery.trim().isEmpty()) return false;
        String needle = trackerIdOrQuery.trim().toLowerCase();
        JSONArray cur = getTrackers(ctx);
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "").toLowerCase();
            String name = o.optString("name", "").toLowerCase();
            String q = o.optString("query", "").toLowerCase();
            if (id.equals(needle) || name.contains(needle) || q.contains(needle)) {
                removed = true;
            } else {
                next.put(o);
            }
        }
        if (removed) {
            saveTrackers(ctx, next);
            M11TrackerReceiver.ensureScheduled(ctx);
        }
        return removed;
    }

    // ==================== MISSION ACTIVITY LOG ====================
    public static synchronized void appendMissionLog(Context ctx, String icon, String title, String detail) {
        if (ctx == null || title == null || title.isEmpty()) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray cur = new JSONArray(sp.getString(KEY_MISSION_LOGS, "[]"));
            JSONArray next = new JSONArray();
            JSONObject entry = new JSONObject();
            entry.put("icon", icon != null ? icon : "✨");
            entry.put("title", title);
            entry.put("detail", detail != null ? detail : "");
            entry.put("ts", System.currentTimeMillis());
            next.put(entry);
            for (int i = 0; i < Math.min(24, cur.length()); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null) next.put(o);
            }
            sp.edit().putString(KEY_MISSION_LOGS, next.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized String getMissionLogsJson(Context ctx) {
        if (ctx == null) return "[]";
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MISSION_LOGS, "[]");
    }

    public static synchronized void clearMissionLogs(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MISSION_LOGS, "[]").apply();
    }

    // ==================== PENDING AUTO-CREATED PLANS QUEUE ====================
    public static synchronized void queuePendingPlans(Context ctx, JSONArray newPlans) {
        if (ctx == null || newPlans == null || newPlans.length() == 0) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray cur = new JSONArray(sp.getString(KEY_PENDING_PLANS, "[]"));
            for (int i = 0; i < newPlans.length(); i++) {
                JSONObject p = newPlans.optJSONObject(i);
                if (p != null) cur.put(p);
            }
            sp.edit().putString(KEY_PENDING_PLANS, cur.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized String consumePendingPlansJson(Context ctx) {
        if (ctx == null) return "[]";
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_PENDING_PLANS, "[]");
        if (raw != null && !raw.equals("[]")) {
            sp.edit().putString(KEY_PENDING_PLANS, "[]").apply();
        }
        return (raw != null && !raw.isEmpty()) ? raw : "[]";
    }

    // ==================== GEMINI 2.5 PRO / FLASH CONFIG ====================
    public static String getGeminiApiKey(Context ctx) {
        if (ctx == null) return "";
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_GEMINI_KEY, "").trim();
    }

    public static void setGeminiApiKey(Context ctx, String apiKey) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_GEMINI_KEY, apiKey != null ? apiKey.trim() : "")
                .apply();
    }

    public static boolean hasGeminiApiKey(Context ctx) {
        return !getGeminiApiKey(ctx).isEmpty();
    }

    public static String getGeminiModel(Context ctx) {
        if (ctx == null) return MODEL_GEMINI_PRO;
        String m = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_GEMINI_MODEL, MODEL_GEMINI_PRO);
        return (m != null && !m.trim().isEmpty()) ? m.trim() : MODEL_GEMINI_PRO;
    }

    public static void setGeminiModel(Context ctx, String model) {
        if (ctx == null) return;
        String clean = MODEL_GEMINI_FLASH.equals(model) ? MODEL_GEMINI_FLASH : MODEL_GEMINI_PRO;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_GEMINI_MODEL, clean)
                .apply();
    }
}
