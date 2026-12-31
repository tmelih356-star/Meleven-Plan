package com.meleven.m11;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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

import java.util.Calendar;
import java.util.Locale;

/**
 * Fires genuine Android OS heads-up & Samsung Galaxy Watch 6 / Wear OS bridged notifications!
 * - Uses real bundled res/raw WAV notification tones + channel vibration + CATEGORY_REMINDER/EMAIL
 *   + setLocalOnly(false) + Notification.WearableExtender so Galaxy Watch 6 ALWAYS wakes, vibrates,
 *   and displays interactive "+15 dk Ertele" & "Tamam" wrist actions!
 */
public class PlanAlarmReceiver extends BroadcastReceiver {

    // Legacy silent channel (deleted on upgrade so Watch 6 never sees a muted channel)
    private static final String CH_LEGACY_SILENT_HEADSUP = "meleven_plan_headsup_v11";

    // New v16 Watch-6-Ready Alerting Notification Channels
    public static final String CH_TONE_CHIME  = "meleven_plan_chime_v16";
    public static final String CH_TONE_PULSE  = "meleven_plan_pulse_v16";
    public static final String CH_TONE_URGENT = "meleven_plan_urgent_v16";
    public static final String CH_TONE_SOFT   = "meleven_plan_soft_v16";
    public static final String CH_VIB_ONLY    = "meleven_plan_vib_v16";
    public static final String CH_MAIL_WATCH  = "meleven_plan_mail_v16";
    public static final String CH_SILENT      = "meleven_plan_silent_v16";

    public static final String ACTION_WATCH_SNOOZE  = "com.meleven.plan.ACTION_WATCH_SNOOZE";
    public static final String ACTION_WATCH_DISMISS = "com.meleven.plan.ACTION_WATCH_DISMISS";

    public static final String EXTRA_PLAN_ID     = "plan_id";
    public static final String EXTRA_SLOT_KEY    = "slot_key";
    public static final String EXTRA_TITLE       = "plan_title";
    public static final String EXTRA_TIME        = "plan_time";
    public static final String EXTRA_ALERT_STYLE = "alert_style";
    public static final String EXTRA_SOUND_TONE  = "sound_tone";
    public static final String EXTRA_REPEAT_DAYS = "repeat_days"; // 0=none, 1=daily, 7=weekly
    public static final String EXTRA_EPOCH       = "plan_epoch";
    public static final String EXTRA_NOTIF_ID    = "notif_id";

    private static final String PREFS_CANCEL    = "meleven_cancelled_plans_v14";
    private static final String KEY_CANCEL_IDS  = "cancelled_ids";
    private static final String KEY_RESET_EPOCH = "reset_epoch_ms";

    private static final long[] VIB_NORMAL = new long[]{0, 260, 140, 260};
    private static final long[] VIB_URGENT = new long[]{0, 320, 120, 320, 120, 420};
    private static final long[] VIB_SOFT   = new long[]{0, 180, 120, 180};
    private static final long[] VIB_MAIL   = new long[]{0, 180, 100, 220};

