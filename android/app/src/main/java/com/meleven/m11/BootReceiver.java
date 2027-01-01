package com.meleven.m11;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Ensures Watch 6 / Plan notification channels, saved offline exact alarms,
 * and background email checks resume automatically after phone reboot or app update.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String act = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(act) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(act)) {
            return;
        }
        try {
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(act)) {
                OtaUpdateManager.clearCachedUpdateApks(context);
            }
            PlanAlarmReceiver.ensureChannel(context);
            PlanAlarmReceiver.rescheduleAllSavedAlarms(context);
            EmailSyncReceiver.ensureScheduled(context);
            M11TrackerReceiver.ensureScheduled(context);
        } catch (Exception ignored) {}
    }
}
