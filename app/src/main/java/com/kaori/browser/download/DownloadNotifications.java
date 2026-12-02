package com.kaori.browser.download;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.kaori.browser.R;
import com.kaori.browser.activity.DownloadsActivity;

import java.util.List;
import java.util.Locale;

/** Notification channels and builders for the embedded downloader. */
public final class DownloadNotifications {

    public static final String CHANNEL_PROGRESS = "browser_downloads_progress";
    public static final String CHANNEL_DONE = "browser_downloads_done";

    public static final int PROGRESS_ID = 42001;
    private static final int PERMISSION_REQUEST = 42002;

    private DownloadNotifications() {
    }

    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        NotificationChannel progress = new NotificationChannel(
                CHANNEL_PROGRESS,
                context.getString(R.string.download_channel_progress),
                NotificationManager.IMPORTANCE_LOW);
        progress.setDescription(context.getString(R.string.download_channel_progress_desc));
        progress.setShowBadge(false);
        progress.setSound(null, null);
        manager.createNotificationChannel(progress);

        NotificationChannel done = new NotificationChannel(
                CHANNEL_DONE,
                context.getString(R.string.download_channel_done),
                NotificationManager.IMPORTANCE_DEFAULT);
        done.setDescription(context.getString(R.string.download_channel_done_desc));
        manager.createNotificationChannel(done);
    }

    public static void requestPermissionIfNeeded(Activity activity) {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_REQUEST);
        }
    }

    public static Notification progress(Context context, List<DownloadTask> tasks) {
        DownloadTask current = null;
        int active = 0;
        for (DownloadTask task : tasks) {
            if (task.status == DownloadTask.Status.DOWNLOADING) {
                active++;
                if (current == null) {
                    current = task;
                }
            } else if (task.status == DownloadTask.Status.QUEUED) {
                active++;
            }
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_download)
                .setContentIntent(openDownloads(context, null))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setShowWhen(false);

        if (current == null) {
            builder.setContentTitle(context.getString(R.string.download_notification_waiting))
                    .setContentText(context.getString(R.string.download_notification_queued, active))
                    .setProgress(0, 0, true);
            return builder.build();
        }

        builder.setContentTitle(current.fileName);
        if (current.totalBytes > 0L) {
            int percent = current.progressPercent();
            builder.setProgress(100, percent, false)
                    .setContentText(context.getString(R.string.download_notification_progress,
                            percent, formatSpeed(current.speedBps),
                            formatBytes(current.downloadedBytes),
                            formatBytes(current.totalBytes)));
        } else {
            builder.setProgress(0, 0, true)
                    .setContentText(context.getString(R.string.download_notification_progress_unknown,
                            formatSpeed(current.speedBps),
                            formatBytes(current.downloadedBytes)));
        }
        if (active > 1) {
            builder.setSubText(context.getString(R.string.download_notification_more, active - 1));
        }
        return builder.build();
    }

    public static void showCompleted(Context context, DownloadTask task) {
        ensureChannels(context);
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (!manager.areNotificationsEnabled()) {
            return;
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(context.getString(R.string.download_notification_complete))
                .setContentText(task.fileName)
                .setContentIntent(openDownloads(context, task.id))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        try {
            manager.notify(42010 + Math.abs(task.id.hashCode() % 1000), builder.build());
        } catch (SecurityException ignored) {
            // Notification permission can be revoked at any time.
        }
    }

    private static PendingIntent openDownloads(Context context, String taskId) {
        Intent intent = new Intent(context, DownloadsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (taskId != null) {
            intent.putExtra(DownloadsActivity.EXTRA_OPEN_TASK_ID, taskId);
        }
        return PendingIntent.getActivity(context, taskId == null ? 0 : taskId.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0L) {
            return "—";
        }
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        while (value >= 1024D && unit < units.length - 1) {
            value /= 1024D;
            unit++;
        }
        return String.format(Locale.getDefault(), "%.1f %s", value, units[unit]);
    }

    public static String formatSpeed(long bytesPerSecond) {
        return formatBytes(Math.max(0L, bytesPerSecond)) + "/s";
    }
}
