@file:OptIn(UnstableApi::class)

package com.filmax.feature.player.common.cache

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import com.filmax.core.domain.cache.VideoDownloadState
import com.filmax.core.domain.catalog.CatalogRepository
import com.filmax.core.domain.catalog.model.AudioTrack
import com.filmax.core.domain.catalog.model.MediaTrack
import com.filmax.core.domain.common.ErrorReporting
import com.filmax.core.domain.common.RequestResult
import com.filmax.core.domain.playback.PlaybackSettingsRepository
import com.filmax.core.domain.playback.TitleTracks
import com.filmax.core.domain.playback.TrackPreset
import com.filmax.core.domain.tuning.PerformanceTuning
import com.filmax.feature.player.common.AudioMatchCandidate
import com.filmax.feature.player.common.SubtitleOption
import com.filmax.feature.player.common.audioLabel
import com.filmax.feature.player.common.audioLanguage
import com.filmax.feature.player.common.preferred
import com.filmax.feature.player.common.resolveTracks
import com.filmax.feature.player.common.streamQualities
import com.filmax.feature.player.common.subtitleLanguageDisplay
import com.filmax.feature.player.common.voiceKey

internal data class NextEpisodeRequest(val itemId: Int, val season: Int, val number: Int, val variantIndex: Int)

internal class NextEpisodePrefetcher(
    private val catalog: CatalogRepository,
    private val playbackSettings: PlaybackSettingsRepository,
    private val cache: VideoCache,
) {
    @Suppress("ReturnCount")
    suspend fun prefetch(
        request: NextEpisodeRequest,
        current: EpisodeFootprint,
        downloader: StreamDownloader,
        store: VideoCacheStore,
        awaitIdle: suspend () -> Unit,
    ) {
        if (!PrefetchBudget.canPrefetchNext(current, store.limitBytes) || store.lowOnDisk()) {
            ErrorReporting.reporter.log("prefetch: next skipped, no space bytes=${current.bytes}")
            cache.downloadStatus.reportNext(VideoDownloadState.NoSpace)
            return
        }
        cache.downloadStatus.reportNext(VideoDownloadState.Loading(0))
        val item = (catalog.getItemDetails(request.itemId, forceRefresh = true) as? RequestResult.Success)?.data
        val track = item?.tracklist?.firstOrNull { it.seasonNumber == request.season && it.number == request.number }
        val settings = playbackSettings.settings.value
        val quality = track.streamQualities().preferred(settings.quality)
        if (item == null || track == null || quality == null) {
            cache.downloadStatus.reportNext(VideoDownloadState.Failed)
            return
        }
        val url = quality.urls.getOrElse(request.variantIndex) { quality.url }
        val tracks = TrackChoice(playbackSettings.titleTracksFor(request.itemId), settings.preset)
        val ref = TrackRef(request.itemId, request.season, request.number)
        val stream = streamId(ref, quality.label, quality.urls.indexOf(url))
        val plan = headPlan(stream, Uri.parse(url), track, tracks, downloader)
        cache.offerHandoff(
            ref,
            StreamHandoff(item = item, url = url, qualityLabel = quality.label),
        )
        val headUs = PerformanceTuning.VideoCache.NEXT_EPISODE_HEAD_MS * MICROS_IN_MILLI
        val segments = downloader.headSegments(plan, headUs, PrefetchBudget.nextHeadBytes(current))
        segments.forEachIndexed { index, segment ->
            awaitIdle()
            if (!downloader.isCached(segment)) downloader.download(segment)
            cache.downloadStatus.reportNext(VideoDownloadState.Loading((index + 1) * PERCENT / segments.size))
        }
        cache.downloadStatus.reportNext(VideoDownloadState.Done)
        ErrorReporting.reporter.log("prefetch: next head cached S${request.season}E${request.number}")
    }

    private fun headPlan(
        stream: String,
        uri: Uri,
        track: MediaTrack,
        tracks: TrackChoice,
        downloader: StreamDownloader,
    ): DownloadPlan {
        if (!uri.isHlsManifest()) return DownloadPlan.Progressive(stream, uri)
        return when (val playlist = downloader.loadFreshMaster(stream, uri)) {
            is HlsMultivariantPlaylist -> {
                val variant = playlist.variants.maxByOrNull { it.format.bitrate }
                val audio = playlist.audioRendition(variant?.audioGroupId, track.audios, tracks)
                DownloadPlan.Hls(stream, playlist.rolePlaylists(variant, audio))
            }
            is HlsMediaPlaylist -> DownloadPlan.Hls(stream, listOf(RolePlaylist(SINGLE_PLAYLIST_ROLE, uri)))
            else -> DownloadPlan.Hls(stream, emptyList())
        }
    }

    private companion object {
        const val MICROS_IN_MILLI = 1000L
        const val PERCENT = 100
    }
}

private class TrackChoice(val selection: TitleTracks?, val globalPreset: TrackPreset?)

private fun HlsMultivariantPlaylist.audioRendition(
    audioGroupId: String?,
    apiAudios: List<AudioTrack>,
    tracks: TrackChoice,
): HlsMultivariantPlaylist.Rendition? {
    val renditions = audios.filter { it.url != null }
    val names = renditions.map { it.name }.distinct()
    if (names.isEmpty()) return null
    val languages = names.map { name -> renditions.first { it.name == name }.format.language }
    val resolution = resolveTracks(
        candidates = languages.mapIndexed { index, language ->
            AudioMatchCandidate(
                lang = audioLanguage(index, language, apiAudios),
                label = audioLabel(index, language, apiAudios),
            )
        },
        voiceKeys = languages.mapIndexed { index, language -> voiceKey(index, language, apiAudios) },
        options = listOf(SubtitleOption.Off) + subtitles.mapIndexed { index, rendition ->
            SubtitleOption.Track(
                label = rendition.format.label?.takeIf { it.isNotBlank() }
                    ?: subtitleLanguageDisplay(rendition.format.language),
                lang = rendition.format.language,
                groupIndex = index,
                trackIndex = 0,
                isForced = rendition.format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
            )
        },
        selection = tracks.selection,
        globalPreset = tracks.globalPreset,
    )
    val defaultIndex = names.indexOfFirst { name ->
        renditions.any { it.name == name && it.format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 }
    }
    val name = names[resolution.audioIndex ?: defaultIndex.coerceAtLeast(0)]
    return renditions.firstOrNull { it.name == name && (audioGroupId == null || it.groupId == audioGroupId) }
        ?: renditions.first { it.name == name }
}
