@file:OptIn(UnstableApi::class)

package com.filmax.feature.player.common.cache

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.upstream.ParsingLoadable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

internal sealed interface DownloadPlan {
    val streamId: String

    data class Hls(override val streamId: String, val playlists: List<RolePlaylist>) : DownloadPlan

    data class Progressive(override val streamId: String, val uri: Uri) : DownloadPlan
}

internal data class RolePlaylist(val role: String, val uri: Uri)

internal class CacheSegment(val dataSpec: DataSpec, val startUs: Long, val endUs: Long)

internal fun Player.downloadPlan(streamId: String?): DownloadPlan? {
    val tracks = currentTracks
    val uri = currentMediaItem?.localConfiguration?.uri
    val manifest = currentManifest
    return when {
        tracks.isEmpty || uri == null || streamId == null -> null
        manifest is HlsManifest -> {
            val playlist = manifest.multivariantPlaylist
            val videoId = tracks.selectedFormatId(C.TRACK_TYPE_VIDEO)
            val audioId = tracks.selectedFormatId(C.TRACK_TYPE_AUDIO)
            val variant = playlist.variants.firstOrNull { it.format.id == videoId }
                ?: playlist.variants.maxByOrNull { it.format.bitrate }
            val audio = playlist.audios.firstOrNull { it.url != null && it.format.id == audioId }
            DownloadPlan.Hls(streamId, playlist.rolePlaylists(variant, audio))
        }
        uri.isHlsManifest() -> null
        else -> DownloadPlan.Progressive(streamId, uri)
    }
}

internal fun HlsMultivariantPlaylist.rolePlaylists(
    variant: HlsMultivariantPlaylist.Variant?,
    audio: HlsMultivariantPlaylist.Rendition?,
): List<RolePlaylist> = listOfNotNull(
    variant?.let { RolePlaylist(variantRole(variants.indexOf(it)), it.url) },
    audio?.let { rendition -> rendition.url?.let { RolePlaylist(audioRole(audios.indexOf(rendition)), it) } },
)

private fun Tracks.selectedFormatId(type: Int): String? = groups
    .filter { it.type == type && it.isSelected }
    .flatMap { group -> (0 until group.length).filter(group::isTrackSelected).map(group::getTrackFormat) }
    .maxByOrNull { it.bitrate }
    ?.id

internal class StreamDownloader(
    private val store: VideoCacheStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private fun loadPlaylist(uri: Uri, cachedManifests: Boolean): HlsPlaylist = ParsingLoadable.load(
        store.manifestAwareDataSource { cachedManifests },
        HlsPlaylistParser(),
        uri,
        C.DATA_TYPE_MANIFEST,
    )

    fun loadFreshMaster(streamId: String, uri: Uri): HlsPlaylist {
        store.keys.bind(uri.toString(), manifestKey(streamId))
        return loadPlaylist(uri, cachedManifests = false).also { playlist ->
            if (playlist is HlsMultivariantPlaylist) store.keys.bindManifests(streamId, playlist)
        }
    }

    fun segments(plan: DownloadPlan, cachedManifests: Boolean = true): List<CacheSegment> = when (plan) {
        is DownloadPlan.Progressive -> {
            store.keys.bind(plan.uri.toString(), plan.streamId)
            listOf(CacheSegment(DataSpec(plan.uri), 0L, Long.MAX_VALUE))
        }
        is DownloadPlan.Hls ->
            plan.playlists
                .flatMap { entry ->
                    val playlist = loadPlaylist(entry.uri, cachedManifests) as? HlsMediaPlaylist
                    playlist?.let { store.keys.register(plan.streamId, entry.role, it) }
                    playlist?.cacheSegments().orEmpty()
                }
                .sortedBy { it.startUs }
    }

    fun headSegments(plan: DownloadPlan, headUs: Long, headBytes: Long): List<CacheSegment> = when (plan) {
        is DownloadPlan.Progressive -> {
            store.keys.bind(plan.uri.toString(), plan.streamId)
            listOf(CacheSegment(DataSpec.Builder().setUri(plan.uri).setLength(headBytes).build(), 0L, headUs))
        }
        is DownloadPlan.Hls -> segments(plan, cachedManifests = false).filter { it.startUs < headUs }
    }

    fun isCached(segment: CacheSegment): Boolean {
        val spec = segment.dataSpec
        val key = store.keys.buildCacheKey(spec)
        val length = if (spec.length != C.LENGTH_UNSET.toLong()) {
            spec.length
        } else {
            val total = ContentMetadata.getContentLength(store.cache.getContentMetadata(key))
            if (total == C.LENGTH_UNSET.toLong()) return false
            total - spec.position
        }
        return store.cache.isCached(key, spec.position, length)
    }

    fun cachedBytes(segment: CacheSegment): Long {
        val spec = segment.dataSpec
        return store.cache.getCachedBytes(store.keys.buildCacheKey(spec), spec.position, spec.length)
    }

    suspend fun download(segment: CacheSegment) = coroutineScope {
        val writer = CacheWriter(store.downloadDataSource(), segment.dataSpec, null, null)
        val canceller = launch {
            try {
                awaitCancellation()
            } finally {
                writer.cancel()
            }
        }
        try {
            runInterruptible(io) { writer.cache() }
        } finally {
            canceller.cancel()
        }
    }

    private fun HlsMediaPlaylist.cacheSegments(): List<CacheSegment> {
        val seen = HashSet<String>()
        val result = ArrayList<CacheSegment>()

        fun addOnce(spec: DataSpec, startUs: Long, endUs: Long) {
            if (seen.add("${spec.uri}@${spec.position}")) result += CacheSegment(spec, startUs, endUs)
        }

        fun spec(part: HlsMediaPlaylist.Segment): DataSpec = DataSpec.Builder()
            .setUri(UriUtil.resolveToUri(baseUri, part.url))
            .setPosition(part.byteRangeOffset)
            .setLength(part.byteRangeLength)
            .build()

        segments.forEach { segment ->
            val startUs = segment.relativeStartTimeUs
            segment.initializationSegment?.let { addOnce(spec(it), startUs, startUs) }
            segment.fullSegmentEncryptionKeyUri?.let { key ->
                addOnce(DataSpec(UriUtil.resolveToUri(baseUri, key)), startUs, startUs)
            }
            addOnce(spec(segment), startUs, startUs + segment.durationUs)
        }
        return result
    }
}
