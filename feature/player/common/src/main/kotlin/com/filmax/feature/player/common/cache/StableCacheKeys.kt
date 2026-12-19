@file:OptIn(UnstableApi::class)

package com.filmax.feature.player.common.cache

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import com.filmax.core.domain.tuning.PerformanceTuning

internal fun streamId(track: TrackRef, qualityLabel: String, urlIndex: Int): String =
    "${track.itemId}/${track.season}/${track.number}/$qualityLabel/$urlIndex"

internal data class SegmentUrls(val url: String, val initUrl: String? = null, val keyUrl: String? = null)

internal fun stableSegmentKeys(prefix: String, segments: List<SegmentUrls>): Map<String, String> {
    val keys = LinkedHashMap<String, String>()
    var media = 0
    var init = 0
    var encryption = 0
    segments.forEach { segment ->
        segment.initUrl?.let { url -> keys.getOrPut(url) { "$prefix/i${init++}" } }
        segment.keyUrl?.let { url -> keys.getOrPut(url) { "$prefix/k${encryption++}" } }
        keys.getOrPut(segment.url) { "$prefix/u${media++}" }
    }
    return keys
}

internal const val SINGLE_PLAYLIST_ROLE = "v0"

internal fun variantRole(index: Int): String = "v$index"

internal fun audioRole(index: Int): String = "a$index"

internal fun subtitleRole(index: Int): String = "s$index"

internal fun manifestKey(streamId: String, role: String? = null): String =
    if (role == null) "$streamId/m" else "$streamId/$role/m"

internal fun HlsMultivariantPlaylist.roleOf(playlistUri: Uri): String? {
    val variant = variants.indexOfFirst { it.url == playlistUri }
    val audio = audios.indexOfFirst { it.url == playlistUri }
    return when {
        variant >= 0 -> variantRole(variant)
        audio >= 0 -> audioRole(audio)
        else -> null
    }
}

internal class StableCacheKeys : CacheKeyFactory {
    private val keys = object : LinkedHashMap<String, String>(INITIAL_CAPACITY, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > PerformanceTuning.VideoCache.MAX_SEGMENT_KEYS
    }

    @Synchronized
    fun bind(url: String, key: String) {
        keys[url] = key
    }

    @Synchronized
    fun bindManifests(streamId: String, playlist: HlsMultivariantPlaylist) {
        playlist.variants.forEachIndexed { index, variant ->
            keys[variant.url.toString()] = manifestKey(streamId, variantRole(index))
        }
        playlist.audios.forEachIndexed { index, rendition ->
            rendition.url?.let { keys[it.toString()] = manifestKey(streamId, audioRole(index)) }
        }
        playlist.subtitles.forEachIndexed { index, rendition ->
            rendition.url?.let { keys[it.toString()] = manifestKey(streamId, subtitleRole(index)) }
        }
    }

    @Synchronized
    fun boundKey(uri: Uri): String? = keys[uri.toString()]

    @Synchronized
    fun register(streamId: String, role: String, playlist: HlsMediaPlaylist) {
        fun resolve(url: String): String = UriUtil.resolveToUri(playlist.baseUri, url).toString()
        val segments = playlist.segments.map { segment ->
            SegmentUrls(
                url = resolve(segment.url),
                initUrl = segment.initializationSegment?.let { resolve(it.url) },
                keyUrl = segment.fullSegmentEncryptionKeyUri?.let(::resolve),
            )
        }
        keys.putAll(stableSegmentKeys("$streamId/$role", segments))
    }

    @Synchronized
    override fun buildCacheKey(dataSpec: DataSpec): String =
        dataSpec.key ?: keys[dataSpec.uri.toString()] ?: dataSpec.uri.toString()

    private companion object {
        const val INITIAL_CAPACITY = 1024
        const val LOAD_FACTOR = 0.75f
    }
}

internal class KeyRegisteringParserFactory(
    private val keys: StableCacheKeys,
    private val streamId: () -> String?,
) : HlsPlaylistParserFactory {
    private val delegate = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        registering(delegate.createPlaylistParser(), multivariant = null)

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?,
    ): ParsingLoadable.Parser<HlsPlaylist> = registering(
        delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist),
        multivariantPlaylist,
    )

    private fun registering(
        parser: ParsingLoadable.Parser<HlsPlaylist>,
        multivariant: HlsMultivariantPlaylist?,
    ): ParsingLoadable.Parser<HlsPlaylist> = ParsingLoadable.Parser { uri, input ->
        parser.parse(uri, input).also { playlist ->
            val id = streamId()
            if (playlist is HlsMultivariantPlaylist && id != null) keys.bindManifests(id, playlist)
            val role = if (multivariant == null) SINGLE_PLAYLIST_ROLE else multivariant.roleOf(uri)
            if (playlist is HlsMediaPlaylist && id != null && role != null) keys.register(id, role, playlist)
        }
    }
}
