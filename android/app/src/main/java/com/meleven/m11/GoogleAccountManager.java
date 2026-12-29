package com.meleven.m11;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Direct On-Device Mobile Google Account Manager for Meleven Plan.
 * - Connects one or multiple Google accounts signed into the Android phone via native AccountManager picker
 * - Attributes incoming Gmail, Google Calendar, Tasks, Keep, Drive, Meet, Security & YouTube notifications
 *   directly to the connected Google account(s) (7-day auto-pruning store)
 * - Optionally forwards connected Google account alerts straight to Samsung Galaxy Watch 6
 * - Directly reads upcoming 7-day Google Calendar events for connected Google account(s) via CalendarContract
 */
public class GoogleAccountManager {

    private static final String PREFS = "meleven_google_accounts_v1";
    private static final String KEY_ACCOUNTS = "google_accounts_json";
    private static final String GOOGLE_NOTIFS_FILE = "google_notifs_v1.json";
    private static final String GOOGLE_CAL_CACHE_FILE = "google_calendar_v1.json";
    private static final long SEVEN_DAYS_MS = 7L * 24L * 3600L * 1000L;
    private static final int MAX_GOOGLE_NOTIFS = 300;
    private static final Object LOCK = new Object();

    private static final Pattern EMAIL_PAT = Pattern.compile("[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}");
    private static final Map<String, Long> RECENT_WATCH_RELAY = new HashMap<>();

    private static final String[] DEFAULT_COLORS = new String[]{
            "#4285F4", "#EA4335", "#34A853", "#FBBC05", "#A855F7", "#22D3EE"
    };

