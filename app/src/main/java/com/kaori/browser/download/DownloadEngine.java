package com.kaori.browser.download;

import android.content.Context;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.net.ssl.SSLException;

/**
 * Segmented HTTP downloader.
 *
 * <p>Strategy mirrors widely used open-source downloaders (Aria2/ADM style):
 * probe with a one-byte Range request, split the resource into contiguous
 * ranges, transfer them over parallel connections, and persist each segment
 * position so pause/resume does not restart the whole file.</p>
 */
public final class DownloadEngine {

    private static final String TAG = "DownloadEngine";
    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int MAX_RETRIES_PER_SEGMENT = 3;

    public interface Listener {
        void onProgress(DownloadTask task);

        void onCompleted(DownloadTask task, String contentUri);

        void onPaused(DownloadTask task);

        void onCanceled(DownloadTask task);

        void onFailed(DownloadTask task, String message);
    }

    private final Context context;
    private final DownloadTask task;
    private final Listener listener;

    private final AtomicBoolean paused = new AtomicBoolean(false);
    private final AtomicBoolean canceled = new AtomicBoolean(false);
    private final AtomicBoolean aborted = new AtomicBoolean(false);
    private final AtomicLong downloaded = new AtomicLong(0L);

    private final Object connectionsLock = new Object();
    private final Set<HttpURLConnection> connections = new LinkedHashSet<>();

    private volatile long lastTickAt;
    private volatile long lastTickBytes;
    private volatile long speedBps;

    private File tempFile;
    private RandomAccessFile randomAccessFile;
    private FileChannel channel;

    public DownloadEngine(Context context, DownloadTask task, Listener listener) {
        this.context = context.getApplicationContext();
        this.task = task;
        this.listener = listener;
    }

    public void start() {
        Thread thread = new Thread(this::run, "download-" + task.id);
        thread.start();
    }

    public void pause() {
        paused.set(true);
        disconnectAll();
    }

    public void cancel() {
        canceled.set(true);
        paused.set(true);
        disconnectAll();
    }

    public boolean isPaused() {
        return paused.get();
    }

    public boolean isCanceled() {
        return canceled.get();
    }

    private void run() {
        String failure = null;
        try {
            perform();
        } catch (Throwable t) {
            failure = friendlyMessage(t);
            Log.w(TAG, "Download failed: " + task.fileName, t);
        } finally {
            closeIo();
        }

        if (canceled.get()) {
            task.speedBps = 0L;
            listener.onCanceled(task);
        } else if (paused.get()) {
            task.speedBps = 0L;
            listener.onPaused(task);
        } else if (failure != null) {
            task.speedBps = 0L;
            listener.onFailed(task, failure);
        }
    }

    private void perform() throws Exception {
        tempFile = new File(pendingDirectory(), task.id + ".part");

        String originalHost = hostOf(task.url);
        Probe probe = probe(task.url);
        if (isStopped()) {
            return;
        }

        boolean ranges = probe.ranges && probe.totalBytes > 0L;
        boolean validatorsChanged = task.etag != null && probe.etag != null
                && !task.etag.equals(probe.etag);
        boolean restart = task.segmentStarts.length == 0
                || task.segmentPositions.length != task.segmentStarts.length
                || task.segmentEnds.length != task.segmentStarts.length
                || task.totalBytes != probe.totalBytes
                || task.rangesSupported != ranges
                || validatorsChanged
                || !tempFile.exists();

        task.url = probe.finalUrl;
        if (!hostMatches(originalHost, hostOf(probe.finalUrl))) {
            task.cookie = "";
        }

        task.totalBytes = probe.totalBytes;
        task.rangesSupported = ranges;
        task.etag = probe.etag;
        task.lastModified = probe.lastModified;
        if ((task.mimeType == null || task.mimeType.isEmpty()) && probe.contentType != null) {
            task.mimeType = cleanMime(probe.contentType);
        }

        if (restart || !ranges) {
            SegmentPlanner.Plan plan = SegmentPlanner.plan(
                    probe.totalBytes,
                    ranges,
                    SegmentPlanner.DEFAULT_MAX_CONNECTIONS);
            task.segmentStarts = plan.starts;
            task.segmentEnds = plan.ends;
            task.segmentPositions = plan.positions;
            task.downloadedBytes = 0L;
            downloaded.set(0L);
            if (tempFile.exists() && !tempFile.delete()) {
                throw new IOException("Unable to reset the partial file");
            }
        } else {
            downloaded.set(task.recomputeDownloadedBytes());
        }

        task.connections = task.segmentStarts.length;
        lastTickAt = SystemClock.elapsedRealtime();
        lastTickBytes = downloaded.get();
        task.downloadedBytes = lastTickBytes;

        randomAccessFile = new RandomAccessFile(tempFile, "rw");
        channel = randomAccessFile.getChannel();
        if (task.totalBytes > 0L) {
            randomAccessFile.setLength(task.totalBytes);
        }

        if (task.segmentStarts.length <= 1 && !task.rangesSupported) {
            downloadSingleStream();
        } else {
            downloadSegments();
        }
        if (isStopped()) {
            return;
        }

        for (int i = 0; i < task.segmentStarts.length; i++) {
            if (task.segmentEnds[i] >= 0L
                    && task.segmentPositions[i] <= task.segmentEnds[i]) {
                throw new IOException("The file is incomplete");
            }
        }

        if (task.totalBytes > 0L && tempFile.length() < task.totalBytes) {
            throw new IOException("The file is incomplete");
        }
        task.downloadedBytes = downloaded.get();
        if (task.totalBytes <= 0L) {
            task.totalBytes = task.downloadedBytes;
        }

        String uri = DownloadPublisher.publish(context, task, tempFile);
        task.contentUri = uri;
        listener.onCompleted(task, uri);
    }