    public static void markPlanCancelled(Context ctx, String planId) {
        if (ctx == null || planId == null || planId.isEmpty()) return;
        android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE);
        java.util.HashSet<String> set = new java.util.HashSet<>(sp.getStringSet(KEY_CANCEL_IDS, new java.util.HashSet<>()));
        set.add(planId);
        sp.edit().putStringSet(KEY_CANCEL_IDS, set).apply();
    }

    public static void markPlanActive(Context ctx, String planId) {
        if (ctx == null || planId == null || planId.isEmpty()) return;
        android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE);
        java.util.HashSet<String> set = new java.util.HashSet<>(sp.getStringSet(KEY_CANCEL_IDS, new java.util.HashSet<>()));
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
                    .putStringSet(KEY_CANCEL_IDS, new java.util.HashSet<>())
                    .apply();
        }
        return now;
    }

    public static long getResetEpoch(Context ctx) {
        if (ctx == null) return 0L;
        return ctx.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE).getLong(KEY_RESET_EPOCH, 0L);
    }

    private static Uri rawSoundUri(Context ctx, int rawResId) {
        return Uri.parse("android.resource://" + ctx.getPackageName() + "/" + rawResId);
    }

    private static void createAlertChannel(
            NotificationManager nm,
            String id,
            String name,
            String desc,
            Uri soundUri,
            long[] vibPattern
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel ch = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription(desc);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        ch.enableLights(true);
        ch.setLightColor(0xFFFF6A00);
        if (vibPattern != null) {
            ch.enableVibration(true);
            ch.setVibrationPattern(vibPattern);
        } else {
            ch.enableVibration(false);
        }
        if (soundUri != null) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            ch.setSound(soundUri, attrs);
        } else {
            ch.setSound(null, null);
        }
        nm.createNotificationChannel(ch);
    }

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            // Remove old silent channel so Samsung Watch 6 / One UI uses the new alerting channels
            try { nm.deleteNotificationChannel(CH_LEGACY_SILENT_HEADSUP); } catch (Exception ignored) {}

            createAlertChannel(nm, CH_TONE_CHIME,
                    "Plan Hatırlatıcı (Kristal · Saat Destekli)",
                    "Telefon ve Samsung Watch 6 plan hatırlatmaları (Kristal tonu)",
                    rawSoundUri(ctx, R.raw.tone_chime), VIB_NORMAL);

            createAlertChannel(nm, CH_TONE_PULSE,
                    "Plan Hatırlatıcı (Enerji · Saat Destekli)",
                    "Telefon ve Samsung Watch 6 plan hatırlatmaları (Enerji tonu)",
                    rawSoundUri(ctx, R.raw.tone_pulse), VIB_NORMAL);

            createAlertChannel(nm, CH_TONE_URGENT,
                    "Plan Hatırlatıcı (Acil · Saat Destekli)",
                    "Önemli telefon ve saat hatırlatmaları (Acil tonu)",
                    rawSoundUri(ctx, R.raw.tone_urgent), VIB_URGENT);

            createAlertChannel(nm, CH_TONE_SOFT,
                    "Plan Hatırlatıcı (Yumuşak · Saat Destekli)",
                    "Yumuşak sesli plan hatırlatmaları",
                    rawSoundUri(ctx, R.raw.tone_soft), VIB_SOFT);

            createAlertChannel(nm, CH_VIB_ONLY,
                    "Plan Hatırlatıcı (Yalnız Titreşim · Saat Destekli)",
                    "Sessiz ama titreşimli telefon ve saat bildirimleri",
                    null, VIB_NORMAL);

            createAlertChannel(nm, CH_MAIL_WATCH,
                    "E-Posta & Google Bildirimleri (Saat Destekli)",
                    "Bağlı Google hesabı ve çoklu e-posta bildirimleri (Samsung Watch 6 uyumlu)",
                    rawSoundUri(ctx, R.raw.tone_mail), VIB_MAIL);

            NotificationChannel cQ = new NotificationChannel(CH_SILENT, "Planlayıcı (Sessiz)", NotificationManager.IMPORTANCE_LOW);
            cQ.setDescription("Sessiz plan bildirimleri");
            cQ.setSound(null, null);
            cQ.enableVibration(false);
            nm.createNotificationChannel(cQ);
        }
    }

    private static String pickPlanChannelId(String style, String tone) {
        if ("silent".equals(style)) return CH_SILENT;
        if ("vibrate".equals(style)) return CH_VIB_ONLY;
        String t = tone != null ? tone.toLowerCase(Locale.ROOT) : "chime";
        if ("pulse".equals(t)) return CH_TONE_PULSE;
        if ("urgent".equals(t)) return CH_TONE_URGENT;
        if ("soft".equals(t)) return CH_TONE_SOFT;
        return CH_TONE_CHIME;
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
        ensureChannel(ctx);
        String style = alertStyle != null ? alertStyle : "sound_vibrate";
        String tone = (soundTone != null && !soundTone.isEmpty()) ? soundTone : "chime";

        // On pre-Oreo devices without channel sounds, fall back to synthesized audio + vibration
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            playCustomAlarmToneAndVibrate(ctx, style, tone);
        }

        if (Build.VERSION.SDK_INT >= 33) {
            if (ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                // Still play local alert if user hasn't granted POST_NOTIFICATIONS yet
                playCustomAlarmToneAndVibrate(ctx, style, tone);
                return;
            }
        }
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        String chId = isMailOrGoogle ? CH_MAIL_WATCH : pickPlanChannelId(style, tone);
        boolean watchEnabled = WatchBridgeHelper.isWatchBridgeEnabled(ctx);

        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (isMailOrGoogle) {
            openIntent.putExtra("open_tab", "mail");
        }
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentPi = PendingIntent.getActivity(ctx, notifId, openIntent, piFlags);

        Notification.Builder nb;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nb = new Notification.Builder(ctx, chId);
        } else {
            nb = new Notification.Builder(ctx);
            nb.setPriority("silent".equals(style) ? Notification.PRIORITY_LOW : Notification.PRIORITY_HIGH);
            if (!"silent".equals(style)) {
                nb.setDefaults(Notification.DEFAULT_ALL);
            }
        }

        String safeTitle = (title != null && !title.isEmpty()) ? title : "Meleven Plan";
        String safeBody = body != null ? body : "";

        nb.setSmallIcon(R.drawable.ic_stat_meleven)
          .setColor(LauncherIconManager.getAccentColorInt(ctx))
          .setContentTitle(safeTitle)
          .setContentText(safeBody)
          .setStyle(new Notification.BigTextStyle().bigText(safeBody).setBigContentTitle(safeTitle))
          .setTicker(safeBody.isEmpty() ? safeTitle : safeBody)
          .setAutoCancel(true)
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

        // Attach Samsung Galaxy Watch 6 / Wear OS WearableExtender + Interactive Wrist Actions!
        if (watchEnabled) {
            Notification.WearableExtender wear = new Notification.WearableExtender()
                    .setHintScreenTimeout(Notification.WearableExtender.SCREEN_TIMEOUT_LONG)
                    .setContentIntentAvailableOffline(true);

            if (!isMailOrGoogle) {
                String effectivePlanId = (planId != null && !planId.isEmpty()) ? planId : ("n_" + notifId);
                Intent snoozeIntent = new Intent(ctx, PlanAlarmReceiver.class);
                snoozeIntent.setAction(ACTION_WATCH_SNOOZE);
                snoozeIntent.putExtra(EXTRA_PLAN_ID, effectivePlanId);
                snoozeIntent.putExtra(EXTRA_TITLE, safeBody.isEmpty() ? safeTitle : safeBody);
                snoozeIntent.putExtra(EXTRA_NOTIF_ID, notifId);
                snoozeIntent.putExtra(EXTRA_ALERT_STYLE, style);
                snoozeIntent.putExtra(EXTRA_SOUND_TONE, tone);
                PendingIntent snoozePi = PendingIntent.getBroadcast(ctx, notifId + 30001, snoozeIntent, piFlags);

                Intent dismissIntent = new Intent(ctx, PlanAlarmReceiver.class);
                dismissIntent.setAction(ACTION_WATCH_DISMISS);
                dismissIntent.putExtra(EXTRA_NOTIF_ID, notifId);
                PendingIntent dismissPi = PendingIntent.getBroadcast(ctx, notifId + 60001, dismissIntent, piFlags);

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

        nm.notify(notifId, nb.build());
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
            triggerStrongVibration(ctx);
        }
        if (wantSound) {
            new Thread(() -> playSynthesizedOrSystemTone(ctx, tone)).start();
        }
    }

    private static void triggerStrongVibration(Context ctx) {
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
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createWaveform(VIB_NORMAL, -1), attrs);
                } else {
                    vib.vibrate(VIB_NORMAL, -1, attrs);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void playSynthesizedOrSystemTone(Context ctx, String tone) {
        if ("classic".equalsIgnoreCase(tone)) {
            try {
                Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                if (uri != null) {
                    Ringtone rt = RingtoneManager.getRingtone(ctx, uri);
                    if (rt != null) {
                        rt.play();
                        Thread.sleep(1800);
                        if (rt.isPlaying()) rt.stop();
                        return;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        int[][] seq;
        if ("pulse".equalsIgnoreCase(tone)) {
            seq = new int[][]{{659, 100, 25}, {880, 100, 25}, {1319, 180, 70}, {880, 100, 25}, {1319, 240, 30}};
        } else if ("urgent".equalsIgnoreCase(tone)) {
            seq = new int[][]{{960, 140, 30}, {720, 140, 40}, {960, 140, 30}, {1046, 220, 60}, {960, 140, 30}, {1046, 240, 30}};
        } else if ("soft".equalsIgnoreCase(tone)) {
            seq = new int[][]{{440, 200, 40}, {554, 200, 40}, {659, 340, 40}};
        } else {
            // chime / crystal / meleven
            seq = new int[][]{{587, 120, 20}, {784, 120, 20}, {1047, 240, 80}, {1175, 300, 30}};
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
                    env = Math.pow(Math.max(0.0, rem), 0.85);
                }
                double wave = Math.sin(2.0 * Math.PI * freq * t) + 0.22 * Math.sin(4.0 * Math.PI * freq * t);
                int val = (int) (wave * env * 18500);
                if (val > 32767) val = 32767;
                if (val < -32768) val = -32768;
                pcm[pos++] = (short) val;
            }
            pos = Math.min(pcm.length, pos + gapSamples);
        }

        AudioTrack track = null;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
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
            Thread.sleep(totalMs + 150L);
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
            boolean canExact = (Build.VERSION.SDK_INT < 31) || am.canScheduleExactAlarms();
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
        } catch (Exception ignored) {
        }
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

        // Handle Galaxy Watch 6 / Notification Action: Dismiss
        if (ACTION_WATCH_DISMISS.equals(action)) {
            int nid = intent.getIntExtra(EXTRA_NOTIF_ID, -1);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nid >= 0) nm.cancel(nid);
            return;
        }

        // Handle Galaxy Watch 6 / Notification Action: +15 min Snooze
        if (ACTION_WATCH_SNOOZE.equals(action)) {
            int nid = intent.getIntExtra(EXTRA_NOTIF_ID, -1);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nid >= 0) nm.cancel(nid);

            String planId = intent.getStringExtra(EXTRA_PLAN_ID);
            String title = intent.getStringExtra(EXTRA_TITLE);
            String style = intent.getStringExtra(EXTRA_ALERT_STYLE);
            String tone = intent.getStringExtra(EXTRA_SOUND_TONE);

            long triggerMs = System.currentTimeMillis() + 15L * 60L * 1000L;
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(triggerMs);
            String hm = String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));

            Intent next = new Intent(context, PlanAlarmReceiver.class);
            next.putExtra(EXTRA_PLAN_ID, planId != null ? planId : ("snz_" + triggerMs));
            next.putExtra(EXTRA_SLOT_KEY, "snz_" + Math.abs((planId != null ? planId : "s").hashCode()));
            next.putExtra(EXTRA_TITLE, (title != null ? title : "Hatırlatma") + " (Ertelendi)");
            next.putExtra(EXTRA_TIME, hm);
            next.putExtra(EXTRA_ALERT_STYLE, style != null ? style : "sound_vibrate");
            next.putExtra(EXTRA_SOUND_TONE, tone != null ? tone : "chime");
            next.putExtra(EXTRA_REPEAT_DAYS, 0);
            next.putExtra(EXTRA_EPOCH, System.currentTimeMillis());

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(context, (int) (triggerMs % 100000), next, flags);
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am != null) scheduleExactClock(context, am, triggerMs, pi);
            try { Toast.makeText(context, "⏰ 15 dk ertelendi (" + hm + ")", Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
            return;
        }

        // Regular scheduled plan alarm
        String planId = intent.getStringExtra(EXTRA_PLAN_ID);
        long alarmEpoch = intent.getLongExtra(EXTRA_EPOCH, 0L);
        long resetEpoch = getResetEpoch(context);
        if (resetEpoch > 0L && alarmEpoch < resetEpoch) {
            return;
        }
        if (planId != null && !planId.isEmpty()) {
            java.util.Set<String> cancelled = context.getSharedPreferences(PREFS_CANCEL, Context.MODE_PRIVATE)
                    .getStringSet(KEY_CANCEL_IDS, null);
            if (cancelled != null && cancelled.contains(planId)) {
                return;
            }
        }
        String slotKey = intent.getStringExtra(EXTRA_SLOT_KEY);
        if (slotKey == null) slotKey = planId;
        String title = intent.getStringExtra(EXTRA_TITLE);
        String timeStr = intent.getStringExtra(EXTRA_TIME);
        String alertStyle = intent.getStringExtra(EXTRA_ALERT_STYLE);
        String soundTone = intent.getStringExtra(EXTRA_SOUND_TONE);
        int repeatDays = intent.getIntExtra(EXTRA_REPEAT_DAYS, 0);

        int notifId = slotKey != null ? Math.abs(slotKey.hashCode()) % 100000 + 500 : (int) (System.currentTimeMillis() % 100000);
        String head = "📅 Plan Vakti" + (timeStr != null && !timeStr.isEmpty() ? " (" + timeStr + ")" : "");
        String body = (title != null && !title.isEmpty()) ? title : "Planlanan hatırlatman geldi!";
        postOsNotification(
                context,
                head,
                body,
                notifId,
                alertStyle != null ? alertStyle : "sound_vibrate",
                soundTone != null ? soundTone : "chime",
                planId,
                false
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
                }
            } catch (Exception ignored) {
            }
        }
    }
}
