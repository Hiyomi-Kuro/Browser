package com.kaori.browser.download;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * One persistent download item.
 *
 * <p>The transfer plan is stored with the task so a paused or interrupted
 * download can continue from the exact byte position of every segment.</p>
 */
public final class DownloadTask {

    public enum Status {
        QUEUED,
        DOWNLOADING,
        PAUSED,
        COMPLETED,
        FAILED,
        CANCELED
    }

    public final String id;
    public final long createdAt;

    public String url;
    public String fileName;
    public String mimeType;
    public String userAgent;
    public String cookie;
    public String referer;

    public Status status = Status.QUEUED;
    public String error;
    public String contentUri;

    public long totalBytes = -1L;
    public long downloadedBytes = 0L;
    public long speedBps = 0L;

    public boolean rangesSupported = false;
    public String etag;
    public String lastModified;
    public int connections = 1;

    public long[] segmentStarts = new long[0];
    public long[] segmentEnds = new long[0];
    public long[] segmentPositions = new long[0];

    public long updatedAt;

    public DownloadTask(String url, String fileName, String mimeType,
                        String userAgent, String cookie, String referer) {
        this.id = UUID.randomUUID().toString();
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = createdAt;
        this.url = url;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.userAgent = userAgent;
        this.cookie = cookie;
        this.referer = referer;
    }

    private DownloadTask(String id, long createdAt) {
        this.id = id;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public boolean isActive() {
        return status == Status.QUEUED || status == Status.DOWNLOADING;
    }

    public boolean isFinished() {
        return status == Status.COMPLETED || status == Status.CANCELED;
    }

    public int progressPercent() {
        if (status == Status.COMPLETED) {
            return 100;
        }
        if (totalBytes <= 0L) {
            return 0;
        }
        long done = Math.max(0L, Math.min(downloadedBytes, totalBytes));
        return (int) Math.min(100L, (done * 100L) / totalBytes);
    }

    /** Rebuilds the progress counter from the stored per-segment positions. */
    public long recomputeDownloadedBytes() {
        long sum = 0L;
        int count = Math.min(segmentStarts.length, segmentPositions.length);
        for (int i = 0; i < count; i++) {
            long start = segmentStarts[i];
            long position = segmentPositions[i];
            long end = i < segmentEnds.length ? segmentEnds[i] : -1L;
            if (end >= 0L && position > end + 1L) {
                position = end + 1L;
            }
            if (position > start) {
                sum += position - start;
            }
        }
        downloadedBytes = sum;
        return sum;
    }

    public DownloadTask copy() {
        DownloadTask copy = new DownloadTask(id, createdAt);
        copy.updatedAt = updatedAt;
        copy.url = url;
        copy.fileName = fileName;
        copy.mimeType = mimeType;
        copy.userAgent = userAgent;
        copy.cookie = cookie;
        copy.referer = referer;
        copy.status = status;
        copy.error = error;
        copy.contentUri = contentUri;
        copy.totalBytes = totalBytes;
        copy.downloadedBytes = downloadedBytes;
        copy.speedBps = speedBps;
        copy.rangesSupported = rangesSupported;
        copy.etag = etag;
        copy.lastModified = lastModified;
        copy.connections = connections;
        copy.segmentStarts = segmentStarts == null ? new long[0] : segmentStarts.clone();
        copy.segmentEnds = segmentEnds == null ? new long[0] : segmentEnds.clone();
        copy.segmentPositions = segmentPositions == null ? new long[0] : segmentPositions.clone();
        return copy;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("createdAt", createdAt);
            json.put("updatedAt", updatedAt);
            json.put("url", url);
            json.put("fileName", fileName);
            json.put("mimeType", mimeType == null ? "" : mimeType);
            json.put("userAgent", userAgent == null ? "" : userAgent);
            json.put("referer", referer == null ? "" : referer);
            json.put("status", status.name());
            json.put("error", error == null ? "" : error);
            json.put("contentUri", contentUri == null ? "" : contentUri);
            json.put("totalBytes", totalBytes);
            json.put("downloadedBytes", downloadedBytes);
            json.put("rangesSupported", rangesSupported);
            json.put("etag", etag == null ? "" : etag);
            json.put("lastModified", lastModified == null ? "" : lastModified);
            json.put("connections", connections);
            json.put("segmentStarts", toArray(segmentStarts));
            json.put("segmentEnds", toArray(segmentEnds));
            json.put("segmentPositions", toArray(segmentPositions));
        } catch (JSONException e) {
            throw new IllegalStateException("Unable to encode download task", e);
        }
        return json;
    }

    public static DownloadTask fromJson(JSONObject json) {
        DownloadTask task = new DownloadTask(
                json.optString("id", UUID.randomUUID().toString()),
                json.optLong("createdAt", System.currentTimeMillis()));
        task.updatedAt = json.optLong("updatedAt", task.createdAt);
        task.url = json.optString("url", "");
        task.fileName = json.optString("fileName", "download.bin");
        task.mimeType = json.optString("mimeType", "");
        task.userAgent = json.optString("userAgent", "");
        task.referer = json.optString("referer", "");
        task.status = parseStatus(json.optString("status", Status.QUEUED.name()));
        task.error = emptyToNull(json.optString("error", ""));
        task.contentUri = emptyToNull(json.optString("contentUri", ""));
        task.totalBytes = json.optLong("totalBytes", -1L);
        task.downloadedBytes = json.optLong("downloadedBytes", 0L);
        task.rangesSupported = json.optBoolean("rangesSupported", false);
        task.etag = emptyToNull(json.optString("etag", ""));
        task.lastModified = emptyToNull(json.optString("lastModified", ""));
        task.connections = Math.max(1, json.optInt("connections", 1));
        task.segmentStarts = fromArray(json.optJSONArray("segmentStarts"));
        task.segmentEnds = fromArray(json.optJSONArray("segmentEnds"));
        task.segmentPositions = fromArray(json.optJSONArray("segmentPositions"));
        return task;
    }

    private static JSONArray toArray(long[] values) {
        JSONArray array = new JSONArray();
        if (values != null) {
            for (long value : values) {
                array.put(value);
            }
        }
        return array;
    }

    private static long[] fromArray(JSONArray array) {
        if (array == null || array.length() == 0) {
            return new long[0];
        }
        long[] values = new long[array.length()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.optLong(i, -1L);
        }
        return values;
    }

    private static Status parseStatus(String name) {
        try {
            return Status.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Status.PAUSED;
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
