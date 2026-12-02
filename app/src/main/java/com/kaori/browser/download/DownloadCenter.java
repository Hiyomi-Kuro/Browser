package com.kaori.browser.download;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.CookieManager;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide download coordinator.
 *
 * <p>Keeps the persistent task list, runs up to two downloads at once, and
 * exposes change notifications to the downloads screen and the foreground
 * notification service.</p>
 */
public final class DownloadCenter {

    public interface Listener {
        void onDownloadsChanged(List<DownloadTask> tasks);
    }

    private static final String TAG = "DownloadCenter";
    private static final int MAX_ACTIVE = 2;
    private static final long NOTIFY_DELAY_MS = 250L;
    private static final long PERSIST_INTERVAL_MS = 2000L;

    private static volatile DownloadCenter instance;

    private final Context context;
    private final DownloadStore store;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final Object lock = new Object();
    private final List<DownloadTask> tasks = new ArrayList<>();
    private final Deque<String> queue = new ArrayDeque<>();
    private final Map<String, DownloadEngine> active = new LinkedHashMap<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Runnable notifyRunnable = this::notifyNow;

    private boolean initialized;
    private long lastPersistAt;
    private long lastNotifyAt;

    private DownloadCenter(Context context) {
        this.context = context.getApplicationContext();
        this.store = new DownloadStore(this.context);
    }

    public static DownloadCenter get(Context context) {
        if (instance == null) {
            synchronized (DownloadCenter.class) {
                if (instance == null) {
                    instance = new DownloadCenter(context);
                }
            }
        }
        return instance;
    }

    public void init() {
        synchronized (lock) {
            if (initialized) {
                return;
            }
            initialized = true;
            List<DownloadTask> restored = store.load();
            for (DownloadTask task : restored) {
                if (task.status == DownloadTask.Status.DOWNLOADING
                        || task.status == DownloadTask.Status.QUEUED) {
                    task.status = DownloadTask.Status.PAUSED;
                    task.error = null;
                    task.speedBps = 0L;
                }
                task.recomputeDownloadedBytes();
                tasks.add(task);
            }
            if (!restored.isEmpty()) {
                store.saveAsync(snapshotLocked());
            }
            cleanupOrphanFilesLocked();
        }
    }

