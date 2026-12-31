package com.meleven.m11;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Lightweight background periodic email checker for Meleven Plan.
 * Checks connected Gmail / Outlook / IMAP accounts even when the app is minimized or closed,
 * caches all incoming emails, updates the 7-day notification vault, and fires Watch 6 alerts!
 */
public class EmailSyncReceiver extends BroadcastReceiver {

    private static final String PREFS = "meleven_email_bg_sync_v1";
    private static final String KEY_INTERVAL_MIN = "interval_min";
    private static final int DEFAULT_INTERVAL_MIN = 5;
    private static final int REQ_CODE = 77421;

    public static int getIntervalMinutes(Context ctx) {
        if (ctx == null) return DEFAULT_INTERVAL_MIN;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_INTERVAL_MIN, DEFAULT_INTERVAL_MIN);
    }

    public static void setIntervalMinutes(Context ctx, int mins) {
        if (ctx == null) return;
        int clamped = (mins <= 0) ? 0 : Math.max(2, Math.min(60, mins));
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_INTERVAL_MIN, clamped)
                .apply();
        if (clamped == 0) {
            cancel(ctx);
        } else {
            scheduleNext(ctx, clamped);
        }
    }

    public static void ensureScheduled(Context ctx) {
        if (ctx == null) return;
        int mins = getIntervalMinutes(ctx);
        if (mins <= 0 || StandaloneImapClient.getAccountCount(ctx) <= 0) {
            cancel(ctx);
            return;
        }
        scheduleNext(ctx, mins);
    }

    public static void cancel(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = makePendingIntent(ctx);
            am.cancel(pi);
        } catch (Exception ignored) {}
    }

    private static PendingIntent makePendingIntent(Context ctx) {
        Intent i = new Intent(ctx, EmailSyncReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, REQ_CODE, i, flags);
    }

    private static void scheduleNext(Context ctx, int mins) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long triggerAt = System.currentTimeMillis() + (mins * 60_000L);
            PendingIntent pi = makePendingIntent(ctx);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        int mins = getIntervalMinutes(context);
        if (mins <= 0 || StandaloneImapClient.getAccountCount(context) <= 0) {
            cancel(context);
            return;
        }
        // Schedule next check right away so loop continues reliably
        scheduleNext(context, mins);

        final PendingResult pending = goAsync();
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            try {
                String resJson = StandaloneImapClient.syncAllAccounts(appCtx, true, "inbox", 35);
                MainActivity fg = MainActivity.getForegroundActivity();
                if (fg != null) {
                    fg.notifyEmailsUpdated(resJson);
                }
            } catch (Exception ignored) {
            } finally {
                try { pending.finish(); } catch (Exception ignored) {}
            }
        }, "Meleven-BgMailSync").start();
    }
}
