package com.filmax.core.ui.cache

import android.content.Context
import coil3.disk.DiskCache
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ImageCacheRepositoryImplTest {
    private val context: Context = mockk(relaxed = true)

    @Test
    fun `stats reflect the live disk cache size right after construction`() {
        val diskCache = FakeDiskCache(size = 42_000_000L, maxSize = 250_000_000L)
        val repository = ImageCacheRepositoryImpl(context, diskCacheProvider = { diskCache })

        // The initial stats are read asynchronously on Dispatchers.IO.
        val stats = runBlocking {
            withTimeout(STATS_TIMEOUT_MS) { repository.stats.first { it.sizeBytes != 0L } }
        }

        assertEquals(42_000_000L, stats.sizeBytes)
        assertEquals(250_000_000L, stats.maxSizeBytes)
    }

    @Test
    fun `clear resets stats to whatever the disk cache reports afterward, not a separate counter`() {
        val diskCache = FakeDiskCache(size = 100_000_000L, maxSize = 250_000_000L)
        val repository = ImageCacheRepositoryImpl(
            context,
            diskCacheProvider = { diskCache },
            clearCaches = { diskCache.size = 0L },
        )

        runBlocking { repository.clear() }

        val stats = repository.stats.value
        assertEquals(0L, stats.sizeBytes)
        assertEquals(250_000_000L, stats.maxSizeBytes)
    }

    @Test
    fun `no disk cache yet (Coil not initialized) reports zeroed stats, not a crash`() {
        val repository = ImageCacheRepositoryImpl(context, diskCacheProvider = { null })

        val stats = repository.stats.value

        assertEquals(0L, stats.sizeBytes)
        assertEquals(0L, stats.maxSizeBytes)
    }

    private class FakeDiskCache(override var size: Long, override var maxSize: Long) : DiskCache {
        override val directory: Path get() = error("not used by ImageCacheRepositoryImpl")
        override val fileSystem: FileSystem get() = error("not used by ImageCacheRepositoryImpl")
        override fun openSnapshot(key: String): DiskCache.Snapshot? = error("not used by ImageCacheRepositoryImpl")
        override fun openEditor(key: String): DiskCache.Editor? = error("not used by ImageCacheRepositoryImpl")
        override fun remove(key: String): Boolean = error("not used by ImageCacheRepositoryImpl")
        override fun clear() = error("not used by ImageCacheRepositoryImpl")
        override fun shutdown() = Unit
    }

    private companion object {
        const val STATS_TIMEOUT_MS = 5_000L
    }
}
