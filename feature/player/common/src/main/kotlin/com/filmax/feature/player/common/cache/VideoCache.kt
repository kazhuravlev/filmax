@file:OptIn(UnstableApi::class)

package com.filmax.feature.player.common.cache

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.filmax.core.domain.cache.VideoCacheRepository
import com.filmax.core.domain.cache.VideoCacheStats
import com.filmax.core.domain.cache.VideoDownloadState
import com.filmax.core.domain.cache.VideoDownloadStatus
import com.filmax.core.domain.catalog.model.Item
import com.filmax.core.domain.common.ErrorReporting
import com.filmax.core.domain.tuning.PerformanceTuning
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal data class TrackRef(val itemId: Int, val season: Int, val number: Int)

internal class StreamHandoff(val item: Item, val url: String, val qualityLabel: String) {
    val createdAtMs: Long = SystemClock.elapsedRealtime()
}

internal fun Uri.isHlsManifest(): Boolean = lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true

class VideoCache(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : VideoCacheRepository {
    private val statsState = MutableStateFlow(VideoCacheStats())

    override val stats: StateFlow<VideoCacheStats> = statsState.asStateFlow()

    internal val downloadStatus = DownloadStatusHolder()

    override val downloads: StateFlow<VideoDownloadStatus> get() = downloadStatus.state

    private val upstream: DataSource.Factory = DefaultDataSource.Factory(context)

    private val directory: File get() = File(context.cacheDir, DIRECTORY)

    private val store: VideoCacheStore? by lazy { openStore() }

    private val handoffs = ConcurrentHashMap<TrackRef, StreamHandoff>()

    internal fun storeOrNull(): VideoCacheStore? = store

    override suspend fun warmUp() {
        withContext(io) { store }
    }

    private val keys = StableCacheKeys()

    internal fun playerMediaSourceFactory(streamId: () -> String?, cachedStart: () -> Boolean): MediaSource.Factory {
        val dataSources = DataSource.Factory {
            store?.manifestAwareDataSource(cachedStart) ?: upstream.createDataSource()
        }
        val errors = FailFastOnCachedStart(cachedStart)
        val hls = HlsMediaSource.Factory(dataSources)
            .setPlaylistParserFactory(KeyRegisteringParserFactory(keys, streamId))
            .setLoadErrorHandlingPolicy(errors)
        val other = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSources)
            .setLoadErrorHandlingPolicy(errors)
        return object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
                hls.setDrmSessionManagerProvider(provider)
                other.setDrmSessionManagerProvider(provider)
                return this
            }

            override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
                hls.setLoadErrorHandlingPolicy(policy)
                other.setLoadErrorHandlingPolicy(policy)
                return this
            }

            override fun getSupportedTypes(): IntArray = other.supportedTypes

            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val isHls = mediaItem.localConfiguration?.uri?.isHlsManifest() == true
                return if (isHls) hls.createMediaSource(mediaItem) else other.createMediaSource(mediaItem)
            }
        }
    }

    internal fun bindStream(url: String, streamId: String) =
        keys.bind(url, if (Uri.parse(url).isHlsManifest()) manifestKey(streamId) else streamId)

    internal fun offerHandoff(ref: TrackRef, handoff: StreamHandoff) {
        handoffs[ref] = handoff
    }

    internal fun takeHandoff(ref: TrackRef): StreamHandoff? = handoffs.remove(ref)?.takeIf {
        SystemClock.elapsedRealtime() - it.createdAtMs < PerformanceTuning.VideoCache.HANDOFF_TTL_MS
    }

    override suspend fun refreshStats() = withContext(io) { publishStats() }

    override suspend fun clear() = withContext(io) {
        handoffs.clear()
        val opened = store
        if (opened == null) {
            directory.deleteRecursively()
        } else {
            opened.cache.keys.toList().forEach(opened.cache::removeResource)
        }
        publishStats()
    }

    private fun publishStats() {
        val opened = store
        statsState.value = if (opened == null) {
            VideoCacheStats(sizeBytes = directory.sizeBytes(), maxSizeBytes = 0L)
        } else {
            VideoCacheStats(sizeBytes = opened.cache.cacheSpace, maxSizeBytes = opened.limitBytes)
        }
    }

    private fun openStore(): VideoCacheStore? = runCatching {
        val dir = directory
        val limit = videoCacheLimitBytes(context.cacheDir.usableSpace, dir.sizeBytes())
        if (limit < PerformanceTuning.VideoCache.MIN_BUDGET_BYTES) {
            ErrorReporting.reporter.log("video cache: disabled, budget=$limit")
            return null
        }
        val cache = SimpleCache(dir, LeastRecentlyUsedCacheEvictor(limit), StandaloneDatabaseProvider(context))
        ErrorReporting.reporter.log("video cache: limit=$limit used=${cache.cacheSpace}")
        VideoCacheStore(cache, limit, context.cacheDir, upstream, keys)
    }.onFailure { ErrorReporting.reporter.log("video cache: open failed ${it.message}") }.getOrNull()

    private companion object {
        const val DIRECTORY = "video"

        fun File.sizeBytes(): Long = walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    }
}

