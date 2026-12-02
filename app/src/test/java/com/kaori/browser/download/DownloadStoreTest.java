package com.kaori.browser.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

public class DownloadStoreTest {

    @Test
    public void stateRoundTripKeepsTaskAndDropsCookies() {
        DownloadTask task = new DownloadTask(
                "https://example.com/big.iso",
                "big.iso",
                "application/octet-stream",
                "Agent",
                "private=1",
                "https://example.com/");
        task.status = DownloadTask.Status.PAUSED;
        task.totalBytes = 9_000L;
        task.downloadedBytes = 4_000L;
        task.rangesSupported = true;
        task.segmentStarts = new long[]{0L, 4_500L};
        task.segmentEnds = new long[]{4_499L, 8_999L};
        task.segmentPositions = new long[]{4_000L, 4_500L};

        String payload = DownloadStore.encode(Collections.singletonList(task));
        assertFalse(payload.contains("private=1"));

        List<DownloadTask> restored = DownloadStore.decode(payload);
        assertEquals(1, restored.size());
        assertEquals("big.iso", restored.get(0).fileName);
        assertEquals(DownloadTask.Status.PAUSED, restored.get(0).status);
        assertEquals(9_000L, restored.get(0).totalBytes);
        assertEquals(4_000L, restored.get(0).recomputeDownloadedBytes());
    }
}
