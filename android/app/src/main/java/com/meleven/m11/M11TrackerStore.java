package com.meleven.m11;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Persistent local storage for M11 AI Assistant:
 * - Active continuous trackers (Sports Teams, YouTube Channels, Web/News Topics)
 * - Pending plans discovered in background (synced seamlessly into WebView localStorage on resume)
 * - Optional user Gemini API key for Gemini 2.5 Flash Pro mode
 */
public class M11TrackerStore {

    private static final String PREFS = "meleven_m11_ai_v25";
    private static final String KEY_TRACKERS = "trackers_json";
    private static final String KEY_PENDING_PLANS = "pending_plans_json";
    private static final String KEY_GEMINI_KEY = "gemini_api_key";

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

    public static synchronized int getTrackerCount(Context ctx) {
        return getTrackers(ctx).length();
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
                    // Preserve existing ID and addedKeys when updating
                    if (o.has("id") && !tracker.has("id")) tracker.put("id", o.optString("id"));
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
}