    private void cleanupOrphanFilesLocked() {
        File directory = DownloadEngine.tempFile(context, "probe").getParentFile();
        if (directory == null) {
            return;
        }
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".part"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            String name = file.getName();
            String id = name.substring(0, name.length() - ".part".length());
            DownloadTask task = findLocked(id);
            if (task == null
                    || task.status == DownloadTask.Status.COMPLETED
                    || task.status == DownloadTask.Status.CANCELED) {
                if (!file.delete()) {
                    Log.w(TAG, "Unable to delete orphaned partial file " + name);
                }
            }
        }
    }

    public String enqueue(DownloadRequest request) {
        init();
        DownloadTask task = new DownloadTask(
                request.url,
                DownloadNames.sanitize(request.fileName),
                request.mimeType,
                request.userAgent,
                request.cookie,
                request.referer);
        task.status = DownloadTask.Status.QUEUED;
        synchronized (lock) {
            tasks.add(0, task);
            queue.addLast(task.id);
        }
        persistNow();
        notifyNow();
        DownloadService.start(context);
        pump();
        return task.id;
    }

    public void resume(String id) {
        init();
        DownloadTask task;
        synchronized (lock) {
            task = findLocked(id);
            if (task == null || task.status == DownloadTask.Status.COMPLETED) {
                return;
            }
            refreshCookie(task);
            task.status = DownloadTask.Status.QUEUED;
            task.error = null;
            task.speedBps = 0L;
            if (!queue.contains(id)) {
                queue.addLast(id);
            }
        }
        persistNow();
        notifyNow();
        DownloadService.start(context);
        pump();
    }

    public void pause(String id) {
        DownloadEngine engine;
        boolean running;
        synchronized (lock) {
            DownloadTask task = findLocked(id);
            if (task == null) {
                return;
            }
            queue.remove(id);
            engine = active.get(id);
            running = engine != null;
            if (task.status == DownloadTask.Status.QUEUED
                    || task.status == DownloadTask.Status.DOWNLOADING) {
                task.status = DownloadTask.Status.PAUSED;
                task.speedBps = 0L;
            }
        }
        if (engine != null) {
            engine.pause();
        }
        persistNow();
        notifyNow();
        if (!running) {
            pump();
            stopIfIdle();
        }
    }

    public void cancel(String id) {
        DownloadEngine engine;
        boolean running;
        synchronized (lock) {
            DownloadTask task = findLocked(id);
            if (task == null) {
                return;
            }
            queue.remove(id);
            engine = active.get(id);
            running = engine != null;
            task.status = DownloadTask.Status.CANCELED;
            task.speedBps = 0L;
            task.updatedAt = System.currentTimeMillis();
        }
        if (engine != null) {
            engine.cancel();
        } else {
            deleteTemp(id);
        }
        persistNow();
        notifyNow();
        if (!running) {
            pump();
            stopIfIdle();
        }
    }

    public void remove(String id) {
        DownloadEngine engine;
        synchronized (lock) {
            DownloadTask task = findLocked(id);
            if (task == null) {
                return;
            }
            queue.remove(id);
            engine = active.remove(id);
            tasks.remove(task);
        }
        if (engine != null) {
            engine.cancel();
        }
        deleteTemp(id);
        persistNow();
        notifyNow();
        pump();
        stopIfIdle();
    }

    public int clearCompleted() {
        int removed = 0;
        synchronized (lock) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                DownloadTask task = tasks.get(i);
                if (active.containsKey(task.id)) {
                    continue;
                }
                if (task.status == DownloadTask.Status.COMPLETED
                        || task.status == DownloadTask.Status.CANCELED) {
                    tasks.remove(i);
                    queue.remove(task.id);
                    removed++;
                }
            }
        }
        if (removed > 0) {
            persistNow();
            notifyNow();
        }
        return removed;
    }

    public List<DownloadTask> snapshot() {
        synchronized (lock) {
            return snapshotLocked();
        }
    }

    public DownloadTask find(String id) {
        synchronized (lock) {
            DownloadTask task = findLocked(id);
            return task == null ? null : task.copy();
        }
    }

    public boolean hasActiveOrQueued() {
        synchronized (lock) {
            return !active.isEmpty() || !queue.isEmpty();
        }
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void pump() {
        synchronized (lock) {
            while (active.size() < MAX_ACTIVE && !queue.isEmpty()) {
                String id = queue.pollFirst();
                DownloadTask task = findLocked(id);
                if (task == null || task.status != DownloadTask.Status.QUEUED) {
                    continue;
                }
                task.status = DownloadTask.Status.DOWNLOADING;
                task.updatedAt = System.currentTimeMillis();
                EngineListener listener = new EngineListener(task, id);
                DownloadEngine engine = new DownloadEngine(context, task, listener);
                listener.attach(engine);
                active.put(id, engine);
                engine.start();
            }
        }
        notifyNow();
    }

    private void refreshCookie(DownloadTask task) {
        try {
            String cookie = CookieManager.getInstance().getCookie(task.url);
            if (cookie != null) {
                task.cookie = cookie;
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to refresh the download cookie", e);
        }
    }

    private List<DownloadTask> snapshotLocked() {
        List<DownloadTask> copy = new ArrayList<>(tasks.size());
        for (DownloadTask task : tasks) {
            copy.add(task.copy());
        }
        return copy;
    }

    private DownloadTask findLocked(String id) {
        for (DownloadTask task : tasks) {
            if (task.id.equals(id)) {
                return task;
            }
        }
        return null;
    }

    private void persistNow() {
        lastPersistAt = System.currentTimeMillis();
        store.saveAsync(snapshot());
    }

    private void persistThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastPersistAt < PERSIST_INTERVAL_MS) {
            return;
        }
        lastPersistAt = now;
        store.saveAsync(snapshot());
    }

    private void notifyNow() {
        lastNotifyAt = System.currentTimeMillis();
        main.removeCallbacks(notifyRunnable);
        main.post(() -> {
            List<DownloadTask> snapshot = snapshot();
            for (Listener listener : listeners) {
                try {
                    listener.onDownloadsChanged(snapshot);
                } catch (Exception e) {
                    Log.w(TAG, "Download listener failed", e);
                }
            }
        });
    }

    private void scheduleNotify() {
        long now = System.currentTimeMillis();
        if (now - lastNotifyAt >= NOTIFY_DELAY_MS) {
            notifyNow();
            return;
        }
        main.removeCallbacks(notifyRunnable);
        main.postDelayed(notifyRunnable, NOTIFY_DELAY_MS);
    }

    private void stopIfIdle() {
        boolean idle;
        synchronized (lock) {
            idle = active.isEmpty() && queue.isEmpty();
        }
        if (idle) {
            DownloadService.stop(context);
        }
    }

    private void deleteTemp(String id) {
        File temp = DownloadEngine.tempFile(context, id);
        if (temp.exists() && !temp.delete()) {
            Log.w(TAG, "Unable to delete partial download " + id);
        }
    }
    private final class EngineListener implements DownloadEngine.Listener {
        private final DownloadTask task;
        private final String id;
        private DownloadEngine engine;

        EngineListener(DownloadTask task, String id) {
            this.task = task;
            this.id = id;
        }

        void attach(DownloadEngine engine) {
            this.engine = engine;
        }

        private boolean isCurrentLocked() {
            return active.get(id) == engine;
        }

        @Override
        public void onProgress(DownloadTask ignored) {
            synchronized (lock) {
                if (!isCurrentLocked()) {
                    return;
                }
            }
            persistThrottled();
            scheduleNotify();
        }

        @Override
        public void onCompleted(DownloadTask ignored, String contentUri) {
            synchronized (lock) {
                if (!isCurrentLocked()) {
                    return;
                }
                active.remove(id);
                task.status = DownloadTask.Status.COMPLETED;
                task.contentUri = contentUri;
                task.error = null;
                task.speedBps = 0L;
                task.downloadedBytes = task.totalBytes > 0L ? task.totalBytes : task.downloadedBytes;
                task.updatedAt = System.currentTimeMillis();
            }
            DownloadNotifications.showCompleted(context, task.copy());
            persistNow();
            notifyNow();
            pump();
            stopIfIdle();
        }

        @Override
        public void onPaused(DownloadTask ignored) {
            synchronized (lock) {
                if (!isCurrentLocked()) {
                    return;
                }
                active.remove(id);
                if (task.status == DownloadTask.Status.DOWNLOADING) {
                    task.status = DownloadTask.Status.PAUSED;
                }
                task.speedBps = 0L;
                task.updatedAt = System.currentTimeMillis();
            }
            persistNow();
            notifyNow();
            pump();
            stopIfIdle();
        }

        @Override
        public void onCanceled(DownloadTask ignored) {
            synchronized (lock) {
                if (!isCurrentLocked()) {
                    return;
                }
                active.remove(id);
                if (task.status != DownloadTask.Status.COMPLETED) {
                    task.status = DownloadTask.Status.CANCELED;
                }
                task.speedBps = 0L;
                task.updatedAt = System.currentTimeMillis();
            }
            deleteTemp(id);
            persistNow();
            notifyNow();
            pump();
            stopIfIdle();
        }

        @Override
        public void onFailed(DownloadTask ignored, String message) {
            synchronized (lock) {
                if (!isCurrentLocked()) {
                    return;
                }
                active.remove(id);
                if (task.status == DownloadTask.Status.DOWNLOADING) {
                    task.status = DownloadTask.Status.FAILED;
                    task.error = message;
                }
                task.speedBps = 0L;
                task.updatedAt = System.currentTimeMillis();
            }
            persistNow();
            notifyNow();
            pump();
            stopIfIdle();
        }
    }
}
