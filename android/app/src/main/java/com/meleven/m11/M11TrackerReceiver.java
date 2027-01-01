package com.meleven.m11;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Lightweight periodic background monitor for M11 AI Trackers:
 * - Only runs when the user has at least 1 active M11 tracker (sports team, YouTube channel, or topic).
 * - Checks every 30 minutes when online:
 *   * New YouTube videos -> instant phone + Bluetooth smartwatch notification
 *   * Newly announced team fixtures -> auto-schedules exact alarm + queues into Plans
 *   * Fresh news / series developments -> instant phone + smartwatch notification
 */
public class M11TrackerReceiver extends BroadcastReceiver {

    private static final int REQ_CODE = 77911;
    private static final long INTERVAL_MS = 30L * 60_000L; // 30 minutes

    public static void ensureScheduled(Context ctx) {
        if (ctx == null) return;
        if (M11TrackerStore.getTrackerCount(ctx) <= 0) {
            cancel(ctx);
            return;
        }
        scheduleNext(ctx);
    }

    public static void cancel(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(makePendingIntent(ctx));
        } catch (Exception ignored) {}
    }

    private static PendingIntent makePendingIntent(Context ctx) {
        Intent i = new Intent(ctx, M11TrackerReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, REQ_CODE, i, flags);
    }

    private static void scheduleNext(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long trig = System.currentTimeMillis() + INTERVAL_MS;
            PendingIntent pi = makePendingIntent(ctx);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trig, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, trig, pi);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        if (M11TrackerStore.getTrackerCount(context) <= 0) {
            cancel(context);
            return;
        }
        scheduleNext(context);

        final PendingResult pr = goAsync();
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            try {
                String resJson = M11AssistantEngine.syncAllTrackersInBackground(appCtx, true);
                MainActivity fg = MainActivity.getForegroundActivity();
                if (fg != null) {
                    fg.notifyM11TrackersSynced(resJson);
                }
            } catch (Exception ignored) {
            } finally {
                try { pr.finish(); } catch (Exception ignored) {}
            }
        }, "Meleven-M11BgTrack").start();
    }
}
