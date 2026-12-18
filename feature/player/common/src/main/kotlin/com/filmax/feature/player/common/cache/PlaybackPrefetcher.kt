package com.filmax.feature.player.common.cache

import com.filmax.core.domain.cache.VideoDownloadState
import com.filmax.core.domain.common.ErrorReporting
import com.filmax.core.domain.tuning.PerformanceTuning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.coroutines.coroutineContext

internal class Playhead(val positionMs: Long, val bufferedMs: Long, val durationMs: Long, val buffering: Boolean)

internal class PlaybackPrefetcher(
    private val scope: CoroutineScope,
    private val cache: VideoCache,
    private val nextEpisode: NextEpisodePrefetcher,
    private val playhead: suspend () -> Playhead,
    private val nextRequest: suspend () -> NextEpisodeRequest?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private var plan: DownloadPlan? = null
    private var job: Job? = null

    fun onPlanChanged(newPlan: DownloadPlan?) {
        if (newPlan == plan) return
        plan = newPlan
        job?.cancel()
        cache.downloadStatus.reset()
        job = newPlan?.let { active ->
            scope.launch(io) {
                try {
                    run(active)
                } catch (e: CancellationException) {
                    throw e
                } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                    ErrorReporting.reporter.log("prefetch: stopped ${e::class.simpleName} ${e.message}")
                    cache.downloadStatus.failActive()
                }
            }
        }
    }

    private suspend fun run(plan: DownloadPlan) {
        val store = cache.storeOrNull() ?: return
        val downloader = StreamDownloader(store)
        val footprint = downloadEpisode(downloader, store, plan)
        cache.refreshStats()
        val request = footprint?.let { nextRequest() } ?: return
        ErrorReporting.reporter.log("prefetch: episode cached bytes=${footprint.bytes}")
        nextEpisode.prefetch(request, footprint, downloader, store) { awaitNotBuffering() }
        cache.refreshStats()
    }

    private suspend fun awaitNotBuffering(): Playhead {
        while (true) {
            val head = playhead()
            if (!head.buffering) return head
            delay(PerformanceTuning.VideoCache.BUFFERING_POLL_MS)
        }
    }

    @Suppress("ReturnCount")
    private suspend fun downloadEpisode(
        downloader: StreamDownloader,
        store: VideoCacheStore,
        plan: DownloadPlan,
    ): EpisodeFootprint? {
        val tuning = PerformanceTuning.VideoCache
        val segments = downloader.segments(plan)
        if (segments.isEmpty()) return null
        val endsUs = LongArray(segments.size) { segments[it].endUs }
        val done = BooleanArray(segments.size) { downloader.isCached(segments[it]) }

        fun reportProgress(positionMs: Long) {
            val positionUs = positionMs * MICROS_IN_MILLI
            var gap = firstGapIndex(endsUs, done, positionUs)
            while (gap != null && downloader.isCached(segments[gap])) {
                done[gap] = true
                gap = firstGapIndex(endsUs, done, positionUs)
            }
            val cachedUntilMs = gap?.let { segments[it].startUs / MICROS_IN_MILLI } ?: Long.MAX_VALUE
            cache.downloadStatus.reportCachedUntil(cachedUntilMs)
            cache.downloadStatus.reportCurrent(VideoDownloadState.Loading(done.count { it } * PERCENT / segments.size))
        }
        var bytes = segments.sumOf(downloader::cachedBytes)
        var failures = 0
        while (true) {
            val head = awaitNotBuffering()
            reportProgress(head.positionMs)
            val playheadUs = maxOf(head.positionMs, head.bufferedMs) * MICROS_IN_MILLI
            val index = nextSegmentIndex(endsUs, done, playheadUs)
            if (index == null) {
                cache.downloadStatus.reportCurrent(VideoDownloadState.Done)
                return EpisodeFootprint(bytes = bytes, durationMs = head.durationMs)
            }
            val doneCount = done.count { it }
            val average = if (doneCount > 0) bytes / doneCount else 0L
            if (!PrefetchBudget.segmentFits(bytes, average, store.limitBytes) || store.lowOnDisk()) {
                ErrorReporting.reporter.log("prefetch: no space, episode bytes=$bytes limit=${store.limitBytes}")
                cache.downloadStatus.reportCurrent(VideoDownloadState.NoSpace)
                return null
            }
            try {
                downloader.download(segments[index])
                done[index] = true
                bytes += downloader.cachedBytes(segments[index])
                failures = 0
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                failures++
                if (failures > tuning.MAX_SEGMENT_FAILURES) throw e
                delay(tuning.SEGMENT_RETRY_DELAY_MS * failures)
            }
        }
    }

    private companion object {
        const val MICROS_IN_MILLI = 1000L
        const val PERCENT = 100
    }
}
