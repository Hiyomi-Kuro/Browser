package com.kaori.browser.download;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import java.util.List;

/**
 * Foreground service that keeps parallel download connections alive while the
 * browser is in the background, and mirrors aggregate progress in the shade.
 */
public final class DownloadService extends Service {

    private static final String TAG = "DownloadService";

    private DownloadCenter.Listener listener;
    private PowerManager.WakeLock wakeLock;

    public static void start(Context context) {
        Intent intent = new Intent(context, DownloadService.class);
        try {
            ContextCompat.startForegroundService(context, intent);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to start the download service", e);
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, DownloadService.class));
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to stop the download service", e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        DownloadNotifications.ensureChannels(this);
        DownloadCenter center = DownloadCenter.get(this);
        center.init();
        listener = this::updateNotification;
        center.addListener(listener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        DownloadCenter center = DownloadCenter.get(this);
        center.init();
        List<DownloadTask> tasks = center.snapshot();
        startForegroundCompat(tasks);
        if (!hasWork(tasks)) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void updateNotification(List<DownloadTask> tasks) {
        if (!hasWork(tasks)) {
            releaseWakeLock();
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        startForegroundCompat(tasks);
    }

    private void startForegroundCompat(List<DownloadTask> tasks) {
        Notification notification = DownloadNotifications.progress(this, tasks);
        try {
            ServiceCompat.startForeground(this, DownloadNotifications.PROGRESS_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            acquireWakeLock();
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to enter the foreground state", e);
            stopSelf();
        }
    }

    private void acquireWakeLock() {
        if (wakeLock == null) {
            PowerManager manager = (PowerManager) getSystemService(POWER_SERVICE);
            if (manager == null) {
                return;
            }
            wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Browser:downloads");
            wakeLock.setReferenceCounted(false);
        }
        if (!wakeLock.isHeld()) {
            wakeLock.acquire(6L * 60L * 60L * 1000L);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
    }

    private static boolean hasWork(List<DownloadTask> tasks) {
        for (DownloadTask task : tasks) {
            if (task.status == DownloadTask.Status.DOWNLOADING
                    || task.status == DownloadTask.Status.QUEUED) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        if (listener != null) {
            DownloadCenter.get(this).removeListener(listener);
            listener = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
