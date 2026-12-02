package com.kaori.browser.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SegmentPlannerTest {

    @Test
    public void splitsLargeRangeIntoContiguousSegments() {
        long total = 12L * 1024L * 1024L;
        SegmentPlanner.Plan plan = SegmentPlanner.plan(total, true, 6);

        assertEquals(6, plan.count());
        assertEquals(0L, plan.starts[0]);
        assertEquals(total - 1L, plan.ends[plan.count() - 1]);
        for (int i = 0; i < plan.count(); i++) {
            assertEquals(plan.starts[i], plan.positions[i]);
            if (i > 0) {
                assertEquals(plan.ends[i - 1] + 1L, plan.starts[i]);
            }
            assertTrue(plan.ends[i] >= plan.starts[i]);
        }
    }

    @Test
    public void keepsSmallFilesOnOneConnection() {
        SegmentPlanner.Plan plan = SegmentPlanner.plan(1024L * 1024L, true, 6);
        assertEquals(1, plan.count());
        assertEquals(0L, plan.starts[0]);
        assertEquals(1024L * 1024L - 1L, plan.ends[0]);
    }

    @Test
    public void honorsConnectionLimit() {
        SegmentPlanner.Plan plan = SegmentPlanner.plan(20L * 1024L * 1024L, true, 2);
        assertEquals(2, plan.count());
    }

    @Test
    public void fallsBackToSingleOpenEndedStream() {
        SegmentPlanner.Plan unknown = SegmentPlanner.plan(-1L, true, 6);
        assertEquals(1, unknown.count());
        assertEquals(-1L, unknown.ends[0]);

        SegmentPlanner.Plan noRanges = SegmentPlanner.plan(4096L, false, 6);
        assertEquals(1, noRanges.count());
        assertEquals(0L, noRanges.starts[0]);
        assertEquals(4095L, noRanges.ends[0]);
    }
}
