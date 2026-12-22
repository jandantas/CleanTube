package com.cleantube.app

import com.cleantube.app.core.extractor.DeepLinkParser
import com.cleantube.app.core.model.DeepLinkTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkParserTest {

    @Test
    fun parse_standardWatchUrl() {
        val result = DeepLinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s")
        assertTrue(result is DeepLinkTarget.Video)
        result as DeepLinkTarget.Video
        assertEquals("dQw4w9WgXcQ", result.videoId)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", result.url)
        assertFalse(result.wasShortUrl)
    }

    @Test
    fun parse_youtuBeShortDomain() {
        val result = DeepLinkParser.parse("https://youtu.be/dQw4w9WgXcQ?si=abcdef")
        assertTrue(result is DeepLinkTarget.Video)
        result as DeepLinkTarget.Video
        assertEquals("dQw4w9WgXcQ", result.videoId)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", result.url)
        assertFalse(result.wasShortUrl)
    }

    @Test
    fun parse_shortsUrl_normalizesToWatchUrlAndFlagsWasShortUrl() {
        val result = DeepLinkParser.parse("https://m.youtube.com/shorts/abc123_XYZ-?feature=share")
        assertTrue(result is DeepLinkTarget.Video)
        result as DeepLinkTarget.Video
        assertEquals("abc123_XYZ-", result.videoId)
        assertEquals("https://www.youtube.com/watch?v=abc123_XYZ-", result.url)
        assertTrue(result.wasShortUrl)
    }

    @Test
    fun parse_liveUrl() {
        val result = DeepLinkParser.parse("https://youtube.com/live/liveId99999?feature=share")
        assertTrue(result is DeepLinkTarget.Video)
        result as DeepLinkTarget.Video
        assertEquals("liveId99999", result.videoId)
        assertEquals("https://www.youtube.com/watch?v=liveId99999", result.url)
        assertFalse(result.wasShortUrl)
    }

    @Test
    fun parse_channelUrls() {
        assertEquals(
            DeepLinkTarget.Channel("https://www.youtube.com/@CleanTubeBR"),
            DeepLinkParser.parse("https://youtube.com/@CleanTubeBR")
        )
        assertEquals(
            DeepLinkTarget.Channel("https://www.youtube.com/@CleanTubeBR"),
            DeepLinkParser.parse("https://youtube.com/@CleanTubeBR/shorts")
        )
        assertEquals(
            DeepLinkTarget.Channel("https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw"),
            DeepLinkParser.parse("https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw/videos")
        )
        assertEquals(
            DeepLinkTarget.Channel("https://www.youtube.com/c/GoogleDevelopers"),
            DeepLinkParser.parse("https://www.youtube.com/c/GoogleDevelopers")
        )
    }

    @Test
    fun parse_playlistUrl() {
        val result = DeepLinkParser.parse("https://www.youtube.com/playlist?list=PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf")
        assertEquals(
            DeepLinkTarget.Playlist("https://www.youtube.com/playlist?list=PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf"),
            result
        )
    }

    @Test
    fun parse_invalidAndNonYouTubeUrls_returnUnknown() {
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse(null))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse(""))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse("not a valid url"))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse("https://example.com/shorts/abc12345678"))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse("https://www.youtube.com/watch"))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse("https://www.youtube.com/playlist"))
        assertEquals(DeepLinkTarget.Unknown, DeepLinkParser.parse("ftp://youtube.com/watch?v=dQw4w9WgXcQ"))
    }
}
