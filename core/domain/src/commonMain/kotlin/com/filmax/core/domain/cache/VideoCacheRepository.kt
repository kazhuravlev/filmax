package com.filmax.core.domain.cache

import kotlinx.coroutines.flow.StateFlow

data class VideoCacheStats(val sizeBytes: Long = 0L, val maxSizeBytes: Long = 0L)

sealed interface VideoDownloadState {
    data object Idle : VideoDownloadState

    data class Loading(val percent: Int) : VideoDownloadState

    data object Done : VideoDownloadState

    data object NoSpace : VideoDownloadState

    data object Failed : VideoDownloadState
}

data class VideoDownloadStatus(
    val current: VideoDownloadState = VideoDownloadState.Idle,
    val next: VideoDownloadState = VideoDownloadState.Idle,
)

interface VideoCacheRepository {
    val stats: StateFlow<VideoCacheStats>

    val downloads: StateFlow<VideoDownloadStatus>

    suspend fun warmUp()

    suspend fun refreshStats()

    suspend fun clear()
}
