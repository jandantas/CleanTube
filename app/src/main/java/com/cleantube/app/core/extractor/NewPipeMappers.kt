package com.cleantube.app.core.extractor

import com.cleantube.app.core.model.AudioTrackKind
import com.cleantube.app.core.model.ChannelDetails
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.ChannelTabType
import com.cleantube.app.core.model.CommentItem
import com.cleantube.app.core.model.DeepLinkTarget
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.SearchFilter
import com.cleantube.app.core.model.SearchType
import com.cleantube.app.core.model.StreamDelivery
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.SubtitleTrack
import com.cleantube.app.core.model.VideoChapter
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.localization.DateWrapper
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamSegment
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object NewPipeMappers {

    private val PT_BR_LOCALE = Locale.forLanguageTag("pt-BR")
    private val DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy", PT_BR_LOCALE)
    private val HANDLE_REGEX = Regex("(@[A-Za-z0-9._-]+)")

    init {
        YoutubeProgressiveDashManifestCreator.getCache().setMaximumSize(500)
        YoutubeOtfDashManifestCreator.getCache().setMaximumSize(500)
    }

    fun extractVideoId(url: String?): String {
        val target = DeepLinkParser.parse(url)
        if (target is DeepLinkTarget.Video) {
            return target.videoId
        }
        val shortId = ShortsFilter.extractVideoIdFromShortsUrl(url)
        if (shortId != null) return shortId
        return url?.trim().orEmpty().hashCode().toUInt().toString(16)
    }

    fun extractHandleFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return HANDLE_REGEX.find(url)?.groupValues?.getOrNull(1)
    }

    fun pickBestImageUrl(images: List<Image>?): String? {
        if (images.isNullOrEmpty()) return null
        val valid = images.filter { it.url.isNotBlank() }
        if (valid.isEmpty()) return null

        val best = valid.maxWithOrNull(
            compareBy<Image>(
                { image ->
                    if (image.width > 0 && image.height > 0) {
                        image.width.toLong() * image.height.toLong()
                    } else {
                        -1L
                    }
                },
                { image -> resolutionScore(image.estimatedResolutionLevel) }
            )
        )
        return best?.url?.takeIf { it.isNotBlank() }
    }

    private fun resolutionScore(level: Image.ResolutionLevel?): Int {
        return when (level) {
            Image.ResolutionLevel.HIGH -> 3
            Image.ResolutionLevel.MEDIUM -> 2
            Image.ResolutionLevel.LOW -> 1
            else -> 0
        }
    }

    private val ISO_DATE_PREFIX_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}")

    fun formatUploadDate(textualDate: String?, uploadDate: DateWrapper?): String? {
        val instant = uploadDate?.instant
            ?: parseIsoInstant(textualDate)
        if (instant != null) {
            return formatRelativeInstant(instant)
        }

        return textualDate?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parseIsoInstant(textualDate: String?): Instant? {
        val cleaned = textualDate?.trim().orEmpty()
        if (!ISO_DATE_PREFIX_REGEX.containsMatchIn(cleaned)) return null
        return runCatching { OffsetDateTime.parse(cleaned).toInstant() }
            .recoverCatching { Instant.parse(cleaned) }
            .recoverCatching {
                LocalDate.parse(cleaned.take(10))
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
            }
            .getOrNull()
    }

    private fun formatRelativeInstant(instant: Instant): String {
        val now = Instant.now()
        val elapsed = Duration.between(instant, now)
        if (elapsed.isNegative) {
            return DATE_FORMATTER.format(instant.atZone(ZoneId.systemDefault()).toLocalDate())
        }

        val minutes = elapsed.toMinutes()
        val hours = elapsed.toHours()
        val days = elapsed.toDays()
        return when {
            minutes < 1 -> "agora"
            minutes < 60 -> if (minutes == 1L) "há 1 minuto" else "há $minutes minutos"
            hours < 24 -> if (hours == 1L) "há 1 hora" else "há $hours horas"
            days < 7 -> if (days == 1L) "há 1 dia" else "há $days dias"
            days < 30 -> {
                val weeks = days / 7
                if (weeks == 1L) "há 1 semana" else "há $weeks semanas"
            }
            days < 365 -> {
                val months = days / 30
                if (months == 1L) "há 1 mês" else "há $months meses"
            }
            else -> {
                val years = days / 365
                if (years == 1L) "há 1 ano" else "há $years anos"
            }
        }
    }

    fun StreamType?.isLiveStream(): Boolean {
        return this == StreamType.LIVE_STREAM || this == StreamType.AUDIO_LIVE_STREAM
    }

    fun toVideoItem(item: StreamInfoItem): VideoItem {
        val rawUrl = item.url.orEmpty()
        val isLive = item.streamType.isLiveStream()
        return VideoItem(
            id = extractVideoId(rawUrl),
            url = rawUrl,
            title = item.name.orEmpty(),
            channelName = item.uploaderName.orEmpty(),
            channelUrl = item.uploaderUrl.orEmpty(),
            channelAvatarUrl = pickBestImageUrl(item.uploaderAvatars),
            thumbnailUrl = pickBestImageUrl(item.thumbnails).orEmpty(),
            durationSeconds = if (item.duration > 0L) item.duration else 0L,
            viewCount = item.viewCount,
            uploadDateText = formatUploadDate(item.textualUploadDate, item.uploadDate),
            uploadedAtEpochMillis = item.uploadDate?.instant?.toEpochMilli(),
            isLive = isLive,
            isShortFormContent = item.isShortFormContent || ShortsFilter.isShortUrl(rawUrl),
            shortDescription = item.shortDescription?.takeIf { it.isNotBlank() }
        )
    }

    fun toVideoDetails(
        info: StreamInfo,
        strictShortDurationEnabled: Boolean
    ): VideoDetails {
        val normalizedUrl = ShortsFilter.extractVideoIdFromShortsUrl(info.url)
            ?.let { ShortsFilter.toStandardWatchUrl(it) }
            ?: info.url.orEmpty()

        val id = info.id?.takeIf { it.isNotBlank() } ?: extractVideoId(normalizedUrl)
        val isLive = info.streamType.isLiveStream()

        val durationSeconds = if (info.duration > 0L) info.duration else 0L

        val progressiveStreams = info.videoStreams
            .orEmpty()
            .mapNotNull { toStreamSource(it, durationSeconds = durationSeconds, isLive = isLive) }
            .sortedWith(compareByDescending<StreamSource> { it.height }.thenByDescending { it.fps })

        val videoOnlyStreams = info.videoOnlyStreams
            .orEmpty()
            .mapNotNull { toStreamSource(it, durationSeconds = durationSeconds, isLive = isLive) }
            .sortedWith(compareByDescending<StreamSource> { it.height }.thenByDescending { it.fps })

        val audioStreams = info.audioStreams
            .orEmpty()
            .mapNotNull { toStreamSource(it, durationSeconds = durationSeconds, isLive = isLive) }
            .sortedByDescending { it.bitrate }

        val subtitles = info.subtitles
            .orEmpty()
            .mapNotNull { toSubtitleTrack(it) }

        val chapters = info.streamSegments
            .orEmpty()
            .map { toVideoChapter(it) }
            .sortedBy { it.startTimeSeconds }

        val relatedVideos = info.relatedItems
            .orEmpty()
            .filterIsInstance<StreamInfoItem>()
            .map { toVideoItem(it) }
            .let { videos ->
                ShortsFilter.filterVideos(videos, strictShortDurationEnabled)
            }
            .distinctBy { it.id }

        val formattedDescription = info.description?.let {
            htmlToPlainText(it.content(), isHtml = it.type() == org.schabi.newpipe.extractor.stream.Description.Type.HTML)
        }.orEmpty()

        return VideoDetails(
            id = id,
            url = normalizedUrl,
            title = info.name.orEmpty(),
            description = formattedDescription,
            channelName = info.uploaderName.orEmpty(),
            channelUrl = info.uploaderUrl.orEmpty(),
            channelAvatarUrl = pickBestImageUrl(info.uploaderAvatars),
            channelSubscriberCount = info.uploaderSubscriberCount,
            thumbnailUrl = pickBestImageUrl(info.thumbnails).orEmpty(),
            durationSeconds = if (info.duration > 0L) info.duration else 0L,
            viewCount = info.viewCount,
            uploadDateText = formatUploadDate(info.textualUploadDate, info.uploadDate),
            isLive = isLive,
            hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() },
            dashMpdUrl = info.dashMpdUrl?.takeIf { it.isNotBlank() },
            progressiveVideoStreams = progressiveStreams,
            videoOnlyStreams = videoOnlyStreams,
            audioStreams = audioStreams,
            subtitles = subtitles,
            chapters = chapters,
            relatedVideos = relatedVideos,
            isShortFormContent = info.isShortFormContent || ShortsFilter.isShortUrl(info.url)
        )
    }

    private fun mapDeliveryMethod(method: DeliveryMethod?): StreamDelivery? {
        return when (method) {
            DeliveryMethod.PROGRESSIVE_HTTP -> StreamDelivery.PROGRESSIVE
            DeliveryMethod.HLS -> StreamDelivery.HLS
            DeliveryMethod.DASH -> StreamDelivery.DASH
            DeliveryMethod.TORRENT, DeliveryMethod.SS -> null
            null -> StreamDelivery.PROGRESSIVE
        }
    }

    private fun mapAudioTrackType(type: AudioTrackType?): AudioTrackKind {
        return when (type) {
            AudioTrackType.ORIGINAL -> AudioTrackKind.ORIGINAL
            AudioTrackType.DUBBED -> AudioTrackKind.DUBBED
            AudioTrackType.DESCRIPTIVE -> AudioTrackKind.DESCRIPTIVE
            AudioTrackType.SECONDARY -> AudioTrackKind.SECONDARY
            null -> AudioTrackKind.UNKNOWN
        }
    }

    private fun buildDashManifestXml(
        contentUrl: String,
        delivery: StreamDelivery,
        itagItem: ItagItem?,
        durationSeconds: Long,
        isLive: Boolean
    ): String? {
        if (isLive || durationSeconds <= 0L || itagItem == null) return null
        return runCatching {
            when (delivery) {
                StreamDelivery.PROGRESSIVE -> YoutubeProgressiveDashManifestCreator
                    .fromProgressiveStreamingUrl(contentUrl, itagItem, durationSeconds)
                StreamDelivery.DASH -> YoutubeOtfDashManifestCreator
                    .fromOtfStreamingUrl(contentUrl, itagItem, durationSeconds)
                else -> null
            }
        }.getOrNull()
    }

    fun toStreamSource(
        stream: VideoStream,
        durationSeconds: Long = 0L,
        isLive: Boolean = false
    ): StreamSource? {
        if (!stream.isUrl) return null
        val contentUrl = stream.content?.takeIf { it.isNotBlank() } ?: return null
        val delivery = mapDeliveryMethod(stream.deliveryMethod) ?: return null
        val resolution = stream.resolution.orEmpty()
        val height = when {
            stream.height > 0 -> stream.height
            else -> parseHeightFromResolution(resolution)
        }
        val qualityLabel = formatVideoQualityLabel(
            resolution = resolution,
            height = height,
            fps = stream.fps
        )
        val format = stream.format
        val effectiveDelivery = if (contentUrl.contains(".m3u8", ignoreCase = true)) {
            StreamDelivery.HLS
        } else {
            delivery
        }
        val dashXml = if (stream.isVideoOnly && effectiveDelivery != StreamDelivery.HLS) {
            buildDashManifestXml(
                contentUrl = contentUrl,
                delivery = effectiveDelivery,
                itagItem = stream.itagItem,
                durationSeconds = durationSeconds,
                isLive = isLive
            )
        } else {
            null
        }
        return StreamSource(
            url = contentUrl,
            qualityLabel = qualityLabel,
            height = height,
            mimeType = format?.mimeType ?: "video/mp4",
            formatName = format?.name ?: "MPEG-4",
            isVideoOnly = stream.isVideoOnly,
            isAudioOnly = false,
            bitrate = stream.bitrate.coerceAtLeast(0),
            fps = if (stream.fps > 0) stream.fps else 30,
            codec = stream.codec?.takeIf { it.isNotBlank() },
            delivery = effectiveDelivery,
            dashManifestXml = dashXml
        )
    }

    fun toStreamSource(
        stream: AudioStream,
        durationSeconds: Long = 0L,
        isLive: Boolean = false
    ): StreamSource? {
        if (!stream.isUrl) return null
        val contentUrl = stream.content?.takeIf { it.isNotBlank() } ?: return null
        val delivery = mapDeliveryMethod(stream.deliveryMethod) ?: return null
        val format = stream.format
        val bitrate = when {
            stream.averageBitrate > 0 -> stream.averageBitrate
            stream.bitrate > 0 -> stream.bitrate
            else -> 0
        }
        val trackType = mapAudioTrackType(stream.audioTrackType)
        val trackName = stream.audioTrackName?.trim()?.takeIf { it.isNotEmpty() }
        val trackId = stream.audioTrackId?.trim()?.takeIf { it.isNotEmpty() }
        val localeTag = stream.audioLocale?.toLanguageTag()?.takeIf { it.isNotBlank() && it != "und" }
        val qualityLabel = when {
            !trackName.isNullOrBlank() && bitrate > 0 -> "$trackName (${bitrate}kbps)"
            !trackName.isNullOrBlank() -> trackName
            bitrate > 0 -> "Áudio (${bitrate}kbps)"
            else -> "Áudio"
        }
        val effectiveDelivery = if (contentUrl.contains(".m3u8", ignoreCase = true)) {
            StreamDelivery.HLS
        } else {
            delivery
        }
        val dashXml = if (effectiveDelivery != StreamDelivery.HLS) {
            buildDashManifestXml(
                contentUrl = contentUrl,
                delivery = effectiveDelivery,
                itagItem = stream.itagItem,
                durationSeconds = durationSeconds,
                isLive = isLive
            )
        } else {
            null
        }
        return StreamSource(
            url = contentUrl,
            qualityLabel = qualityLabel,
            height = 0,
            mimeType = format?.mimeType ?: "audio/mp4",
            formatName = format?.name ?: "M4A",
            isVideoOnly = false,
            isAudioOnly = true,
            bitrate = bitrate,
            fps = 0,
            codec = stream.codec?.takeIf { it.isNotBlank() },
            delivery = effectiveDelivery,
            audioTrackId = trackId,
            audioTrackName = trackName,
            audioLocale = localeTag,
            audioTrackType = trackType,
            dashManifestXml = dashXml
        )
    }

    fun toSubtitleTrack(stream: SubtitlesStream): SubtitleTrack? {
        if (!stream.isUrl) return null
        val contentUrl = stream.content?.takeIf { it.isNotBlank() } ?: return null
        val format = stream.format
        val mimeType = when (format) {
            MediaFormat.VTT -> "text/vtt"
            MediaFormat.TTML -> "application/ttml+xml"
            MediaFormat.SRT -> "application/x-subrip"
            else -> when (stream.extension?.lowercase()) {
                "vtt" -> "text/vtt"
                "ttml" -> "application/ttml+xml"
                "srt" -> "application/x-subrip"
                else -> format?.mimeType ?: "text/vtt"
            }
        }
        val langTag = stream.languageTag?.takeIf { it.isNotBlank() } ?: "und"
        val displayName = stream.displayLanguageName?.takeIf { it.isNotBlank() } ?: langTag
        return SubtitleTrack(
            url = contentUrl,
            languageTag = langTag,
            displayName = if (stream.isAutoGenerated) "$displayName (auto)" else displayName,
            mimeType = mimeType,
            isAutoGenerated = stream.isAutoGenerated
        )
    }

    fun toVideoChapter(segment: StreamSegment): VideoChapter {
        return VideoChapter(
            title = segment.title.orEmpty(),
            startTimeSeconds = segment.startTimeSeconds.coerceAtLeast(0).toLong(),
            thumbnailUrl = segment.previewUrl?.takeIf { it.isNotBlank() }
        )
    }

    fun toCommentItem(
        item: CommentsInfoItem,
        repliesPageToken: String? = null
    ): CommentItem {
        val commentId = item.commentId?.takeIf { it.isNotBlank() }
            ?: item.hashCode().toUInt().toString(16)
        return CommentItem(
            id = commentId,
            authorName = item.uploaderName.orEmpty(),
            authorAvatarUrl = pickBestImageUrl(item.uploaderAvatars),
            authorUrl = item.uploaderUrl?.takeIf { it.isNotBlank() },
            text = item.commentText?.let {
                htmlToPlainText(it.content(), isHtml = it.type() == org.schabi.newpipe.extractor.stream.Description.Type.HTML)
            }.orEmpty(),
            likeCount = item.likeCount.coerceAtLeast(0).toLong(),
            uploadDateText = formatUploadDate(item.textualUploadDate, item.uploadDate),
            isPinned = item.isPinned,
            isUploader = item.isChannelOwner,
            isHearted = item.isHeartedByUploader,
            replyCount = item.replyCount.coerceAtLeast(0),
            repliesPageToken = repliesPageToken
        )
    }

    fun toChannelDetails(
        info: ChannelInfo,
        availableTabs: List<ChannelTabType>,
        tabTokens: Map<ChannelTabType, String>
    ): ChannelDetails {
        val channelUrl = info.url.orEmpty()
        return ChannelDetails(
            id = info.id?.takeIf { it.isNotBlank() } ?: channelUrl,
            url = channelUrl,
            name = info.name.orEmpty(),
            handle = extractHandleFromUrl(channelUrl) ?: extractHandleFromUrl(info.originalUrl),
            description = info.description.orEmpty(),
            avatarUrl = pickBestImageUrl(info.avatars),
            bannerUrl = pickBestImageUrl(info.banners),
            subscriberCount = info.subscriberCount,
            availableTabs = availableTabs,
            tabTokens = tabTokens
        )
    }

    fun toChannelSummary(item: ChannelInfoItem): ChannelSummary {
        val channelUrl = item.url.orEmpty()
        return ChannelSummary(
            id = channelUrl.substringAfterLast('/').ifBlank { channelUrl },
            url = channelUrl,
            name = item.name.orEmpty(),
            handle = extractHandleFromUrl(channelUrl),
            avatarUrl = pickBestImageUrl(item.thumbnails),
            subscriberCount = item.subscriberCount,
            videoCount = item.streamCount,
            description = item.description?.takeIf { it.isNotBlank() }
        )
    }

    fun toPlaylistSummary(item: PlaylistInfoItem): PlaylistSummary {
        val url = item.url.orEmpty()
        val id = extractPlaylistId(url) ?: url.hashCode().toUInt().toString(16)
        return PlaylistSummary(
            id = id,
            title = item.name.orEmpty(),
            thumbnailUrl = pickBestImageUrl(item.thumbnails),
            channelName = item.uploaderName?.takeIf { it.isNotBlank() },
            channelUrl = item.uploaderUrl?.takeIf { it.isNotBlank() },
            videoCount = item.streamCount.coerceAtLeast(0L),
            isSystem = false,
            isLocal = false,
            remoteUrl = url
        )
    }

    fun toNewPipeContentFilters(filter: SearchFilter): List<String> {
        return when (filter.type) {
            SearchType.ALL -> listOf(YoutubeSearchQueryHandlerFactory.ALL)
            SearchType.VIDEOS -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
            SearchType.CHANNELS -> listOf(YoutubeSearchQueryHandlerFactory.CHANNELS)
            SearchType.PLAYLISTS -> listOf(YoutubeSearchQueryHandlerFactory.PLAYLISTS)
        }
    }

    /**
     * YoutubeSearchQueryHandlerFactory in NewPipeExtractor v0.27.1 accepts an empty sortFilter
     * string; sorting and fine-grained duration/date refinements are applied client-side.
     */
    fun toNewPipeSortFilter(@Suppress("UNUSED_PARAMETER") filter: SearchFilter): String = ""

    internal fun formatVideoQualityLabel(
        resolution: String?,
        height: Int,
        fps: Int
    ): String {
        val cleaned = resolution?.trim().orEmpty()
        if (cleaned.isNotBlank() && cleaned != VideoStream.RESOLUTION_UNKNOWN) {
            val alreadyHasFps = fps > 0 && (
                cleaned.contains("fps", ignoreCase = true) ||
                    cleaned.contains("p$fps", ignoreCase = true) ||
                    cleaned.endsWith(fps.toString())
                )
            return if (fps > 30 && !alreadyHasFps) {
                "${cleaned}${fps}"
            } else {
                cleaned
            }
        }
        return if (height > 0) "${height}p" else "Vídeo"
    }

    private val HTML_BREAK_REGEX = Regex("(?i)<br\\s*/?>")
    private val HTML_BLOCK_END_REGEX = Regex("(?i)</(p|div|li|h[1-6])>")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HTML_ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val EXCESS_NEWLINES_REGEX = Regex("\\n{3,}")

    internal fun htmlToPlainText(raw: String?, isHtml: Boolean = true): String {
        if (raw.isNullOrEmpty()) return ""
        val looksHtml = isHtml || (raw.contains('<') && raw.contains('>')) || raw.contains('&')
        if (!looksHtml) return raw.trim()

        val withBreaks = raw
            .replace(HTML_BREAK_REGEX, "\n")
            .replace(HTML_BLOCK_END_REGEX, "\n")
        val stripped = withBreaks.replace(HTML_TAG_REGEX, "")
        val decoded = HTML_ENTITY_REGEX.replace(stripped) { match ->
            when (val entity = match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> when {
                    entity.startsWith("#x", ignoreCase = true) ->
                        entity.substring(2).toIntOrNull(16)?.let { code ->
                            runCatching { String(Character.toChars(code)) }.getOrNull()
                        } ?: match.value
                    entity.startsWith("#") ->
                        entity.substring(1).toIntOrNull()?.let { code ->
                            runCatching { String(Character.toChars(code)) }.getOrNull()
                        } ?: match.value
                    else -> match.value
                }
            }
        }
        return decoded
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(EXCESS_NEWLINES_REGEX, "\n\n")
            .trim()
    }

    private fun parseHeightFromResolution(resolution: String?): Int {
        if (resolution.isNullOrBlank()) return 0
        val digits = resolution.takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: 0
    }

    private fun extractPlaylistId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val marker = "list="
        val idx = url.indexOf(marker)
        if (idx < 0) return null
        return url.substring(idx + marker.length)
            .substringBefore('&')
            .substringBefore('#')
            .takeIf { it.isNotBlank() }
    }
}
