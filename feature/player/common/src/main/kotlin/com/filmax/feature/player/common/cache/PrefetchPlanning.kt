package com.filmax.feature.player.common.cache

import com.filmax.core.domain.tuning.PerformanceTuning

internal fun videoCacheLimitBytes(usableBytes: Long, existingCacheBytes: Long): Long =
    (usableBytes + existingCacheBytes - PerformanceTuning.VideoCache.DISK_RESERVE_BYTES).coerceAtLeast(0L)

internal fun nextSegmentIndex(endsUs: LongArray, done: BooleanArray, playheadUs: Long): Int? {
    val pending = endsUs.indices.filter { !done[it] }
    return pending.firstOrNull { endsUs[it] > playheadUs } ?: pending.firstOrNull()
}

internal fun firstGapIndex(endsUs: LongArray, done: BooleanArray, positionUs: Long): Int? =
    endsUs.indices.firstOrNull { endsUs[it] > positionUs && !done[it] }

internal data class EpisodeFootprint(val bytes: Long, val durationMs: Long)

internal object PrefetchBudget {
    fun segmentFits(episodeBytes: Long, averageSegmentBytes: Long, limitBytes: Long): Boolean =
        episodeBytes + averageSegmentBytes <= limitBytes

    fun nextHeadBytes(current: EpisodeFootprint): Long {
        val tuning = PerformanceTuning.VideoCache
        if (current.durationMs <= 0L || current.bytes <= 0L) return tuning.PROGRESSIVE_HEAD_FALLBACK_BYTES
        val share = tuning.NEXT_EPISODE_HEAD_MS.toDouble() / current.durationMs
        return (current.bytes * share.coerceAtMost(1.0) * tuning.NEXT_EPISODE_ESTIMATE_MARGIN).toLong()
    }

    fun canPrefetchNext(current: EpisodeFootprint, limitBytes: Long): Boolean =
        current.bytes + nextHeadBytes(current) <= limitBytes
}
