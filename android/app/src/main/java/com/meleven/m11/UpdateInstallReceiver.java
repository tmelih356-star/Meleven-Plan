package com.meleven.m11;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/**
 * Receives Android PackageInstaller session commit callbacks for automatic self-updates:
 * - STATUS_PENDING_USER_ACTION: immediately opens Android's native 1-tap "Güncelle" dialog
 *   (only needed on the very first self-update or older Android < 12 before silent ownership is active).
 * - STATUS_SUCCESS: cleans up cached APK and notifies the user that the update installed automatically!
 * - STATUS_FAILURE_*: reports clear status back to MainActivity so user can retry cleanly.
 */
public class UpdateInstallReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT = "com.meleven.plan.ACTION_INSTALL_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    MainActivity fg = MainActivity.getForegroundActivity();
                    if (fg != null) {
                        fg.startActivity(confirm);
                    } else {
                        context.startActivity(confirm);
                    }
                    MainActivity.notifyInstallUiProgress(99, "⚙️ Kurulum ekranı açıldı — 'Güncelle'ye dokun!");
                } catch (Exception e) {
                    MainActivity.notifyInstallUiState("apk_needed", "Kurulum ekranı açılamadı — Yükle butonuna dokun.");
                }
            }
            return;
        }

        if (status == PackageInstaller.STATUS_SUCCESS) {
            OtaUpdateManager.clearCachedUpdateApks(context);
            try {
                Toast.makeText(context, "✅ Meleven Plan otomatik güncellendi!", Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {}
            MainActivity.notifyInstallUiState("uptodate", "✅ Güncelleme otomatik kuruldu!");
            return;
        }

        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            MainActivity.notifyInstallUiState("apk_needed", "Kurulum iptal edildi — kurmak için 'Yükle'ye dokun.");
            return;
        }

        String err = "Kurulum tamamlanamadı" + (msg != null && !msg.isEmpty() ? (": " + msg) : "");
        try {
            Toast.makeText(context, "⚠️ " + err, Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {}
        MainActivity.notifyInstallUiState("apk_needed", "⚠️ " + err);
    }
}
