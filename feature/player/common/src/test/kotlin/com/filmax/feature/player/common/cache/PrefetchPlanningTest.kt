package com.filmax.feature.player.common.cache

import com.filmax.core.domain.tuning.PerformanceTuning
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PrefetchPlanningTest {
    private val gb = 1024L * 1024 * 1024
    private val ends = longArrayOf(10, 20, 30, 40)

    @Test
    fun `limit leaves the reserve free and counts the existing cache as usable`() {
        assertEquals(4 * gb, videoCacheLimitBytes(usableBytes = 3 * gb, existingCacheBytes = 2 * gb))
        assertEquals(0L, videoCacheLimitBytes(usableBytes = gb / 2, existingCacheBytes = 0L))
    }

    @Test
    fun `download continues ahead of the playhead`() {
        val done = booleanArrayOf(true, false, false, false)
        assertEquals(2, nextSegmentIndex(ends, done, playheadUs = 25))
    }

    @Test
    fun `download wraps to earlier segments when everything ahead is cached`() {
        val done = booleanArrayOf(false, true, true, true)
        assertEquals(0, nextSegmentIndex(ends, done, playheadUs = 25))
    }

    @Test
    fun `cached range ends at the first gap after the playhead`() {
        assertEquals(2, firstGapIndex(ends, booleanArrayOf(false, true, false, true), positionUs = 15))
        assertNull(firstGapIndex(ends, booleanArrayOf(false, true, true, true), positionUs = 15))
    }

    @Test
    fun `nothing left when every segment is cached`() {
        assertNull(nextSegmentIndex(ends, booleanArrayOf(true, true, true, true), playheadUs = 0))
    }

    @Test
    fun `segment that would push the episode over the limit is refused`() {
        assertTrue(PrefetchBudget.segmentFits(episodeBytes = 900, averageSegmentBytes = 100, limitBytes = 1000))
        assertFalse(PrefetchBudget.segmentFits(episodeBytes = 950, averageSegmentBytes = 100, limitBytes = 1000))
    }

    @Test
    fun `next episode head is skipped when it would evict the current episode`() {
        val durationMs = 10 * PerformanceTuning.VideoCache.NEXT_EPISODE_HEAD_MS
        val current = EpisodeFootprint(bytes = 2 * gb, durationMs = durationMs)
        assertTrue(PrefetchBudget.canPrefetchNext(current, limitBytes = 3 * gb))
        assertFalse(PrefetchBudget.canPrefetchNext(current, limitBytes = 2 * gb + gb / 10))
    }

    @Test
    fun `unknown duration falls back to a fixed head size`() {
        val current = EpisodeFootprint(bytes = gb, durationMs = -1)
        val fallback = PerformanceTuning.VideoCache.PROGRESSIVE_HEAD_FALLBACK_BYTES
        assertEquals(fallback, PrefetchBudget.nextHeadBytes(current))
    }
}
