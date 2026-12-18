package com.filmax.core.domain.cache

import kotlinx.coroutines.flow.StateFlow

data class VideoCacheStats(val sizeBytes: Long = 0L, val maxSizeBytes: Long = 0L)

interface VideoCacheRepository {
    val stats: StateFlow<VideoCacheStats>

    suspend fun refreshStats()

    suspend fun clear()
}