internal class DownloadStatusHolder {
    private val status = MutableStateFlow(VideoDownloadStatus())

    val state: StateFlow<VideoDownloadStatus> = status.asStateFlow()

    fun reportCurrent(state: VideoDownloadState) = status.update { it.copy(current = state) }

    fun reportNext(state: VideoDownloadState) = status.update { it.copy(next = state) }

    private val cachedUntil = MutableStateFlow(0L)

    val cachedUntilMs: StateFlow<Long> = cachedUntil.asStateFlow()

    fun reportCachedUntil(positionMs: Long) {
        cachedUntil.value = positionMs
    }

    fun reset() {
        status.value = VideoDownloadStatus()
        cachedUntil.value = 0L
    }

    fun failActive() = status.update { status ->
        status.copy(current = status.current.failedIfLoading(), next = status.next.failedIfLoading())
    }

    private fun VideoDownloadState.failedIfLoading(): VideoDownloadState =
        if (this is VideoDownloadState.Loading) VideoDownloadState.Failed else this
}

internal class VideoCacheStore(
    val cache: SimpleCache,
    val limitBytes: Long,
    private val volume: File,
    private val upstream: DataSource.Factory,
    val keys: StableCacheKeys,
) {
    private val cacheFactory = CacheDataSource.Factory()
        .setCache(cache)
        .setCacheKeyFactory(keys)
        .setUpstreamDataSourceFactory(upstream)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    fun manifestAwareDataSource(preferCachedManifests: () -> Boolean): DataSource = ManifestAwareDataSource(
        cached = cacheFactory.createDataSource(),
        direct = upstream.createDataSource(),
        store = this,
        preferCachedManifests = preferCachedManifests,
    )

    fun downloadDataSource(): CacheDataSource = cacheFactory.createDataSourceForDownloading()

    fun isFullyCached(key: String): Boolean {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length != C.LENGTH_UNSET.toLong() && cache.isCached(key, 0, length)
    }

    fun hasCachedStart(streamId: String): Boolean =
        isFullyCached(manifestKey(streamId)) || cache.getCachedLength(streamId, 0, C.LENGTH_UNSET.toLong()) > 0

    fun lowOnDisk(): Boolean =
        cache.cacheSpace < limitBytes && volume.usableSpace < PerformanceTuning.VideoCache.LOW_DISK_BYTES
}

private class FailFastOnCachedStart(private val cachedStart: () -> Boolean) : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (cachedStart()) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
}

private class ManifestAwareDataSource(
    private val cached: DataSource,
    private val direct: DataSource,
    private val store: VideoCacheStore,
    private val preferCachedManifests: () -> Boolean,
) : DataSource {
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        cached.addTransferListener(transferListener)
        direct.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (dataSpec.uri.isHlsManifest()) manifestSource(dataSpec.uri) else cached
        active = source
        return source.open(dataSpec)
    }

    private fun manifestSource(uri: Uri): DataSource {
        val key = store.keys.boundKey(uri) ?: return direct
        if (!(preferCachedManifests() && store.isFullyCached(key))) store.cache.removeResource(key)
        return cached
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        checkNotNull(active) { "read before open" }.read(buffer, offset, length)

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()

    override fun close() {
        try {
            active?.close()
        } finally {
            active = null
        }
    }
}
