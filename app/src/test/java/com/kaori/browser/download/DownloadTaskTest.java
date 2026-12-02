package com.kaori.browser.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.json.JSONObject;
import org.junit.Test;

public class DownloadTaskTest {

    @Test
    public void roundTripKeepsSegmentsAndProgress() throws Exception {
        DownloadTask task = new DownloadTask(
                "https://example.com/file.zip",
                "file.zip",
                "application/zip",
                "TestAgent",
                "session=secret",
                "https://example.com/page");
        task.status = DownloadTask.Status.DOWNLOADING;
        task.totalBytes = 10_000L;
        task.rangesSupported = true;
        task.connections = 2;
        task.segmentStarts = new long[]{0L, 5_000L};
        task.segmentEnds = new long[]{4_999L, 9_999L};
        task.segmentPositions = new long[]{5_000L, 7_500L};
        task.recomputeDownloadedBytes();

        JSONObject json = task.toJson();
        assertFalse("cookies must never be persisted", json.has("cookie"));

        DownloadTask restored = DownloadTask.fromJson(json);
        assertEquals("file.zip", restored.fileName);
        assertEquals(DownloadTask.Status.DOWNLOADING, restored.status);
        assertEquals(10_000L, restored.totalBytes);
        assertEquals(2, restored.segmentStarts.length);
        assertEquals(7_500L, restored.recomputeDownloadedBytes());
        assertNull(restored.cookie);
    }

    @Test
    public void progressIsClampedAndUnknownTotalsStayAtZero() {
        DownloadTask task = new DownloadTask("https://example.com/a", "a.bin", "", "", "", "");
        task.downloadedBytes = 50L;
        task.totalBytes = 100L;
        assertEquals(50, task.progressPercent());
        task.downloadedBytes = 500L;
        assertEquals(100, task.progressPercent());
        task.totalBytes = -1L;
        assertEquals(0, task.progressPercent());
    }
}
