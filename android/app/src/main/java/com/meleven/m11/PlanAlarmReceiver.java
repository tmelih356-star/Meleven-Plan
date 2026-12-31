package com.meleven.m11;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Instant-Fire Exact Alarm & Samsung Galaxy Watch 6 / Wear OS Notification Engine (v22.0):
 * - Uses USE_EXACT_ALARM + AlarmManager.setAlarmClock() so every plan fires at the EXACT SECOND (:00)
 *   even when screen is locked, phone is in Doze mode, or completely OFFLINE!
 * - Uses stable name-based raw URIs (never numeric R.raw IDs that break across APK rebuilds!)
 * - Plays crisp USAGE_ALARM synthesized tones + strong USAGE_ALARM vibration directly on the phone
 *   while posting a Watch-6-alerting channel (IMPORTANCE_HIGH + vibration + valid sound URI + WearableExtender)
 *   so BOTH phone sound/vibration AND Samsung Galaxy Watch 6 alerts work reliably every single time!
 */
public class PlanAlarmReceiver extends BroadcastReceiver {

    // Stale legacy channels (cleaned up on upgrade)
    private static final String[] LEGACY_CHANNELS = new String[]{
            "meleven_plan_headsup_v11",
            "meleven_plan_chime_v16",
            "meleven_plan_pulse_v16",
            "meleven_plan_urgent_v16",
            "meleven_plan_soft_v16",
            "meleven_plan_vib_v16",
            "meleven_plan_mail_v16",
            "meleven_plan_silent_v16"
    };

    // Clean v22 channels with stable name-based resource URIs
    public static final String CH_PLAN_ALERT  = "meleven_plan_alert_v22";
    public static final String CH_MAIL_WATCH  = "meleven_plan_mail_v22";
    public static final String CH_SILENT      = "meleven_plan_silent_v22";

    public static final String ACTION_WATCH_SNOOZE  = "com.meleven.plan.ACTION_WATCH_SNOOZE";
    public static final String ACTION_WATCH_DISMISS = "com.meleven.plan.ACTION_WATCH_DISMISS";

    public static final String EXTRA_PLAN_ID     = "plan_id";
    public static final String EXTRA_SLOT_KEY    = "slot_key";
    public static final String EXTRA_TITLE       = "plan_title";
    public static final String EXTRA_NOTE        = "plan_note";
    public static final String EXTRA_TIME        = "plan_time";
    public static final String EXTRA_ALERT_STYLE = "alert_style";
    public static final String EXTRA_SOUND_TONE  = "sound_tone";
    public static final String EXTRA_REPEAT_DAYS = "repeat_days"; // 0=none, 1=daily, 7=weekly
    public static final String EXTRA_SEND_WATCH  = "send_to_watch";
    public static final String EXTRA_EPOCH       = "plan_epoch";
    public static final String EXTRA_NOTIF_ID    = "notif_id";

    private static int nextUniqueNotifId() {
        return (int) (Math.abs(System.currentTimeMillis() ^ System.nanoTime()) % 850000L) + 10000;
    }

    private static final String PREFS_CANCEL    = "meleven_cancelled_plans_v14";
    private static final String KEY_CANCEL_IDS  = "cancelled_ids";
    private static final String KEY_RESET_EPOCH = "reset_epoch_ms";

    private static final String PREFS_REGISTRY  = "meleven_alarm_registry_v22";
    private static final String KEY_SLOTS_JSON  = "slots_json";

    private static final long[] VIB_NORMAL = new long[]{0, 320, 140, 320, 140, 380};
    private static final long[] VIB_URGENT = new long[]{0, 380, 110, 380, 110, 480};
    private static final long[] VIB_SOFT   = new long[]{0, 220, 140, 240};
    private static final long[] VIB_MAIL   = new long[]{0, 180, 100, 220};

