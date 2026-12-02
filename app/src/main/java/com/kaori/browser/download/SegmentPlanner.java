package com.kaori.browser.download;

/**
 * Splits a byte range into contiguous HTTP Range segments.
 *
 * <p>Pure Java on purpose: the planner is unit tested without Android.</p>
 */
public final class SegmentPlanner {

    /** Chromium/Firefox style parallel ranges; six connections favour CDN throughput. */
    public static final int DEFAULT_MAX_CONNECTIONS = 6;

    /** Servers with small files rarely benefit from parallel connections. */
    public static final long MIN_SEGMENT_BYTES = 2L * 1024L * 1024L;

    private SegmentPlanner() {
    }

    public static Plan plan(long totalBytes, boolean rangesSupported, int maxConnections) {
        if (!rangesSupported || totalBytes <= 0L) {
            return new Plan(
                    new long[]{0L},
                    new long[]{totalBytes > 0L ? totalBytes - 1L : -1L},
                    new long[]{0L});
        }

        int connections = (int) Math.min(
                Math.max(1, maxConnections),
                Math.max(1L, totalBytes / MIN_SEGMENT_BYTES));
        connections = Math.max(1, connections);

        long base = totalBytes / connections;
        long remainder = totalBytes % connections;
        long[] starts = new long[connections];
        long[] ends = new long[connections];
        long[] positions = new long[connections];

        long offset = 0L;
        for (int i = 0; i < connections; i++) {
            long length = base + (i < remainder ? 1L : 0L);
            if (length <= 0L) {
                length = 1L;
            }
            starts[i] = offset;
            ends[i] = Math.min(totalBytes - 1L, offset + length - 1L);
            positions[i] = offset;
            offset = ends[i] + 1L;
        }
        return new Plan(starts, ends, positions);
    }

    public static final class Plan {
        public final long[] starts;
        public final long[] ends;
        public final long[] positions;

        Plan(long[] starts, long[] ends, long[] positions) {
            this.starts = starts;
            this.ends = ends;
            this.positions = positions;
        }

        public int count() {
            return starts.length;
        }
    }
}