    private void downloadSingleStream() throws Exception {
        int attempts = 0;
        while (!isStopped()) {
            long position = 0L;
            task.segmentPositions[0] = 0L;
            downloaded.set(0L);
            HttpURLConnection connection = null;
            try {
                connection = openConnection(task.url, null, null, 0L);
                int code = connection.getResponseCode();
                if (code != 200 && code != 206) {
                    throw new IOException("HTTP " + code);
                }
                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        if (isStopped()) {
                            return;
                        }
                        if (read == 0) {
                            continue;
                        }
                        writeFully(buffer, read, position);
                        position += read;
                        task.segmentPositions[0] = position;
                        downloaded.addAndGet(read);
                        maybeNotifyProgress();
                    }
                }
                task.segmentPositions[0] = position;
                task.downloadedBytes = downloaded.get();
                if (task.totalBytes <= 0L) {
                    task.totalBytes = position;
                }
                return;
            } catch (IOException e) {
                if (isStopped()) {
                    return;
                }
                attempts++;
                if (attempts > MAX_RETRIES_PER_SEGMENT) {
                    throw e;
                }
                sleepQuietly(800L * attempts);
            } finally {
                unregister(connection);
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
    }

    private void downloadSegments() throws Exception {
        int count = task.segmentStarts.length;
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, count), runnable -> {
            Thread thread = new Thread(runnable, "download-segment");
            thread.setDaemon(true);
            return thread;
        });
        List<Future<Void>> futures = new ArrayList<>(count);
        try {
            for (int i = 0; i < count; i++) {
                final int index = i;
                futures.add(pool.submit((Callable<Void>) () -> {
                    downloadSegment(index);
                    return null;
                }));
            }
            for (Future<Void> future : futures) {
                future.get();
            }
        } catch (Exception e) {
            pool.shutdownNow();
            aborted.set(true);
            disconnectAll();
            if (e.getCause() instanceof Exception) {
                throw (Exception) e.getCause();
            }
            throw e;
        } finally {
            pool.shutdownNow();
        }
    }

    private void downloadSegment(int index) throws Exception {
        int attempts = 0;
        while (!isStopped()) {
            long start = task.segmentPositions[index];
            long end = task.segmentEnds[index];
            if (end >= 0L && start > end) {
                return;
            }
            HttpURLConnection connection = null;
            try {
                connection = openConnection(task.url, start, end, start);
                int code = connection.getResponseCode();
                if (code == 416 && end >= 0L && start > end) {
                    return;
                }
                if (code == 206) {
                    long serverStart = parseContentRangeStart(
                            connection.getHeaderField("Content-Range"));
                    if (serverStart >= 0L && serverStart != start) {
                        throw new IOException("Server returned an unexpected range");
                    }
                } else if (code == 200) {
                    if (task.segmentStarts.length > 1 || start != 0L) {
                        throw new IOException("Server stopped honoring range requests");
                    }
                } else {
                    throw new IOException("HTTP " + code);
                }

                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        if (isStopped()) {
                            return;
                        }
                        if (read == 0) {
                            continue;
                        }
                        if (end >= 0L) {
                            long remaining = end - start + 1L;
                            if (remaining <= 0L) {
                                break;
                            }
                            if (read > remaining) {
                                read = (int) remaining;
                            }
                        }
                        writeFully(buffer, read, start);
                        start += read;
                        task.segmentPositions[index] = start;
                        downloaded.addAndGet(read);
                        maybeNotifyProgress();
                        if (end >= 0L && start > end) {
                            break;
                        }
                    }
                }
                if (end < 0L) {
                    task.segmentPositions[index] = start;
                    return;
                }
                if (start > end) {
                    return;
                }
                throw new IOException("Connection closed before the segment completed");
            } catch (IOException e) {
                if (isStopped()) {
                    return;
                }
                attempts++;
                if (attempts > MAX_RETRIES_PER_SEGMENT) {
                    throw e;
                }
                sleepQuietly(800L * attempts);
            } finally {
                unregister(connection);
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
    }

    private Probe probe(String url) throws IOException {
        HttpURLConnection connection = openConnection(url, 0L, 0L, -1L);
        try {
            int code = connection.getResponseCode();
            Probe probe = new Probe();
            probe.finalUrl = connection.getURL().toString();
            probe.etag = emptyToNull(connection.getHeaderField("ETag"));
            probe.lastModified = emptyToNull(connection.getHeaderField("Last-Modified"));
            probe.contentType = connection.getContentType();
            if (code == 206) {
                probe.ranges = true;
                probe.totalBytes = parseContentRangeTotal(
                        connection.getHeaderField("Content-Range"));
                if (probe.totalBytes <= 0L) {
                    probe.ranges = false;
                    probe.totalBytes = -1L;
                }
            } else if (code == 200) {
                probe.ranges = false;
                probe.totalBytes = connection.getContentLengthLong();
            } else if (code == 416) {
                probe.ranges = true;
                probe.totalBytes = parseUnsatisfiedTotal(
                        connection.getHeaderField("Content-Range"));
            } else {
                throw new IOException("HTTP " + code);
            }
            return probe;
        } finally {
            unregister(connection);
            connection.disconnect();
        }
    }

    private HttpURLConnection openConnection(String url, Long rangeStart, Long rangeEnd,
                                            long ifRangePosition) throws IOException {
        String current = url;
        String cookieHost = hostOf(url);
        for (int redirects = 0; redirects < 6; redirects++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            connection.setRequestProperty("User-Agent",
                    task.userAgent == null || task.userAgent.isEmpty()
                            ? "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36"
                            : task.userAgent);
            if (task.cookie != null && !task.cookie.isEmpty()
                    && hostMatches(cookieHost, hostOf(current))) {
                connection.setRequestProperty("Cookie", task.cookie);
            }
            if (task.referer != null && !task.referer.isEmpty()) {
                String referer = task.referer;
                if (!hostMatches(hostOf(referer), hostOf(current))) {
                    referer = originOf(referer);
                }
                if (!referer.isEmpty()) {
                    connection.setRequestProperty("Referer", referer);
                }
            }
            if (rangeStart != null) {
                String range = "bytes=" + rangeStart + "-"
                        + (rangeEnd == null || rangeEnd < 0L ? "" : String.valueOf(rangeEnd));
                connection.setRequestProperty("Range", range);
            }
            if (ifRangePosition > 0L) {
                String validator = task.etag != null ? task.etag : task.lastModified;
                if (validator != null && !validator.isEmpty()) {
                    connection.setRequestProperty("If-Range", validator);
                }
            }

            register(connection);
            try {
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    unregister(connection);
                    connection.disconnect();
                    if (location == null || location.isEmpty()) {
                        throw new IOException("Redirect without a location");
                    }
                    current = new URL(new URL(current), location).toString();
                    continue;
                }
                return connection;
            } catch (IOException e) {
                unregister(connection);
                connection.disconnect();
                throw e;
            }
        }
        throw new IOException("Too many redirects");
    }

    private void writeFully(byte[] data, int length, long position) throws IOException {
        int offset = 0;
        while (offset < length) {
            int written = channel.write(ByteBuffer.wrap(data, offset, length - offset), position + offset);
            if (written <= 0) {
                throw new IOException("Unable to write the downloaded data");
            }
            offset += written;
        }
    }

    private void maybeNotifyProgress() {
        long now = SystemClock.elapsedRealtime();
        long elapsed = now - lastTickAt;
        if (elapsed < 400L) {
            return;
        }
        long bytes = downloaded.get();
        speedBps = elapsed > 0L ? Math.max(0L, (bytes - lastTickBytes) * 1000L / elapsed) : 0L;
        lastTickAt = now;
        lastTickBytes = bytes;
        task.downloadedBytes = bytes;
        task.speedBps = speedBps;
        listener.onProgress(task);
    }

    private void register(HttpURLConnection connection) {
        synchronized (connectionsLock) {
            connections.add(connection);
        }
    }

    private void unregister(HttpURLConnection connection) {
        if (connection == null) {
            return;
        }
        synchronized (connectionsLock) {
            connections.remove(connection);
        }
    }

    private void disconnectAll() {
        List<HttpURLConnection> copy;
        synchronized (connectionsLock) {
            copy = new ArrayList<>(connections);
            connections.clear();
        }
        for (HttpURLConnection connection : copy) {
            try {
                connection.disconnect();
            } catch (Exception ignored) {
                // Best effort.
            }
        }
    }

    private boolean isStopped() {
        return paused.get() || canceled.get() || aborted.get();
    }

    private void closeIo() {
        try {
            if (channel != null) {
                channel.close();
            }
        } catch (Exception ignored) {
            // Best effort.
        }
        try {
            if (randomAccessFile != null) {
                randomAccessFile.close();
            }
        } catch (Exception ignored) {
            // Best effort.
        }
        channel = null;
        randomAccessFile = null;
    }

    public static File tempFile(Context context, String id) {
        File base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (base == null) {
            base = context.getFilesDir();
        }
        return new File(new File(base, ".pending"), id + ".part");
    }

    private File pendingDirectory() {
        File base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (base == null) {
            base = context.getFilesDir();
        }
        File directory = new File(base, ".pending");
        if (!directory.exists() && !directory.mkdirs()) {
            Log.w(TAG, "Unable to create the pending directory");
        }
        return directory;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String friendlyMessage(Throwable throwable) {
        if (throwable instanceof UnknownHostException) {
            return "Cannot resolve the download host";
        }
        if (throwable instanceof SocketTimeoutException) {
            return "The connection timed out";
        }
        if (throwable instanceof SSLException) {
            return "The secure connection failed";
        }
        String message = throwable.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = throwable.getClass().getSimpleName();
        }
        return message;
    }

    private static long parseContentRangeStart(String header) {
        if (header == null) {
            return -1L;
        }
        try {
            int space = header.indexOf(' ');
            int dash = header.indexOf('-');
            if (space < 0 || dash <= space) {
                return -1L;
            }
            return Long.parseLong(header.substring(space + 1, dash).trim());
        } catch (Exception e) {
            return -1L;
        }
    }

    private static long parseContentRangeTotal(String header) {
        if (header == null) {
            return -1L;
        }
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash == header.length() - 1) {
            return -1L;
        }
        try {
            return Long.parseLong(header.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static long parseUnsatisfiedTotal(String header) {
        if (header == null) {
            return -1L;
        }
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash == header.length() - 1) {
            return -1L;
        }
        try {
            return Long.parseLong(header.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static String originOf(String url) {
        try {
            URL parsed = new URL(url);
            String host = parsed.getHost();
            if (host == null || host.isEmpty()) {
                return "";
            }
            int port = parsed.getPort();
            return parsed.getProtocol() + "://" + host + (port > 0 ? ":" + port : "") + "/";
        } catch (Exception e) {
            return "";
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean hostMatches(String cookieHost, String requestHost) {
        if (cookieHost == null || cookieHost.isEmpty()
                || requestHost == null || requestHost.isEmpty()) {
            return false;
        }
        return requestHost.equalsIgnoreCase(cookieHost)
                || requestHost.toLowerCase(Locale.US)
                .endsWith("." + cookieHost.toLowerCase(Locale.US));
    }

    private static String cleanMime(String mime) {
        if (mime == null) {
            return "";
        }
        int semicolon = mime.indexOf(';');
        return (semicolon >= 0 ? mime.substring(0, semicolon) : mime).trim().toLowerCase(Locale.US);
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static final class Probe {
        String finalUrl;
        long totalBytes = -1L;
        boolean ranges;
        String etag;
        String lastModified;
        String contentType;
    }
}
