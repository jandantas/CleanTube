package com.cleantube.app

import com.cleantube.app.core.extractor.NewPipeMappers
import com.cleantube.app.core.model.AudioTrackKind
import com.cleantube.app.core.model.StreamDelivery
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.player.PlaybackCandidate
import com.cleantube.app.core.player.StreamSelector
import com.cleantube.app.core.player.YoutubePlaybackUrlHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSelectorTest {

    @Test
    fun `selectBestAudioStream picks ORIGINAL over higher bitrate DUBBED English track`() {
        val originalPt = StreamSource(
            url = "https://example.com/audio_pt_orig",
            qualityLabel = "Português (original)",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            bitrate = 96_000,
            delivery = StreamDelivery.PROGRESSIVE,
            audioTrackId = "pt-BR.4",
            audioTrackName = "Português (original)",
            audioLocale = "pt-BR",
            audioTrackType = AudioTrackKind.ORIGINAL
        )
        val dubbedEn = StreamSource(
            url = "https://example.com/audio_en_dub",
            qualityLabel = "English (dubbed)",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            bitrate = 192_000,
            delivery = StreamDelivery.PROGRESSIVE,
            audioTrackId = "en.10",
            audioTrackName = "English (dubbed)",
            audioLocale = "en",
            audioTrackType = AudioTrackKind.DUBBED
        )

        val picked = StreamSelector.selectBestAudioStream(listOf(dubbedEn, originalPt))
        assertNotNull(picked)
        assertEquals("https://example.com/audio_pt_orig", picked!!.url)
    }

    @Test
    fun `selectBestAudioStream excludes dubbed and descriptive tracks when ORIGINAL is absent`() {
        val dubbedEn = StreamSource(
            url = "https://example.com/en_dub",
            qualityLabel = "English",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            bitrate = 256_000,
            audioTrackName = "English dubbed",
            audioLocale = "en",
            audioTrackType = AudioTrackKind.UNKNOWN
        )
        val descriptive = StreamSource(
            url = "https://example.com/desc",
            qualityLabel = "Descriptive",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            bitrate = 160_000,
            audioTrackType = AudioTrackKind.DESCRIPTIVE
        )
        val untaggedOriginal = StreamSource(
            url = "https://example.com/orig",
            qualityLabel = "Áudio",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            bitrate = 128_000,
            audioTrackType = AudioTrackKind.UNKNOWN
        )

        val picked = StreamSelector.selectBestAudioStream(listOf(dubbedEn, descriptive, untaggedOriginal))
        assertEquals("https://example.com/orig", picked?.url)
    }

    @Test
    fun `selectBestAudioStream honors manual preferredTrackId`() {
        val originalPt = StreamSource(
            url = "https://example.com/pt",
            qualityLabel = "Português",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            audioTrackId = "pt.4",
            audioTrackName = "Português",
            audioTrackType = AudioTrackKind.ORIGINAL
        )
        val dubbedEn = StreamSource(
            url = "https://example.com/en",
            qualityLabel = "English",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            audioTrackId = "en.10",
            audioTrackName = "English",
            audioTrackType = AudioTrackKind.DUBBED
        )

        val options = StreamSelector.buildAudioTrackOptions(listOf(dubbedEn, originalPt))
        assertEquals(2, options.size)
        assertEquals(AudioTrackKind.ORIGINAL, options.first().trackType)

        val manual = StreamSelector.selectBestAudioStream(listOf(originalPt, dubbedEn), preferredTrackId = options.last().id)
        assertEquals("https://example.com/en", manual?.url)
    }

    @Test
    fun `buildAvailableQualities prefers progressive and H264 over HLS and AV1`() {
        val av1Progressive = StreamSource(
            url = "https://example.com/720_av1",
            qualityLabel = "720p",
            height = 720,
            mimeType = "video/mp4",
            formatName = "MPEG-4",
            isVideoOnly = true,
            codec = "av01.0.05M.08",
            delivery = StreamDelivery.PROGRESSIVE
        )
        val h264Hls = StreamSource(
            url = "https://example.com/720_hls.m3u8",
            qualityLabel = "720p",
            height = 720,
            mimeType = "video/mp4",
            formatName = "MPEG-4",
            isVideoOnly = true,
            codec = "avc1.4d401f",
            delivery = StreamDelivery.HLS
        )
        val h264Progressive = StreamSource(
            url = "https://example.com/720_h264",
            qualityLabel = "720p",
            height = 720,
            mimeType = "video/mp4",
            formatName = "MPEG-4",
            isVideoOnly = true,
            codec = "avc1.4d401f",
            delivery = StreamDelivery.PROGRESSIVE
        )
        val audio = StreamSource(
            url = "https://example.com/audio",
            qualityLabel = "Áudio",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            audioTrackType = AudioTrackKind.ORIGINAL
        )

        val details = VideoDetails(
            id = "vid1",
            url = "https://www.youtube.com/watch?v=vid1",
            title = "Test",
            description = "",
            channelName = "Channel",
            channelUrl = "",
            thumbnailUrl = "",
            durationSeconds = 120,
            viewCount = 100,
            videoOnlyStreams = listOf(av1Progressive, h264Hls, h264Progressive),
            audioStreams = listOf(audio)
        )

        val qualities = StreamSelector.buildAvailableQualities(details)
        assertEquals(1, qualities.size)
        assertEquals("https://example.com/720_h264", qualities.first().url)
    }

    @Test
    fun `buildFallbackPlan orders primary then alt codec then progressive then HLS then DASH`() {
        val av1 = StreamSource(
            url = "https://example.com/720_av1",
            qualityLabel = "720p",
            height = 720,
            mimeType = "video/mp4",
            formatName = "MPEG-4",
            isVideoOnly = true,
            codec = "av01.0.05M.08",
            delivery = StreamDelivery.PROGRESSIVE
        )
        val h264 = StreamSource(
            url = "https://example.com/720_h264",
            qualityLabel = "720p",
            height = 720,
            mimeType = "video/mp4",
            formatName = "MPEG-4",
            isVideoOnly = true,
            codec = "avc1.4d401f",
            delivery = StreamDelivery.PROGRESSIVE
        )
        val prog360 = StreamSource(
            url = "https://example.com/360_prog",
            qualityLabel = "360p",
            height = 360,
            mimeType = "video/mp4",
            formatName = "MPEG-4",
            isVideoOnly = false,
            codec = "avc1.42001e",
            delivery = StreamDelivery.PROGRESSIVE
        )
        val audio = StreamSource(
            url = "https://example.com/audio_orig",
            qualityLabel = "Original",
            height = 0,
            mimeType = "audio/mp4",
            formatName = "M4A",
            isAudioOnly = true,
            audioTrackType = AudioTrackKind.ORIGINAL
        )

        val details = VideoDetails(
            id = "vid2",
            url = "https://www.youtube.com/watch?v=vid2",
            title = "Test",
            description = "",
            channelName = "Channel",
            channelUrl = "",
            thumbnailUrl = "",
            durationSeconds = 120,
            viewCount = 100,
            hlsUrl = "https://example.com/manifest.m3u8",
            dashMpdUrl = "https://example.com/manifest.mpd",
            videoOnlyStreams = listOf(h264, av1),
            progressiveVideoStreams = listOf(prog360),
            audioStreams = listOf(audio)
        )

        val plan = StreamSelector.buildFallbackPlan(
            details = details,
            selectedQuality = h264,
            selectedAudioTrackId = null,
            backgroundAudioOnly = false
        )

        assertTrue(plan.size >= 5)
        assertTrue(plan[0] is PlaybackCandidate.Merged && (plan[0] as PlaybackCandidate.Merged).video.url == h264.url)
        assertTrue(plan[1] is PlaybackCandidate.Merged && (plan[1] as PlaybackCandidate.Merged).video.url == av1.url)
        assertTrue(plan[2] is PlaybackCandidate.SingleStream && (plan[2] as PlaybackCandidate.SingleStream).stream.url == prog360.url)
        assertTrue(plan[3] is PlaybackCandidate.HlsManifest)
        assertTrue(plan[4] is PlaybackCandidate.DashManifest)
    }

    @Test
    fun `YoutubePlaybackUrlHelper decorates videoplayback urls with rn and range parameters`() {
        val url = "https://rr1---sn.googlevideo.com/videoplayback?expire=12345&itag=137"
        val (decorated, rnAdded) = YoutubePlaybackUrlHelper.decoratePlaybackUrl(
            url = url,
            position = 100L,
            length = 500L,
            rangeParameterEnabled = true,
            rnParameterEnabled = true,
            requestNumber = 3L
        )
        assertTrue(rnAdded)
        assertTrue(decorated.contains("&rn=3"))
        assertTrue(decorated.contains("&range=100-599"))
    }

    @Test
    fun `YoutubePlaybackUrlHelper preserves existing rn and ignores non-videoplayback urls`() {
        val existingRn = "https://rr1---sn.googlevideo.com/videoplayback?itag=137&rn=7"
        val (decorated, rnAdded) = YoutubePlaybackUrlHelper.decoratePlaybackUrl(
            url = existingRn,
            position = 0L,
            length = -1L,
            rangeParameterEnabled = true,
            rnParameterEnabled = true,
            requestNumber = 9L
        )
        assertEquals(existingRn, decorated)
        assertTrue(!rnAdded)

        val hlsUrl = "https://manifest.googlevideo.com/api/manifest/hls_variant/playlist.m3u8"
        val (hlsDecorated, hlsRnAdded) = YoutubePlaybackUrlHelper.decoratePlaybackUrl(
            url = hlsUrl,
            position = 0L,
            length = 1024L,
            rangeParameterEnabled = true,
            rnParameterEnabled = true,
            requestNumber = 1L
        )
        assertEquals(hlsUrl, hlsDecorated)
        assertTrue(!hlsRnAdded)
    }

    @Test
    fun `formatVideoQualityLabel prevents duplicate 60fps suffix like 1080p6060`() {
        assertEquals("1080p60", NewPipeMappers.formatVideoQualityLabel("1080p60", 1080, 60))
        assertEquals("720p50", NewPipeMappers.formatVideoQualityLabel("720p50", 720, 50))
        assertEquals("1080p60 HDR", NewPipeMappers.formatVideoQualityLabel("1080p60 HDR", 1080, 60))
        assertEquals("1080p60", NewPipeMappers.formatVideoQualityLabel("1080p", 1080, 60))
        assertEquals("1080p", NewPipeMappers.formatVideoQualityLabel("1080p", 1080, 30))
        assertEquals("720p", NewPipeMappers.formatVideoQualityLabel("", 720, 30))
        assertEquals("Vídeo", NewPipeMappers.formatVideoQualityLabel("", 0, 0))
    }

    @Test
    fun `htmlToPlainText strips HTML tags converts breaks and decodes entities`() {
        val raw = """<b>Limited Edition</b> <a href="https://example.com">https://example.com</a><br><br>Rock &amp; Roll &#39;26 &quot;Live&quot; &lt;4K&gt;&nbsp;Now"""
        val expected = "Limited Edition https://example.com\n\nRock & Roll '26 \"Live\" <4K> Now"
        assertEquals(expected, NewPipeMappers.htmlToPlainText(raw, isHtml = true))
        assertEquals("Plain text unchanged", NewPipeMappers.htmlToPlainText("Plain text unchanged", isHtml = false))
    }
}