    public static boolean canScheduleExact(Context ctx) {
        if (ctx == null) return false;
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        } catch (Exception ignored) {
            return true;
        }
    }

    public static void markPlanCancelled(Context ctx, String planId) {
        if (ctx == null || planId == null || planId.isEmpty()) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE);
        HashSet<String> set = new HashSet<>(sp.getStringSet(KEY_CANCEL_IDS, new HashSet<>()));
        set.add(planId);
        sp.edit().putStringSet(KEY_CANCEL_IDS, set).apply();
        removePlanFromRegistry(ctx, planId);
    }

    public static void markPlanActive(Context ctx, String planId) {
        if (ctx == null || planId == null || planId.isEmpty()) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE);
        HashSet<String> set = new HashSet<>(sp.getStringSet(KEY_CANCEL_IDS, new HashSet<>()));
        if (set.remove(planId)) {
            sp.edit().putStringSet(KEY_CANCEL_IDS, set).apply();
        }
    }

    public static long bumpResetEpoch(Context ctx) {
        long now = System.currentTimeMillis();
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_RESET_EPOCH, now)
                    .putStringSet(KEY_CANCEL_IDS, new HashSet<>())
                    .apply();
            ctx.getSharedPreferences(PREFS_REGISTRY, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SLOTS_JSON, "[]")
                    .apply();
        }
        return now;
    }

    public static long getResetEpoch(Context ctx) {
        if (ctx == null) return 0L;
        return ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE).getLong(KEY_RESET_EPOCH, 0L);
    }

    // ==================== PERSISTENT ALARM REGISTRY (SURVIVES REBOOT OFFLINE) ====================
    public static synchronized void saveSlotToRegistry(
            Context ctx,
            String planId,
            String slotKey,
            String title,
            String note,
            String timeHm,
            String alertStyle,
            String soundTone,
            int repeatDays,
            boolean sendToWatch,
            long triggerAtMs,
            long epochMs
    ) {
        if (ctx == null || slotKey == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_REGISTRY, Context.MODE_PRIVATE);
            JSONArray cur = new JSONArray(sp.getString(KEY_SLOTS_JSON, "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && !slotKey.equals(o.optString("slotKey"))) {
                    next.put(o);
                }
            }
            JSONObject item = new JSONObject();
            item.put("planId", planId != null ? planId : "");
            item.put("slotKey", slotKey);
            item.put("title", title != null ? title : "");
            item.put("note", note != null ? note : "");
            item.put("timeHm", timeHm != null ? timeHm : "");
            item.put("alertStyle", alertStyle != null ? alertStyle : "sound_vibrate");
            item.put("soundTone", soundTone != null ? soundTone : "chime");
            item.put("repeatDays", repeatDays);
            item.put("sendToWatch", sendToWatch);
            item.put("triggerAtMs", triggerAtMs);
            item.put("epochMs", epochMs);
            next.put(item);
            sp.edit().putString(KEY_SLOTS_JSON, next.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized void removePlanFromRegistry(Context ctx, String planId) {
        if (ctx == null || planId == null || planId.isEmpty()) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_REGISTRY, Context.MODE_PRIVATE);
            JSONArray cur = new JSONArray(sp.getString(KEY_SLOTS_JSON, "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o != null && !planId.equals(o.optString("planId"))) {
                    next.put(o);
                }
            }
            sp.edit().putString(KEY_SLOTS_JSON, next.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized void rescheduleAllSavedAlarms(Context ctx) {
        if (ctx == null) return;
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_REGISTRY, Context.MODE_PRIVATE);
            JSONArray cur = new JSONArray(sp.getString(KEY_SLOTS_JSON, "[]"));
            JSONArray kept = new JSONArray();
            long now = System.currentTimeMillis();
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;

            for (int i = 0; i < cur.length(); i++) {
                JSONObject o = cur.optJSONObject(i);
                if (o == null) continue;
                long trig = o.optLong("triggerAtMs", 0L);
                int rep = o.optInt("repeatDays", 0);
                while (trig <= now && rep > 0) {
                    trig += rep * 86_400_000L;
                }
                if (trig <= now) continue;
                o.put("triggerAtMs", trig);
                kept.put(o);

                String slotKey = o.optString("slotKey");
                Intent intent = new Intent(ctx, PlanAlarmReceiver.class);
                intent.putExtra(EXTRA_PLAN_ID, o.optString("planId"));
                intent.putExtra(EXTRA_SLOT_KEY, slotKey);
                intent.putExtra(EXTRA_TITLE, o.optString("title"));
                intent.putExtra(EXTRA_NOTE, o.optString("note", ""));
                intent.putExtra(EXTRA_TIME, o.optString("timeHm"));
                intent.putExtra(EXTRA_ALERT_STYLE, o.optString("alertStyle", "sound_vibrate"));
                intent.putExtra(EXTRA_SOUND_TONE, o.optString("soundTone", "chime"));
                intent.putExtra(EXTRA_REPEAT_DAYS, rep);
                intent.putExtra(EXTRA_SEND_WATCH, o.optBoolean("sendToWatch", true));
                intent.putExtra(EXTRA_EPOCH, o.optLong("epochMs", now));
                PendingIntent pi = PendingIntent.getBroadcast(ctx, Math.abs(slotKey.hashCode()), intent, flags);
                scheduleExactClock(ctx, am, trig, pi);
            }
            sp.edit().putString(KEY_SLOTS_JSON, kept.toString()).apply();
        } catch (Exception ignored) {}
    }

    // Stable name-based URI (NEVER breaks when APK resources are rebuilt!)
    private static Uri rawSoundUriByName(Context ctx, String rawName) {
        return Uri.parse("android.resource://" + ctx.getPackageName() + "/raw/" + rawName);
    }

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            for (String oldId : LEGACY_CHANNELS) {
                try { nm.deleteNotificationChannel(oldId); } catch (Exception ignored) {}
            }

            // 1) Plan Alerts Channel: IMPORTANCE_HIGH + vibration + valid quiet trigger WAV
            //    -> Any connected Android smartwatch wakes & vibrates; Phone plays loud crisp USAGE_ALARM custom melody with ZERO double-ding!
            NotificationChannel cPlan = new NotificationChannel(
                    CH_PLAN_ALERT,
                    "Plan Hatırlatıcıları (Sesli & Akıllı Saat)",
                    NotificationManager.IMPORTANCE_HIGH
            );
            cPlan.setDescription("Plan alarmları (telefon sesli + Bluetooth akıllı saat titreşimli)");
            cPlan.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            cPlan.enableLights(true);
            cPlan.setLightColor(0xFFFF6A00);
            cPlan.enableVibration(true);
            cPlan.setVibrationPattern(VIB_NORMAL);
            AudioAttributes notifAttrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            cPlan.setSound(rawSoundUriByName(ctx, "tone_watch_trigger"), notifAttrs);
            nm.createNotificationChannel(cPlan);

            // 2) Email & Google Channel: real crisp tone_mail.wav + vibration + universal smartwatch compatible
            NotificationChannel cMail = new NotificationChannel(
                    CH_MAIL_WATCH,
                    "E-Posta & Google Bildirimleri (Akıllı Saat)",
                    NotificationManager.IMPORTANCE_HIGH
            );
            cMail.setDescription("Gelen Gmail/IMAP e-posta ve Google Takvim bildirimleri");
            cMail.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            cMail.enableLights(true);
            cMail.setLightColor(0xFF4285F4);
            cMail.enableVibration(true);
            cMail.setVibrationPattern(VIB_MAIL);
            cMail.setSound(rawSoundUriByName(ctx, "tone_mail"), notifAttrs);
            nm.createNotificationChannel(cMail);

            // 3) Silent Channel
            NotificationChannel cQ = new NotificationChannel(CH_SILENT, "Planlayıcı (Sessiz)", NotificationManager.IMPORTANCE_LOW);
            cQ.setDescription("Sessiz plan bildirimleri");
            cQ.setSound(null, null);
            cQ.enableVibration(false);
            nm.createNotificationChannel(cQ);
        }
    }

    public static void postOsNotification(Context ctx, String title, String body, int notifId) {
        postOsNotification(ctx, title, body, notifId, "sound_vibrate", "chime", null, false);
    }

    public static void postOsNotification(Context ctx, String title, String body, int notifId, String alertStyle) {
        postOsNotification(ctx, title, body, notifId, alertStyle, "chime", null, false);
    }

    public static void postOsNotification(Context ctx, String title, String body, int notifId, String alertStyle, String soundTone) {
        postOsNotification(ctx, title, body, notifId, alertStyle, soundTone, null, false);
    }

    public static void postMailOrGoogleNotification(Context ctx, String title, String body, int notifId) {
        postOsNotification(ctx, title, body, notifId, "sound_vibrate", "mail", null, true);
    }

    public static void postOsNotification(
            Context ctx,
            String title,
            String body,
            int notifId,
            String alertStyle,
            String soundTone,
            String planId,
            boolean isMailOrGoogle
    ) {
        postOsNotification(ctx, title, body, notifId, alertStyle, soundTone, planId, isMailOrGoogle, true);
    }

    public static void postOsNotification(
            Context ctx,
            String title,
            String body,
            int notifId,
            String alertStyle,
            String soundTone,
            String planId,
            boolean isMailOrGoogle,
            boolean allowWatchBridge
    ) {
        ensureChannel(ctx);
        String style = alertStyle != null ? alertStyle : "sound_vibrate";
        String tone = (soundTone != null && !soundTone.isEmpty()) ? soundTone : "chime";

        // For Plan Alarms (not mail), ALWAYS fire crisp audible USAGE_ALARM sound + strong vibration directly!
        if (!isMailOrGoogle && !"silent".equals(style)) {
            playCustomAlarmToneAndVibrate(ctx, style, tone);
        }

        if (Build.VERSION.SDK_INT >= 33) {
            if (ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        // Always use a fresh unique ID when caller passes <= 0 so smartwatches ALWAYS wake & vibrate!
        int effectiveNotifId = notifId > 0 ? notifId : nextUniqueNotifId();

        String chId = isMailOrGoogle
                ? CH_MAIL_WATCH
                : ("silent".equals(style) ? CH_SILENT : CH_PLAN_ALERT);
        boolean watchEnabled = allowWatchBridge && WatchBridgeHelper.isWatchBridgeEnabled(ctx);

        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (isMailOrGoogle) {
            openIntent.putExtra("open_tab", "mail");
        }
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentPi = PendingIntent.getActivity(ctx, effectiveNotifId, openIntent, piFlags);

        Notification.Builder nb;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nb = new Notification.Builder(ctx, chId);
        } else {
            nb = new Notification.Builder(ctx);
            nb.setPriority("silent".equals(style) ? Notification.PRIORITY_LOW : Notification.PRIORITY_HIGH);
            if (!"silent".equals(style)) nb.setDefaults(Notification.DEFAULT_ALL);
        }

        String safeTitle = (title != null && !title.isEmpty()) ? title : "Meleven Plan";
        String safeBody = body != null ? body : "";

        nb.setSmallIcon(R.drawable.ic_stat_meleven)
          .setColor(LauncherIconManager.getAccentColorInt(ctx))
          .setContentTitle(safeTitle)
          .setContentText(safeBody)
          .setStyle(new Notification.BigTextStyle().bigText(safeBody).setBigContentTitle(safeTitle))
          .setTicker(safeTitle + (safeBody.isEmpty() ? "" : (" — " + safeBody)))
          .setAutoCancel(true)
          .setOnlyAlertOnce(false)
          .setShowWhen(true)
          .setWhen(System.currentTimeMillis())
          .setVisibility(Notification.VISIBILITY_PUBLIC)
          .setCategory(isMailOrGoogle ? Notification.CATEGORY_EMAIL : Notification.CATEGORY_REMINDER)
          .setLocalOnly(!watchEnabled)
          .setContentIntent(contentPi);

        try {
            Bitmap large = BitmapFactory.decodeResource(ctx.getResources(), LauncherIconManager.getLargeIconRes(ctx));
            if (large != null) nb.setLargeIcon(large);
        } catch (Exception ignored) {}

        if (watchEnabled) {
            Notification.WearableExtender wear = new Notification.WearableExtender()
                    .setHintScreenTimeout(Notification.WearableExtender.SCREEN_TIMEOUT_LONG)
                    .setContentIntentAvailableOffline(true);

            if (!isMailOrGoogle) {
                String effectivePlanId = (planId != null && !planId.isEmpty()) ? planId : ("n_" + effectiveNotifId);
                Intent snoozeIntent = new Intent(ctx, PlanAlarmReceiver.class);
                snoozeIntent.setAction(ACTION_WATCH_SNOOZE);
                snoozeIntent.putExtra(EXTRA_PLAN_ID, effectivePlanId);
                snoozeIntent.putExtra(EXTRA_TITLE, safeTitle);
                snoozeIntent.putExtra(EXTRA_NOTE, safeBody);
                snoozeIntent.putExtra(EXTRA_NOTIF_ID, effectiveNotifId);
                snoozeIntent.putExtra(EXTRA_ALERT_STYLE, style);
                snoozeIntent.putExtra(EXTRA_SOUND_TONE, tone);
                PendingIntent snoozePi = PendingIntent.getBroadcast(ctx, effectiveNotifId + 30001, snoozeIntent, piFlags);

                Intent dismissIntent = new Intent(ctx, PlanAlarmReceiver.class);
                dismissIntent.setAction(ACTION_WATCH_DISMISS);
                dismissIntent.putExtra(EXTRA_NOTIF_ID, effectiveNotifId);
                PendingIntent dismissPi = PendingIntent.getBroadcast(ctx, effectiveNotifId + 60001, dismissIntent, piFlags);

                Notification.Action snoozeAct = new Notification.Action.Builder(
                        Icon.createWithResource(ctx, android.R.drawable.ic_lock_idle_alarm),
                        "+15 dk Ertele",
                        snoozePi
                ).build();
                Notification.Action dismissAct = new Notification.Action.Builder(
                        Icon.createWithResource(ctx, android.R.drawable.ic_menu_close_clear_cancel),
                        "Tamam",
                        dismissPi
                ).build();

                nb.addAction(snoozeAct);
                nb.addAction(dismissAct);
                wear.addAction(snoozeAct);
                wear.addAction(dismissAct);
            }
            nb.extend(wear);
        }

        nm.notify(effectiveNotifId, nb.build());
        if (watchEnabled && !"silent".equals(style)) {
            WatchBridgeHelper.pushDirectBleAlertIfSupported(ctx, safeTitle, safeBody);
        }
        if (!isMailOrGoogle) {
            NotificationVaultStore.saveCaptured(ctx, "meleven.plan", "Plan Alarmı", safeTitle, safeBody, System.currentTimeMillis());
        }
    }

    public static void playCustomAlarmToneAndVibrate(Context ctx, String alertStyle, String soundTone) {
        final String style = alertStyle != null ? alertStyle : "sound_vibrate";
        final String tone = (soundTone != null && !soundTone.isEmpty()) ? soundTone : "chime";
        final boolean wantSound = "sound_vibrate".equals(style) || "sound".equals(style);
        final boolean wantVib = "sound_vibrate".equals(style) || "vibrate".equals(style);

        if (wantVib) {
            triggerStrongVibration(ctx, tone);
        }
        if (wantSound) {
            new Thread(() -> playSynthesizedOrSystemTone(ctx, tone), "Meleven-AlarmTone").start();
        }
    }

    private static void triggerStrongVibration(Context ctx, String tone) {
        try {
            Vibrator vib = null;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) vib = vm.getDefaultVibrator();
            }
            if (vib == null) {
                vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vib != null && vib.hasVibrator()) {
                long[] pat = "urgent".equalsIgnoreCase(tone) ? VIB_URGENT
                        : ("soft".equalsIgnoreCase(tone) ? VIB_SOFT : VIB_NORMAL);
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createWaveform(pat, -1), attrs);
                } else {
                    vib.vibrate(pat, -1, attrs);
                }
            }
        } catch (Exception ignored) {}
    }

    private static void playSynthesizedOrSystemTone(Context ctx, String tone) {
        if ("classic".equalsIgnoreCase(tone)) {
            try {
                Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (uri != null) {
                    Ringtone rt = RingtoneManager.getRingtone(ctx, uri);
                    if (rt != null) {
                        rt.setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                        rt.play();
                        Thread.sleep(2000);
                        if (rt.isPlaying()) rt.stop();
                        return;
                    }
                }
            } catch (Exception ignored) {}
        }

        int[][] seq;
        if ("pulse".equalsIgnoreCase(tone)) {
            seq = new int[][]{{659, 110, 25}, {880, 110, 25}, {1319, 200, 80}, {880, 110, 25}, {1319, 280, 30}};
        } else if ("urgent".equalsIgnoreCase(tone)) {
            seq = new int[][]{{960, 150, 30}, {720, 150, 35}, {960, 150, 30}, {1046, 220, 70}, {960, 150, 30}, {1046, 280, 30}};
        } else if ("soft".equalsIgnoreCase(tone)) {
            seq = new int[][]{{440, 210, 40}, {554, 210, 40}, {659, 360, 40}};
        } else {
            // chime / crystal / meleven
            seq = new int[][]{{587, 125, 22}, {784, 125, 22}, {1047, 240, 85}, {587, 125, 22}, {784, 125, 22}, {1175, 320, 30}};
        }

        final int sampleRate = 22050;
        int totalMs = 0;
        for (int[] n : seq) totalMs += n[1] + n[2];
        int totalSamples = (sampleRate * totalMs) / 1000;
        short[] pcm = new short[Math.max(1024, totalSamples)];
        int pos = 0;

        for (int[] n : seq) {
            int freq = n[0];
            int durSamples = (sampleRate * n[1]) / 1000;
            int gapSamples = (sampleRate * n[2]) / 1000;
            int attack = Math.max(1, Math.min(durSamples / 5, (sampleRate * 12) / 1000));
            for (int i = 0; i < durSamples && pos < pcm.length; i++) {
                double t = (double) i / sampleRate;
                double env;
                if (i < attack) {
                    env = (double) i / attack;
                } else {
                    double rem = 1.0 - ((double) (i - attack) / Math.max(1, durSamples - attack));
                    env = Math.pow(Math.max(0.0, rem), 0.78);
                }
                double wave = Math.sin(2.0 * Math.PI * freq * t) + 0.25 * Math.sin(4.0 * Math.PI * freq * t);
                int val = (int) (wave * env * 22000);
                if (val > 32767) val = 32767;
                if (val < -32768) val = -32768;
                pcm[pos++] = (short) val;
            }
            pos = Math.min(pcm.length, pos + gapSamples);
        }

        AudioTrack track = null;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            track = new AudioTrack(attrs, fmt, pcm.length * 2, AudioTrack.MODE_STATIC, 0);
            track.write(pcm, 0, pcm.length);
            track.play();
            Thread.sleep(totalMs + 220L);
        } catch (Exception ignored) {
        } finally {
            if (track != null) {
                try { track.stop(); } catch (Exception ignored) {}
                try { track.release(); } catch (Exception ignored) {}
            }
        }
    }

    public static void scheduleExactClock(Context ctx, AlarmManager am, long triggerAtMs, PendingIntent alarmPi) {
        if (am == null || alarmPi == null) return;
        try {
            boolean canExact = canScheduleExact(ctx);
            if (canExact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                Intent showIntent = new Intent(ctx, MainActivity.class);
                int showFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) showFlags |= PendingIntent.FLAG_IMMUTABLE;
                PendingIntent showPi = PendingIntent.getActivity(ctx, 9001, showIntent, showFlags);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(triggerAtMs, showPi), alarmPi);
                return;
            }
            if (canExact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, alarmPi);
                return;
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, alarmPi);
        } else {
            am.set(AlarmManager.RTC_WAKEUP, triggerAtMs, alarmPi);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();

        if (ACTION_WATCH_DISMISS.equals(action)) {
            int nid = intent.getIntExtra(EXTRA_NOTIF_ID, -1);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nid >= 0) nm.cancel(nid);
            return;
        }

        if (ACTION_WATCH_SNOOZE.equals(action)) {
            int nid = intent.getIntExtra(EXTRA_NOTIF_ID, -1);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nid >= 0) nm.cancel(nid);

            String planId = intent.getStringExtra(EXTRA_PLAN_ID);
            String rawTitle = intent.getStringExtra(EXTRA_TITLE);
            String cleanTitle = rawTitle != null ? rawTitle.replaceFirst("^⏰\\s*", "").trim() : "Hatırlatma";
            String note = intent.getStringExtra(EXTRA_NOTE);
            String style = intent.getStringExtra(EXTRA_ALERT_STYLE);
            String tone = intent.getStringExtra(EXTRA_SOUND_TONE);

            long triggerMs = System.currentTimeMillis() + 15L * 60L * 1000L;
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(triggerMs);
            String hm = String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));

            Intent next = new Intent(context, PlanAlarmReceiver.class);
            next.putExtra(EXTRA_PLAN_ID, planId != null ? planId : ("snz_" + triggerMs));
            next.putExtra(EXTRA_SLOT_KEY, "snz_" + Math.abs((planId != null ? planId : "s").hashCode()));
            next.putExtra(EXTRA_TITLE, cleanTitle + " (Ertelendi)");
            next.putExtra(EXTRA_NOTE, note != null ? note : "");
            next.putExtra(EXTRA_TIME, hm);
            next.putExtra(EXTRA_ALERT_STYLE, style != null ? style : "sound_vibrate");
            next.putExtra(EXTRA_SOUND_TONE, tone != null ? tone : "chime");
            next.putExtra(EXTRA_REPEAT_DAYS, 0);
            next.putExtra(EXTRA_SEND_WATCH, true);
            next.putExtra(EXTRA_EPOCH, System.currentTimeMillis());

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(context, (int) (triggerMs % 100000), next, flags);
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am != null) scheduleExactClock(context, am, triggerMs, pi);
            try { Toast.makeText(context, "⏰ 15 dk ertelendi (" + hm + ")", Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
            return;
        }

        // Scheduled plan alarm fired!
        String planId = intent.getStringExtra(EXTRA_PLAN_ID);
        long alarmEpoch = intent.getLongExtra(EXTRA_EPOCH, 0L);
        long resetEpoch = getResetEpoch(context);
        if (resetEpoch > 0L && alarmEpoch < resetEpoch) return;

        if (planId != null && !planId.isEmpty()) {
            Set<String> cancelled = context.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE)
                    .getStringSet(KEY_CANCEL_IDS, null);
            if (cancelled != null && cancelled.contains(planId)) return;
        }

        String slotKey = intent.getStringExtra(EXTRA_SLOT_KEY);
        if (slotKey == null) slotKey = planId;
        String title = intent.getStringExtra(EXTRA_TITLE);
        String note = intent.getStringExtra(EXTRA_NOTE);
        String timeStr = intent.getStringExtra(EXTRA_TIME);
        String alertStyle = intent.getStringExtra(EXTRA_ALERT_STYLE);
        String soundTone = intent.getStringExtra(EXTRA_SOUND_TONE);
        int repeatDays = intent.getIntExtra(EXTRA_REPEAT_DAYS, 0);
        boolean sendToWatch = intent.getBooleanExtra(EXTRA_SEND_WATCH, true);

        // Hold receiver alive briefly while synthesized AudioTrack + direct BLE watch push complete cleanly!
        final PendingResult pr = goAsync();
        int notifId = nextUniqueNotifId();
        String cleanTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : "Plan Vakti";
        String cleanNote = note != null ? note.trim() : "";
        // Put exact plan title right in notification headline so even compact smartwatch screens show it instantly!
        String head = "⏰ " + cleanTitle;
        String timePart = (timeStr != null && !timeStr.isEmpty()) ? ("📅 " + timeStr) : "📅 Plan Vakti";
        String body = !cleanNote.isEmpty() ? (timePart + " · " + cleanNote) : (timePart + " · Hatırlatma vaktin geldi!");
        postOsNotification(
                context,
                head,
                body,
                notifId,
                alertStyle != null ? alertStyle : "sound_vibrate",
                soundTone != null ? soundTone : "chime",
                planId,
                false,
                sendToWatch
        );

        if (repeatDays > 0 && slotKey != null && timeStr != null && timeStr.contains(":")) {
            try {
                String[] hm = timeStr.split(":");
                int h = Integer.parseInt(hm[0].trim());
                int m = Integer.parseInt(hm[1].trim());
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.DAY_OF_YEAR, repeatDays);
                cal.set(Calendar.HOUR_OF_DAY, h);
                cal.set(Calendar.MINUTE, m);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);

                AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
                if (am != null) {
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
                    PendingIntent pi = PendingIntent.getBroadcast(context, Math.abs(slotKey.hashCode()), intent, flags);
                    scheduleExactClock(context, am, cal.getTimeInMillis(), pi);
                    saveSlotToRegistry(context, planId, slotKey, cleanTitle, cleanNote, timeStr, alertStyle, soundTone, repeatDays, sendToWatch, cal.getTimeInMillis(), alarmEpoch);
                }
            } catch (Exception ignored) {}
        }

        // Keep receiver alive so AudioTrack & optional direct BLE watch push finish cleanly even if screen is off
        final long keepAliveMs = (sendToWatch && WatchBridgeHelper.isDirectBleAlertReady(context)) ? 3800L : 2300L;
        new Thread(() -> {
            try { Thread.sleep(keepAliveMs); } catch (InterruptedException ignored) {}
            finally { try { pr.finish(); } catch (Exception ignored) {} }
        }, "Meleven-AlarmKeepAlive").start();
    }
}
