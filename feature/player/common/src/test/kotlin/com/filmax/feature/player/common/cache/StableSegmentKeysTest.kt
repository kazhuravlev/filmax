package com.filmax.feature.player.common.cache

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StableSegmentKeysTest {
    @Test
    fun `same position gets the same key whatever the signed url is`() {
        val prefix = "1/2/3/1080p/0/v0"
        val first = stableSegmentKeys(prefix, listOf("https://a/s0?sig=x", "https://a/s1?sig=x").map(::SegmentUrls))
        val second = stableSegmentKeys(prefix, listOf("https://b/s0?sig=y", "https://b/s1?sig=y").map(::SegmentUrls))
        assertEquals(first.values.toList(), second.values.toList())
        assertEquals("1/2/3/1080p/0/v0/u1", second["https://b/s1?sig=y"])
    }

    @Test
    fun `byte range segments of one file share a key`() {
        val keys = stableSegmentKeys("p", listOf(SegmentUrls("https://a/file"), SegmentUrls("https://a/file")))
        assertEquals(mapOf("https://a/file" to "p/u0"), keys)
    }

    @Test
    fun `init segment and encryption key are keyed separately from media`() {
        val segment = SegmentUrls(url = "https://a/s0", initUrl = "https://a/init", keyUrl = "https://a/key")
        val keys = stableSegmentKeys("p", listOf(segment, segment.copy(url = "https://a/s1")))
        assertEquals(
            mapOf(
                "https://a/init" to "p/i0",
                "https://a/key" to "p/k0",
                "https://a/s0" to "p/u0",
                "https://a/s1" to "p/u1",
            ),
            keys,
        )
    }

    @Test
    fun `stream id separates episodes qualities and url variants`() {
        assertEquals("7/1/4/1080p/0", streamId(TrackRef(itemId = 7, season = 1, number = 4), "1080p", 0))
    }
}