    public static boolean isGooglePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        return pkg.equals("com.google.android.gm")
                || pkg.equals("com.google.android.calendar")
                || pkg.equals("com.google.android.apps.tasks")
                || pkg.equals("com.google.android.keep")
                || pkg.equals("com.google.android.apps.docs")
                || pkg.startsWith("com.google.android.apps.docs.editors.")
                || pkg.equals("com.google.android.apps.meetings")
                || pkg.equals("com.google.android.apps.tachyon")
                || pkg.equals("com.google.android.gms")
                || pkg.equals("com.google.android.apps.classroom")
                || pkg.equals("com.google.android.youtube")
                || pkg.equals("com.google.android.apps.photos")
                || pkg.equals("com.google.android.googlequicksearchbox")
                || pkg.equals("com.android.vending");
    }

    public static String[] resolveServiceInfo(String pkg) {
        if (pkg == null) return new String[]{"google", "Google"};
        switch (pkg) {
            case "com.google.android.gm":
                return new String[]{"gmail", "Gmail"};
            case "com.google.android.calendar":
                return new String[]{"calendar", "Google Takvim"};
            case "com.google.android.apps.tasks":
                return new String[]{"tasks", "Google Görevler"};
            case "com.google.android.keep":
                return new String[]{"keep", "Google Keep"};
            case "com.google.android.apps.meetings":
            case "com.google.android.apps.tachyon":
                return new String[]{"meet", "Google Meet"};
            case "com.google.android.gms":
                return new String[]{"security", "Google Hesap & Güvenlik"};
            case "com.google.android.apps.classroom":
                return new String[]{"classroom", "Google Classroom"};
            case "com.google.android.youtube":
                return new String[]{"youtube", "YouTube"};
            case "com.google.android.apps.photos":
                return new String[]{"photos", "Google Fotoğraflar"};
            case "com.android.vending":
                return new String[]{"play", "Google Play"};
            case "com.google.android.googlequicksearchbox":
                return new String[]{"google", "Google"};
            default:
                if (pkg.startsWith("com.google.android.apps.docs")) {
                    return new String[]{"drive", "Google Drive"};
                }
                return new String[]{"google", "Google"};
        }
    }

    public static boolean isWatchPriorityGoogleService(String serviceKey) {
        return "gmail".equals(serviceKey)
                || "calendar".equals(serviceKey)
                || "tasks".equals(serviceKey)
                || "meet".equals(serviceKey)
                || "security".equals(serviceKey)
                || "keep".equals(serviceKey)
                || "classroom".equals(serviceKey)
                || "drive".equals(serviceKey);
    }

    private static JSONArray loadAccountsUnlocked(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_ACCOUNTS, "[]");
            return new JSONArray(raw != null ? raw : "[]");
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static void saveAccountsUnlocked(Context ctx, JSONArray arr) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACCOUNTS, arr.toString())
                .apply();
    }

    public static String getAccountsJson(Context ctx) {
        synchronized (LOCK) {
            return loadAccountsUnlocked(ctx).toString();
        }
    }

    public static List<String> getConnectedEmails(Context ctx) {
        List<String> out = new ArrayList<>();
        synchronized (LOCK) {
            JSONArray arr = loadAccountsUnlocked(ctx);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    String em = o.optString("email", "").trim();
                    if (!em.isEmpty()) out.add(em);
                }
            }
        }
        return out;
    }

    public static String addAccount(Context ctx, String rawEmail) {
        JSONObject res = new JSONObject();
        try {
            String em = rawEmail != null ? rawEmail.trim() : "";
            if (!em.contains("@") || em.length() < 5) {
                res.put("ok", false);
                res.put("error", "Geçerli bir Google e-posta adresi seçilmedi.");
                return res.toString();
            }
            synchronized (LOCK) {
                JSONArray cur = loadAccountsUnlocked(ctx);
                JSONArray next = new JSONArray();
                boolean existed = false;
                for (int i = 0; i < cur.length(); i++) {
                    JSONObject o = cur.optJSONObject(i);
                    if (o == null) continue;
                    if (em.equalsIgnoreCase(o.optString("email"))) {
                        existed = true;
                        next.put(o);
                    } else {
                        next.put(o);
                    }
                }
                if (!existed) {
                    JSONObject item = new JSONObject();
                    item.put("email", em);
                    item.put("label", em.split("@")[0]);
                    item.put("color", DEFAULT_COLORS[cur.length() % DEFAULT_COLORS.length]);
                    item.put("addedAt", System.currentTimeMillis());
                    next.put(item);
                    saveAccountsUnlocked(ctx, next);
                }
                res.put("ok", true);
                res.put("email", em);
                res.put("accounts", next);
                res.put("alreadyConnected", existed);
            }
            return res.toString();
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", e.getMessage() != null ? e.getMessage() : "Hata");
            } catch (Exception ignored) {}
            return res.toString();
        }
    }

    public static void removeAccount(Context ctx, String email) {
        if (email == null || email.trim().isEmpty()) return;
        String target = email.trim();
        synchronized (LOCK) {
            JSONArray cur = loadAccountsUnlocked(ctx);
            JSONArray next = new JSONArray();
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && !target.equalsIgnoreCase(o.optString("email"))) {
                    next.put(o);
                }
            }
            saveAccountsUnlocked(ctx, next);

            // Also prune cached notifications for removed account
            JSONArray notifs = readPrunedNotifsUnlocked(ctx, null);
            JSONArray cleanNotifs = new JSONArray();
            for (int i = 0; i < notifs.length(); i++) {
                JSONObject n = notifs.optJSONObject(i);
                if (n != null && !target.equalsIgnoreCase(n.optString("accountEmail"))) {
                    cleanNotifs.put(n);
                }
            }
            writeNotifsUnlocked(ctx, cleanNotifs);
        }
    }

    private static File notifsFile(Context ctx) {
        return new File(ctx.getFilesDir(), GOOGLE_NOTIFS_FILE);
    }

    private static File calendarCacheFile(Context ctx) {
        return new File(ctx.getFilesDir(), GOOGLE_CAL_CACHE_FILE);
    }

    private static JSONArray readPrunedNotifsUnlocked(Context ctx, boolean[] prunedFlag) {
        JSONArray out = new JSONArray();
        long cutoff = System.currentTimeMillis() - SEVEN_DAYS_MS;
        File f = notifsFile(ctx);
        if (!f.isFile()) return out;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 2_000_000)];
            int n = fis.read(buf);
            if (n <= 0) return out;
            JSONArray raw = new JSONArray(new String(buf, 0, n, StandardCharsets.UTF_8));
            for (int i = 0; i < raw.length(); i++) {
                JSONObject o = raw.optJSONObject(i);
                if (o == null) continue;
                long ts = o.optLong("ts", 0L);
                if (ts > 0 && ts >= cutoff) {
                    out.put(o);
                } else if (prunedFlag != null && prunedFlag.length > 0) {
                    prunedFlag[0] = true;
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void writeNotifsUnlocked(Context ctx, JSONArray arr) {
        try (FileOutputStream fos = new FileOutputStream(notifsFile(ctx))) {
            fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception ignored) {}
    }

    public static String getGoogleNotificationsJson(Context ctx) {
        synchronized (LOCK) {
            boolean[] pruned = new boolean[]{false};
            JSONArray arr = readPrunedNotifsUnlocked(ctx, pruned);
            if (pruned[0]) writeNotifsUnlocked(ctx, arr);
            return arr.toString();
        }
    }

    public static void deleteGoogleNotification(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        synchronized (LOCK) {
            JSONArray cur = readPrunedNotifsUnlocked(ctx, null);
            JSONArray next = new JSONArray();
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && !id.equals(o.optString("id"))) {
                    next.put(o);
                }
            }
            writeNotifsUnlocked(ctx, next);
        }
    }

    public static void clearGoogleNotifications(Context ctx) {
        synchronized (LOCK) {
            writeNotifsUnlocked(ctx, new JSONArray());
        }
    }

    /**
     * Records a notification directly from connected Google account sources (Gmail IMAP or Google Calendar)
     * into the 7-day Google account notification feed (zero NotificationListenerService needed!).
     */
    public static void recordDirectGoogleFeedItem(
            Context ctx,
            String accountEmail,
            String serviceKey,
            String serviceLabel,
            String title,
            String body,
            long ts
    ) {
        if (ctx == null || accountEmail == null || accountEmail.trim().isEmpty()) return;
        String em = accountEmail.trim();
        String safeTitle = title != null ? title.trim() : serviceLabel;
        String safeBody = body != null ? body.trim() : "";

        synchronized (LOCK) {
            JSONArray cur = readPrunedNotifsUnlocked(ctx, null);
            for (int i = 0; i < Math.min(20, cur.length()); i++) {
                JSONObject prev = cur.optJSONObject(i);
                if (prev == null) continue;
                if (em.equalsIgnoreCase(prev.optString("accountEmail"))
                        && serviceKey.equals(prev.optString("serviceKey"))
                        && safeTitle.equals(prev.optString("title"))
                        && safeBody.equals(prev.optString("body"))) {
                    return;
                }
            }
            JSONArray next = new JSONArray();
            try {
                JSONObject item = new JSONObject();
                item.put("id", "gn_" + ts + "_" + Math.abs((em + serviceKey + safeTitle).hashCode() % 10000));
                item.put("accountEmail", em);
                item.put("pkg", "gmail".equals(serviceKey) ? "com.google.android.gm" : "com.google.android.calendar");
                item.put("serviceKey", serviceKey);
                item.put("service", serviceLabel);
                item.put("title", safeTitle);
                item.put("body", safeBody);
                item.put("subText", em);
                item.put("ts", ts);
                item.put("expiresAt", ts + SEVEN_DAYS_MS);
                next.put(item);
            } catch (Exception ignored) {
                return;
            }
            for (int i = 0; i < cur.length() && next.length() < MAX_GOOGLE_NOTIFS; i++) {
                next.put(cur.opt(i));
            }
            writeNotifsUnlocked(ctx, next);
        }
        MainActivity act = MainActivity.getForegroundActivity();
        if (act != null) {
            act.notifyGoogleAccountDataChanged();
        }
    }

    private static String extractFirstEmail(String text) {
        if (text == null || !text.contains("@")) return "";
        Matcher m = EMAIL_PAT.matcher(text);
        return m.find() ? m.group(0).trim() : "";
    }

    /**
     * Matches an incoming Android notification from a Google app to one of the user's connected mobile Google accounts.
     * Saves it to the 7-day Google Notifications store and optionally forwards it to Samsung Galaxy Watch 6!
     * Returns the matched Google account email, or null if not matched.
     */
    public static String handleIncomingNotification(
            Context ctx,
            String pkg,
            String title,
            String body,
            String subText,
            String summaryText,
            String infoText,
            String sbnTag,
            String channelId,
            long ts,
            boolean allowWatchRelay
    ) {
        if (ctx == null || !isGooglePackage(pkg)) return null;
        List<String> connected = getConnectedEmails(ctx);
        if (connected.isEmpty()) return null;

        String[] metaFields = new String[]{subText, summaryText, infoText, sbnTag, channelId, title, body};
        String matchedAccount = null;

        // 1) Exact match against connected Google account emails in notification metadata
        for (String field : metaFields) {
            if (field == null || field.isEmpty()) continue;
            String lowField = field.toLowerCase(Locale.ROOT);
            for (String acc : connected) {
                if (lowField.contains(acc.toLowerCase(Locale.ROOT))) {
                    matchedAccount = acc;
                    break;
                }
            }
            if (matchedAccount != null) break;
        }

        // 2) If Gmail/Google notification explicitly tagged a DIFFERENT @email in subText/summaryText, do not misattribute!
        if (matchedAccount == null) {
            String explicit = extractFirstEmail(subText);
            if (explicit.isEmpty()) explicit = extractFirstEmail(summaryText);
            if (!explicit.isEmpty()) {
                return null;
            }
            // Otherwise (e.g. Calendar, Tasks, Keep, Security alerts without subText email), attach to primary connected Google account
            matchedAccount = connected.get(0);
        }

        String[] svc = resolveServiceInfo(pkg);
        String serviceKey = svc[0];
        String serviceLabel = svc[1];

        boolean savedNew = false;
        synchronized (LOCK) {
            JSONArray cur = readPrunedNotifsUnlocked(ctx, null);
            for (int i = 0; i < Math.min(12, cur.length()); i++) {
                JSONObject prev = cur.optJSONObject(i);
                if (prev == null) continue;
                if (pkg.equals(prev.optString("pkg"))
                        && matchedAccount.equalsIgnoreCase(prev.optString("accountEmail"))
                        && title.equals(prev.optString("title"))
                        && body.equals(prev.optString("body"))
                        && Math.abs(ts - prev.optLong("ts", 0L)) < 15_000L) {
                    return matchedAccount; // duplicate repost
                }
            }

            JSONArray next = new JSONArray();
            try {
                JSONObject item = new JSONObject();
                item.put("id", "gn_" + ts + "_" + Math.abs((matchedAccount + pkg + title).hashCode() % 10000));
                item.put("accountEmail", matchedAccount);
                item.put("pkg", pkg);
                item.put("serviceKey", serviceKey);
                item.put("service", serviceLabel);
                item.put("title", title);
                item.put("body", body);
                item.put("subText", subText != null ? subText : "");
                item.put("ts", ts);
                item.put("expiresAt", ts + SEVEN_DAYS_MS);
                next.put(item);
                savedNew = true;
            } catch (Exception ignored) {
                return matchedAccount;
            }
            for (int i = 0; i < cur.length() && next.length() < MAX_GOOGLE_NOTIFS; i++) {
                next.put(cur.opt(i));
            }
            writeNotifsUnlocked(ctx, next);
        }

        // Relay important Google account notifications (Gmail, Calendar, Tasks, Meet, Security, Keep) to Samsung Watch 6!
        if (savedNew
                && allowWatchRelay
                && WatchBridgeHelper.isWatchBridgeEnabled(ctx)
                && WatchBridgeHelper.isGoogleWatchForwardEnabled(ctx)
                && isWatchPriorityGoogleService(serviceKey)) {
            long now = System.currentTimeMillis();
            String dedupeKey = matchedAccount + "|" + pkg + "|" + title;
            Long lastRelay = RECENT_WATCH_RELAY.get(dedupeKey);
            if (lastRelay == null || (now - lastRelay) > 15_000L) {
                RECENT_WATCH_RELAY.put(dedupeKey, now);
                if (RECENT_WATCH_RELAY.size() > 60) RECENT_WATCH_RELAY.clear();
                String watchTitle = ("gmail".equals(serviceKey) ? "📧 " : "🔵 ") + serviceLabel + " · " + title;
                String watchBody = (body != null && !body.isEmpty() ? body + " " : "") + "(" + matchedAccount + ")";
                int nid = 8200 + Math.abs(dedupeKey.hashCode() % 700);
                PlanAlarmReceiver.postMailOrGoogleNotification(ctx, watchTitle, watchBody.trim(), nid);
            }
        }

        return matchedAccount;
    }

    public static boolean hasCalendarPermission(Context ctx) {
        return ctx.checkSelfPermission("android.permission.READ_CALENDAR") == PackageManager.PERMISSION_GRANTED;
    }

    public static String getCachedCalendarEventsJson(Context ctx) {
        File f = calendarCacheFile(ctx);
        if (!f.isFile()) return "[]";
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 1_000_000)];
            int n = fis.read(buf);
            if (n > 0) return new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
        return "[]";
    }

    /**
     * Reads upcoming 7-day Google Calendar events directly from Android's synced CalendarContract
     * for the user's connected mobile Google account(s).
     */
    public static String syncGoogleCalendarEvents(Context ctx) {
        JSONObject res = new JSONObject();
        try {
            List<String> accounts = getConnectedEmails(ctx);
            if (accounts.isEmpty()) {
                res.put("ok", false);
                res.put("error", "Önce bir Google hesabı bağla.");
                res.put("events", new JSONArray());
                return res.toString();
            }
            if (!hasCalendarPermission(ctx)) {
                res.put("ok", false);
                res.put("needPermission", true);
                res.put("error", "Google Takvim etkinliklerini okumak için Takvim izni gerekli.");
                res.put("events", new JSONArray());
                return res.toString();
            }

            Set<String> accLower = new HashSet<>();
            for (String a : accounts) accLower.add(a.toLowerCase(Locale.ROOT));

            ContentResolver cr = ctx.getContentResolver();
            Map<Long, String> calIdToEmail = new HashMap<>();

            // 1) Find Google calendars matching connected mobile Google account(s)
            String[] calProj = new String[]{
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.ACCOUNT_NAME,
                    CalendarContract.Calendars.ACCOUNT_TYPE
            };
            try (Cursor cc = cr.query(CalendarContract.Calendars.CONTENT_URI, calProj,
                    CalendarContract.Calendars.ACCOUNT_TYPE + "=?", new String[]{"com.google"}, null)) {
                if (cc != null) {
                    while (cc.moveToNext()) {
                        long id = cc.getLong(0);
                        String accName = cc.getString(1);
                        if (accName != null && accLower.contains(accName.toLowerCase(Locale.ROOT))) {
                            calIdToEmail.put(id, accName);
                        }
                    }
                }
            }

            JSONArray events = new JSONArray();
            if (!calIdToEmail.isEmpty()) {
                long now = System.currentTimeMillis();
                long end = now + SEVEN_DAYS_MS;

                Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
                ContentUris.appendId(builder, now - 3600_000L);
                ContentUris.appendId(builder, end);

                String[] instProj = new String[]{
                        CalendarContract.Instances.EVENT_ID,
                        CalendarContract.Instances.CALENDAR_ID,
                        CalendarContract.Instances.TITLE,
                        CalendarContract.Instances.BEGIN,
                        CalendarContract.Instances.END,
                        CalendarContract.Instances.EVENT_LOCATION,
                        CalendarContract.Instances.ALL_DAY
                };

                SimpleDateFormat isoFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
                SimpleDateFormat hmFmt = new SimpleDateFormat("HH:mm", Locale.ROOT);

                try (Cursor ic = cr.query(builder.build(), instProj, null, null, CalendarContract.Instances.BEGIN + " ASC")) {
                    if (ic != null) {
                        int count = 0;
                        while (ic.moveToNext() && count < 40) {
                            long calId = ic.getLong(1);
                            String ownerEmail = calIdToEmail.get(calId);
                            if (ownerEmail == null) continue;
                            String title = ic.getString(2);
                            if (title == null || title.trim().isEmpty()) continue;
                            long beginMs = ic.getLong(3);
                            long endMs = ic.getLong(4);
                            String loc = ic.getString(5);
                            boolean allDay = ic.getInt(6) != 0;

                            Date startDate = new Date(beginMs);
                            JSONObject ev = new JSONObject();
                            ev.put("id", "gcal_" + ic.getLong(0) + "_" + beginMs);
                            ev.put("title", title.trim());
                            ev.put("accountEmail", ownerEmail);
                            ev.put("startMs", beginMs);
                            ev.put("endMs", endMs);
                            ev.put("dateIso", isoFmt.format(startDate));
                            ev.put("timeHm", allDay ? "09:00" : hmFmt.format(startDate));
                            ev.put("allDay", allDay);
                            ev.put("location", loc != null ? loc.trim() : "");
                            events.put(ev);
                            // Also log upcoming Google Calendar event into the 7-day Google feed & vault
                            String evDetail = isoFmt.format(startDate) + " · " + (allDay ? "Tüm gün" : hmFmt.format(startDate))
                                    + (loc != null && !loc.trim().isEmpty() ? (" · " + loc.trim()) : "");
                            recordDirectGoogleFeedItem(ctx, ownerEmail, "calendar", "Google Takvim", title.trim(), evDetail, System.currentTimeMillis());
                            NotificationVaultStore.saveCaptured(ctx, "com.google.android.calendar", "Google Takvim", "📅 " + title.trim(), evDetail + " (" + ownerEmail + ")", System.currentTimeMillis(), ownerEmail);
                            count++;
                        }
                    }
                }
            }

            try (FileOutputStream fos = new FileOutputStream(calendarCacheFile(ctx))) {
                fos.write(events.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } catch (Exception ignored) {}

            res.put("ok", true);
            res.put("events", events);
            res.put("count", events.length());
            return res.toString();
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", "Takvim okunamadı: " + (e.getMessage() != null ? e.getMessage() : "Hata"));
                res.put("events", new JSONArray());
            } catch (Exception ignored) {}
            return res.toString();
        }
    }
}
