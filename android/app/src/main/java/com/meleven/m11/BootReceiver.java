package com.meleven.m11;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Ensures Watch 6 / Plan notification channels and periodic background email checks resume after reboot.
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
            PlanAlarmReceiver.ensureChannel(context);
            EmailSyncReceiver.ensureScheduled(context);
        } catch (Exception ignored) {}
    }
}
