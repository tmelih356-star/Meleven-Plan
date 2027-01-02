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
    private static final String KEY_LAST_TRACKER_ID = "last_added_tracker_id";
    private static final String KEY_PENDING_PLANS = "pending_plans_json";
    private static final String KEY_MISSION_LOGS = "mission_logs_json";
    private static final String KEY_MEMORIES = "m11_user_memories_json";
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
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_TRACKER_ID, tracker.optString("id", ""))
                    .apply();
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

    private static String foldTrSimple(String s) {
        if (s == null) return "";
        return s.replace('İ', 'i').replace('I', 'i')
                .toLowerCase(java.util.Locale.ROOT)
                .replace("\u0307", "")
                .replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i')
                .replace('ö', 'o').replace('ş', 's').replace('ü', 'u')
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static synchronized JSONObject getLastAddedTracker(Context ctx) {
        if (ctx == null) return null;
        JSONArray cur = getTrackers(ctx);
        if (cur.length() == 0) return null;
        String lastId = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_TRACKER_ID, "");
        if (lastId != null && !lastId.isEmpty()) {
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && lastId.equals(o.optString("id"))) return o;
            }
        }
        JSONObject newest = null;
        long bestTs = -1L;
        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            long ts = o.optLong("createdAt", i);
            if (newest == null || ts >= bestTs) {
                bestTs = ts;
                newest = o;
            }
        }
        return newest;
    }

    public static synchronized String removeLastAddedTracker(Context ctx) {
        if (ctx == null) return null;
        JSONObject target = getLastAddedTracker(ctx);
        if (target == null) return null;
        String targetId = target.optString("id", "");
        String targetName = target.optString("name", "Görev");
        JSONArray cur = getTrackers(ctx);
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            if (!removed && targetId.equals(o.optString("id"))) {
                removed = true;
            } else {
                next.put(o);
            }
        }
        if (removed) {
            saveTrackers(ctx, next);
            String newLast = next.length() > 0 ? next.optJSONObject(next.length() - 1).optString("id", "") : "";
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST_TRACKER_ID, newLast).apply();
            M11TrackerReceiver.ensureScheduled(ctx);
            return targetName;
        }
        return null;
    }

    public static synchronized int clearAllTrackers(Context ctx) {
        if (ctx == null) return 0;
        JSONArray cur = getTrackers(ctx);
        int cnt = cur.length();
        if (cnt > 0) {
            saveTrackers(ctx, new JSONArray());
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST_TRACKER_ID, "").apply();
            M11TrackerReceiver.ensureScheduled(ctx);
        }
        return cnt;
    }

    public static synchronized java.util.List<String> removeTrackerBySmartQuery(Context ctx, String trackerIdOrQuery) {
        java.util.List<String> removedNames = new java.util.ArrayList<>();
        if (ctx == null || trackerIdOrQuery == null || trackerIdOrQuery.trim().isEmpty()) return removedNames;
        String raw = trackerIdOrQuery.trim();
        String needle = foldTrSimple(raw);
        JSONArray cur = getTrackers(ctx);
        JSONArray next = new JSONArray();

        String wantType = "";
        if ("youtube".equals(needle) || "kanal".equals(needle) || "video".equals(needle)) wantType = "youtube";
        else if ("mac".equals(needle) || "takim".equals(needle) || "futbol".equals(needle)) wantType = "team";
        else if ("gundem".equals(needle) || "haber".equals(needle)) wantType = "agenda";
        else if ("web".equals(needle) || "konu".equals(needle)) wantType = "topic";
        else if ("mail".equals(needle) || "eposta".equals(needle) || "e posta".equals(needle) || "gmail".equals(needle)) wantType = "email";
        else if ("x".equals(needle) || "twitter".equals(needle) || "tweet".equals(needle)) wantType = "x";

        String[] tokens = needle.split("\\s+");

        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            String name = o.optString("name", "");
            String q = o.optString("query", "");
            String tp = o.optString("type", "");
            String fName = foldTrSimple(name);
            String fQ = foldTrSimple(q);
            String fAll = (fName + " " + fQ).trim();

            boolean match = id.equalsIgnoreCase(raw)
                    || (!needle.isEmpty() && (fAll.contains(needle) || (!fName.isEmpty() && needle.contains(fName)) || (!fQ.isEmpty() && needle.contains(fQ))))
                    || (!wantType.isEmpty() && wantType.equals(tp));

            if (!match && tokens.length > 0) {
                int hits = 0;
                int sig = 0;
                for (String tk : tokens) {
                    if (tk.length() < 2 || tk.equals("gorev") || tk.equals("takip") || tk.equals("kanal") || tk.equals("mac") || tk.equals("sil")) continue;
                    sig++;
                    if (fAll.contains(tk)) hits++;
                }
                if (sig > 0 && hits >= sig) match = true;
            }

            if (match) {
                removedNames.add(name.isEmpty() ? id : name);
            } else {
                next.put(o);
            }
        }
        if (!removedNames.isEmpty()) {
            saveTrackers(ctx, next);
            M11TrackerReceiver.ensureScheduled(ctx);
        }
        return removedNames;
    }

    public static synchronized boolean removeTracker(Context ctx, String trackerIdOrQuery) {
        return !removeTrackerBySmartQuery(ctx, trackerIdOrQuery).isEmpty();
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

    // ==================== PERSISTENT PERSONAL MEMORY (LEARN & RECALL) ====================
    public static synchronized JSONArray getMemories(Context ctx) {
        if (ctx == null) return new JSONArray();
        try {
            String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MEMORIES, "[]");
            return new JSONArray(raw != null ? raw : "[]");
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    public static synchronized String getMemoriesJson(Context ctx) {
        return getMemories(ctx).toString();
    }

    public static synchronized void saveMemories(Context ctx, JSONArray arr) {
        if (ctx == null || arr == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_MEMORIES, arr.toString())
                .apply();
    }

    public static synchronized JSONObject upsertMemory(Context ctx, String rawKey, String rawLabel, String rawValue, String rawCategory) {
        if (ctx == null) return null;
        String val = rawValue != null ? rawValue.trim() : "";
        if (val.isEmpty()) return null;
        String label = (rawLabel != null && !rawLabel.trim().isEmpty()) ? rawLabel.trim() : "Kişisel Bilgi";
        String key = (rawKey != null && !rawKey.trim().isEmpty())
                ? foldTrSimple(rawKey).replace(' ', '_')
                : foldTrSimple(label).replace(' ', '_');
        if (key.isEmpty()) key = "fact_" + Math.abs(val.toLowerCase(java.util.Locale.ROOT).hashCode());
        String cat = (rawCategory != null && !rawCategory.trim().isEmpty()) ? rawCategory.trim().toLowerCase(java.util.Locale.ROOT) : "fact";

        try {
            JSONArray cur = getMemories(ctx);
            JSONArray next = new JSONArray();
            JSONObject saved = new JSONObject();
            String fLabel = foldTrSimple(label);
            boolean replaced = false;

            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o == null) continue;
                String oKey = o.optString("key", "");
                String oLabelF = foldTrSimple(o.optString("label", ""));
                boolean same = key.equalsIgnoreCase(oKey)
                        || (!fLabel.isEmpty() && !fLabel.equals("kisisel bilgi") && !fLabel.equals("not") && fLabel.equals(oLabelF));
                if (same) {
                    if (!replaced) {
                        saved.put("id", o.optString("id", "mem_" + System.currentTimeMillis()));
                        saved.put("key", key);
                        saved.put("label", label);
                        saved.put("value", val);
                        saved.put("category", cat);
                        saved.put("updatedAt", System.currentTimeMillis());
                        next.put(saved);
                        replaced = true;
                    }
                } else {
                    next.put(o);
                }
            }
            if (!replaced) {
                saved.put("id", "mem_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 900 + 100));
                saved.put("key", key);
                saved.put("label", label);
                saved.put("value", val);
                saved.put("category", cat);
                saved.put("updatedAt", System.currentTimeMillis());
                next.put(saved);
            }
            // Keep up to 120 personal memories
            if (next.length() > 120) {
                JSONArray trimmed = new JSONArray();
                for (int i = next.length() - 120; i < next.length(); i++) trimmed.put(next.optJSONObject(i));
                next = trimmed;
            }
            saveMemories(ctx, next);
            return saved;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static synchronized String getMemoryValue(Context ctx, String key) {
        if (ctx == null || key == null || key.trim().isEmpty()) return "";
        String want = foldTrSimple(key).replace(' ', '_');
        JSONArray cur = getMemories(ctx);
        for (int i = cur.length() - 1; i >= 0; i--) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            if (want.equalsIgnoreCase(o.optString("key", ""))) {
                return o.optString("value", "").trim();
            }
        }
        return "";
    }

    public static synchronized java.util.List<JSONObject> searchMemories(Context ctx, String query) {
        java.util.List<JSONObject> hits = new java.util.ArrayList<>();
        if (ctx == null) return hits;
        JSONArray cur = getMemories(ctx);
        String needle = foldTrSimple(query);
        if (needle.isEmpty()) {
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null) hits.add(o);
            }
            return hits;
        }
        String[] tokens = needle.split("\\s+");
        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            String hay = foldTrSimple(o.optString("key", "").replace('_', ' ') + " "
                    + o.optString("label", "") + " " + o.optString("value", ""));
            if (hay.contains(needle) || needle.contains(foldTrSimple(o.optString("label", "")))) {
                hits.add(o);
                continue;
            }
            int sig = 0, matched = 0;
            for (String tk : tokens) {
                if (tk.length() < 2 || tk.equals("benim") || tk.equals("nedir") || tk.equals("neydi")
                        || tk.equals("ne") || tk.equals("soyle") || tk.equals("hafiza") || tk.equals("bilgi")) continue;
                sig++;
                if (hay.contains(tk)) matched++;
            }
            if (sig > 0 && matched >= Math.max(1, (sig + 1) / 2)) {
                hits.add(o);
            }
        }
        return hits;
    }

    public static synchronized java.util.List<String> deleteMemoryByQuery(Context ctx, String idOrQuery) {
        java.util.List<String> removed = new java.util.ArrayList<>();
        if (ctx == null || idOrQuery == null || idOrQuery.trim().isEmpty()) return removed;
        String raw = idOrQuery.trim();
        String needle = foldTrSimple(raw);
        String keyNeedle = needle.replace(' ', '_');
        JSONArray cur = getMemories(ctx);
        JSONArray next = new JSONArray();
        String[] tokens = needle.split("\\s+");

        for (int i = 0; i < cur.length(); i++) {
            JSONObject o = cur.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            String k = o.optString("key", "");
            String lbl = o.optString("label", "");
            String val = o.optString("value", "");
            String hay = foldTrSimple(k.replace('_', ' ') + " " + lbl + " " + val);
            boolean match = id.equalsIgnoreCase(raw) || k.equalsIgnoreCase(keyNeedle)
                    || (!needle.isEmpty() && (hay.contains(needle) || (!foldTrSimple(lbl).isEmpty() && needle.contains(foldTrSimple(lbl)))));
            if (!match && tokens.length > 0) {
                int sig = 0, hits = 0;
                for (String tk : tokens) {
                    if (tk.length() < 2 || tk.equals("benim") || tk.equals("hafiza") || tk.equals("hafizadan")
                            || tk.equals("sil") || tk.equals("unut") || tk.equals("kaldir")) continue;
                    sig++;
                    if (hay.contains(tk)) hits++;
                }
                if (sig > 0 && hits >= sig) match = true;
            }
            if (match) {
                removed.add(lbl + ": " + val);
            } else {
                next.put(o);
            }
        }
        if (!removed.isEmpty()) {
            saveMemories(ctx, next);
        }
        return removed;
    }

    public static synchronized int clearAllMemories(Context ctx) {
        if (ctx == null) return 0;
        JSONArray cur = getMemories(ctx);
        int cnt = cur.length();
        if (cnt > 0) saveMemories(ctx, new JSONArray());
        return cnt;
    }

    public static synchronized String buildMemoriesCompactText(Context ctx) {
        JSONArray arr = getMemories(ctx);
        if (arr.length() == 0) return "Henüz öğrenilmiş kişisel bilgi yok.";
        StringBuilder sb = new StringBuilder();
        int lim = Math.min(40, arr.length());
        for (int i = 0; i < lim; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            sb.append("• [").append(o.optString("key", "")).append("] ")
                    .append(o.optString("label", "")).append(": ")
                    .append(o.optString("value", "")).append("\n");
        }
        return sb.toString().trim();
    }

    // ==================== PENDING AUTO-CREATED PLANS QUEUE ====================
    public static synchronized void queuePendingPlans(Context ctx, JSONArray newPlans) {
        if (ctx == null || newPlans == null || newPlans.length() == 0) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray cur = new JSONArray(sp.getString(KEY_PENDING_PLANS, "[]"));
            for (int i = 0; i < newPlans.length(); i++) {
                JSONObject p = newPlans.optJSONObject(i);
                if (p == null) continue;
                String sk = p.optString("sourceKey", "").trim();
                boolean replaced = false;
                if (!sk.isEmpty()) {
                    for (int k = 0; k < cur.length(); k++) {
                        JSONObject existing = cur.optJSONObject(k);
                        if (existing != null && sk.equals(existing.optString("sourceKey", "").trim())) {
                            cur.put(k, p);
                            replaced = true;
                            break;
                        }
                    }
                }
                if (!replaced) cur.put(p);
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
