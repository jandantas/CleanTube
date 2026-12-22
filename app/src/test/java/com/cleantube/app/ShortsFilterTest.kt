package com.cleantube.app

import com.cleantube.app.core.extractor.ShortsFilter
import com.cleantube.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs

class ShortsFilterTest {

    @Test
    fun isShortUrl_detectsAllShortsUrlPatterns() {
        assertTrue(ShortsFilter.isShortUrl("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertTrue(ShortsFilter.isShortUrl("https://m.youtube.com/shorts/abc_123-XYZ?si=test"))
        assertTrue(ShortsFilter.isShortUrl("https://youtube.com/SHORTS/abc12345678"))
        assertTrue(ShortsFilter.isShortUrl("https://www.youtube.com/channel/UC123/shorts"))
        assertTrue(ShortsFilter.isShortUrl("https://www.youtube.com/@handle/shorts/"))
        assertTrue(ShortsFilter.isShortUrl("https://www.youtube.com/shorts?feature=share"))
        assertTrue(ShortsFilter.isShortUrl("https://www.youtube.com/shorts#top"))
        assertTrue(ShortsFilter.isShortUrl("https://www.youtube.com/shorts"))
    }

    @Test
    fun isShortUrl_doesNotFlagStandardWatchOrUnrelatedUrls() {
        assertFalse(ShortsFilter.isShortUrl(null))
        assertFalse(ShortsFilter.isShortUrl(""))
        assertFalse(ShortsFilter.isShortUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(ShortsFilter.isShortUrl("https://www.youtube.com/watch?v=shorts12345"))
        assertFalse(ShortsFilter.isShortUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(ShortsFilter.isShortUrl("https://www.youtube.com/results?search_query=shorts"))
        assertFalse(ShortsFilter.isShortUrl("https://www.youtube.com/c/myshortschannel"))
    }

    @Test
    fun extractVideoIdFromShortsUrl_extractsIdAndNormalizesToWatchUrl() {
        val id = ShortsFilter.extractVideoIdFromShortsUrl("https://www.youtube.com/shorts/dQw4w9WgXcQ?si=123")
        assertEquals("dQw4w9WgXcQ", id)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ShortsFilter.toStandardWatchUrl(id!!))

        assertEquals(
            "abc_DEF-123",
            ShortsFilter.extractVideoIdFromShortsUrl("https://m.youtube.com/shorts/abc_DEF-123/")
        )
        assertNull(ShortsFilter.extractVideoIdFromShortsUrl("https://www.youtube.com/shorts/"))
        assertNull(ShortsFilter.extractVideoIdFromShortsUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(ShortsFilter.extractVideoIdFromShortsUrl(null))
    }

    @Test
    fun isAllowedChannelTab_rejectsShortsAndAllowsOnlyVideosLivesPlaylists() {
        assertFalse(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.SHORTS), "https://www.youtube.com/@c/shorts"))
        assertFalse(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.VIDEOS), "https://www.youtube.com/@c/shorts"))
        assertFalse(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.SHORTS, ChannelTabs.VIDEOS), "https://www.youtube.com/@c/videos"))
        assertFalse(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.CHANNELS), "https://www.youtube.com/@c/channels"))
        assertFalse(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.ALBUMS), "https://www.youtube.com/@c/albums"))
        assertFalse(ShortsFilter.isAllowedChannelTab(emptyList(), "https://www.youtube.com/@c/videos"))

        assertTrue(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.VIDEOS), "https://www.youtube.com/@c/videos"))
        assertTrue(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.LIVESTREAMS), "https://www.youtube.com/@c/streams"))
        assertTrue(ShortsFilter.isAllowedChannelTab(listOf(ChannelTabs.PLAYLISTS), "https://www.youtube.com/@c/playlists"))
    }

    @Test
    fun shouldExcludeVideo_alwaysExcludesShortsAndRespectsStrictDurationToggle() {
        // Always excluded when URL is /shorts/
        assertTrue(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/shorts/abc12345678",
                isShortFormContent = false,
                durationSeconds = 180L,
                isLive = false,
                strictShortDurationEnabled = false
            )
        )

        // Always excluded when isShortFormContent = true
        assertTrue(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/watch?v=abc12345678",
                isShortFormContent = true,
                durationSeconds = 45L,
                isLive = false,
                strictShortDurationEnabled = false
            )
        )

        // Strict duration filter OFF: 45s regular video is preserved
        assertFalse(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/watch?v=abc12345678",
                isShortFormContent = false,
                durationSeconds = 45L,
                isLive = false,
                strictShortDurationEnabled = false
            )
        )

        // Strict duration filter ON: <= 60s non-live video excluded, > 60s preserved
        assertTrue(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/watch?v=abc12345678",
                isShortFormContent = false,
                durationSeconds = 60L,
                isLive = false,
                strictShortDurationEnabled = true
            )
        )
        assertFalse(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/watch?v=abc12345678",
                isShortFormContent = false,
                durationSeconds = 61L,
                isLive = false,
                strictShortDurationEnabled = true
            )
        )

        // Livestreams must NEVER be excluded on duration alone
        assertFalse(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/watch?v=live1234567",
                isShortFormContent = false,
                durationSeconds = 30L,
                isLive = true,
                strictShortDurationEnabled = true
            )
        )
        assertFalse(
            ShortsFilter.shouldExcludeVideo(
                url = "https://www.youtube.com/watch?v=live0000000",
                isShortFormContent = false,
                durationSeconds = 0L,
                isLive = true,
                strictShortDurationEnabled = true
            )
        )
    }

    @Test
    fun filterVideos_filtersCorrectlyWithStrictModeOnAndOff() {
        val items = listOf(
            video(id = "long", url = "https://www.youtube.com/watch?v=long", duration = 600L),
            video(id = "shortUrl", url = "https://www.youtube.com/shorts/shortUrl", duration = 30L),
            video(id = "shortFlag", url = "https://www.youtube.com/watch?v=shortFlag", duration = 40L, isShort = true),
            video(id = "clip45", url = "https://www.youtube.com/watch?v=clip45", duration = 45L),
            video(id = "live", url = "https://www.youtube.com/watch?v=live", duration = 10L, isLive = true)
        )

        val relaxed = ShortsFilter.filterVideos(items, strictShortDurationEnabled = false)
        assertEquals(listOf("long", "clip45", "live"), relaxed.map { it.id })

        val strict = ShortsFilter.filterVideos(items, strictShortDurationEnabled = true)
        assertEquals(listOf("long", "live"), strict.map { it.id })
    }

    private fun video(
        id: String,
        url: String,
        duration: Long,
        isLive: Boolean = false,
        isShort: Boolean = false
    ) = VideoItem(
        id = id,
        url = url,
        title = "Title $id",
        channelName = "Channel",
        channelUrl = "https://www.youtube.com/@channel",
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        durationSeconds = duration,
        isLive = isLive,
        isShortFormContent = isShort
    )
}
