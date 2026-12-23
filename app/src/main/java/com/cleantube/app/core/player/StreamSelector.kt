package com.cleantube.app.core.player

import com.cleantube.app.core.model.AudioTrackKind
import com.cleantube.app.core.model.AudioTrackOption
import com.cleantube.app.core.model.StreamDelivery
import com.cleantube.app.core.model.StreamSource
import com.cleantube.app.core.model.VideoDetails
import kotlin.math.abs

sealed interface PlaybackCandidate {
    val label: String

    data class Merged(
        val video: StreamSource,
        val audio: StreamSource,
        override val label: String
    ) : PlaybackCandidate

    data class SingleStream(
        val stream: StreamSource,
        override val label: String
    ) : PlaybackCandidate

    data class HlsManifest(
        val url: String,
        override val label: String = "hls_manifest"
    ) : PlaybackCandidate

    data class DashManifest(
        val url: String,
        override val label: String = "dash_manifest"
    ) : PlaybackCandidate
}

object StreamSelector {

    private val DUBBED_OR_DESCRIPTIVE_REGEX = Regex(
        "(dubbed|dublad[ao]|descriptive|descri[cç][aã]o|audio\\s*description|autodescri[cç][aã]o)",
        RegexOption.IGNORE_CASE
    )

    fun audioTrackKey(stream: StreamSource): String {
        stream.audioTrackId?.takeIf { it.isNotBlank() }?.let { return "id:$it" }
        stream.audioLocale?.takeIf { it.isNotBlank() }?.let { loc ->
            return "loc:${loc.lowercase()}:${stream.audioTrackType.name}"
        }
        stream.audioTrackName?.takeIf { it.isNotBlank() }?.let { name ->
            return "name:${name.lowercase()}:${stream.audioTrackType.name}"
        }
        return "type:${stream.audioTrackType.name}"
    }

    fun isDubbedOrDescriptive(stream: StreamSource): Boolean {
        if (stream.audioTrackType == AudioTrackKind.DUBBED ||
            stream.audioTrackType == AudioTrackKind.DESCRIPTIVE
        ) {
            return true
        }
        val name = stream.audioTrackName.orEmpty()
        return name.isNotBlank() && DUBBED_OR_DESCRIPTIVE_REGEX.containsMatchIn(name)
    }

    fun buildAudioTrackOptions(audioStreams: List<StreamSource>): List<AudioTrackOption> {
        if (audioStreams.isEmpty()) return emptyList()

        val grouped = audioStreams.groupBy { audioTrackKey(it) }
        val options = grouped.map { (key, streams) ->
            val rep = streams.maxByOrNull { scoreAudioCodecAndDelivery(it) } ?: streams.first()
            val cleanName = rep.audioTrackName?.trim()?.takeIf { it.isNotEmpty() }
            val locale = rep.audioLocale?.trim()?.takeIf { it.isNotEmpty() }
            val display = when {
                !cleanName.isNullOrBlank() -> cleanName
                rep.audioTrackType == AudioTrackKind.ORIGINAL -> {
                    if (locale != null) "Original ($locale)" else "Original"
                }
                locale != null -> locale
                else -> "Original"
            }
            AudioTrackOption(
                id = key,
                displayName = display,
                locale = locale,
                trackType = rep.audioTrackType
            )
        }

        return options.sortedWith(
            compareBy<AudioTrackOption>(
                { trackTypePriority(it.trackType, it.displayName) },
                { if (it.locale?.lowercase()?.startsWith("pt") == true) 0 else 1 },
                { it.displayName.lowercase() }
            )
        )
    }

    fun selectBestAudioStream(
        audioStreams: List<StreamSource>,
        preferredTrackId: String? = null,
        preferDelivery: StreamDelivery = StreamDelivery.PROGRESSIVE
    ): StreamSource? {
        if (audioStreams.isEmpty()) return null

        if (!preferredTrackId.isNullOrBlank()) {
            val matching = audioStreams.filter { audioTrackKey(it) == preferredTrackId }
            if (matching.isNotEmpty()) {
                return pickBestStreamVariant(matching, preferDelivery)
            }
        }

        // 1. Always prefer the creator's ORIGINAL audio track (never auto-dub!)
        val explicitOriginal = audioStreams.filter { it.audioTrackType == AudioTrackKind.ORIGINAL }
        if (explicitOriginal.isNotEmpty()) {
            return pickBestStreamVariant(explicitOriginal, preferDelivery)
        }

        // 2. Otherwise exclude any DUBBED / DESCRIPTIVE tracks
        val nonDubbed = audioStreams.filterNot { isDubbedOrDescriptive(it) }
        val pool = if (nonDubbed.isNotEmpty()) nonDubbed else audioStreams

        // 3. Among non-dubbed tracks, prefer untagged/unknown original track or Portuguese locale
        val untagged = pool.filter {
            it.audioTrackType == AudioTrackKind.UNKNOWN &&
                it.audioTrackName.isNullOrBlank() &&
                it.audioLocale.isNullOrBlank()
        }
        val ptTracks = pool.filter {
            it.audioLocale?.lowercase()?.startsWith("pt") == true ||
                it.audioTrackName?.lowercase()?.contains("portugu") == true
        }
        val bestPool = when {
            ptTracks.isNotEmpty() && untagged.isEmpty() -> ptTracks
            untagged.isNotEmpty() -> untagged
            else -> pool
        }
        return pickBestStreamVariant(bestPool, preferDelivery)
    }

    private fun pickBestStreamVariant(
        streams: List<StreamSource>,
        preferDelivery: StreamDelivery
    ): StreamSource {
        return streams.maxWith(
            compareBy<StreamSource>(
                { if (it.delivery == preferDelivery) 1 else 0 },
                { deliveryScore(it.delivery) },
                { scoreAudioCodecAndDelivery(it) },
                { it.bitrate }
            )
        )
    }

    private fun scoreAudioCodecAndDelivery(stream: StreamSource): Int {
        val mime = stream.mimeType.lowercase()
        val format = stream.formatName.lowercase()
        val codec = stream.codec.orEmpty().lowercase()
        return when {
            mime.contains("mp4") || format.contains("m4a") || codec.startsWith("mp4a") -> 3
            mime.contains("webm") || format.contains("opus") || codec.contains("opus") -> 2
            else -> 1
        }
    }

    private fun deliveryScore(delivery: StreamDelivery): Int = when (delivery) {
        StreamDelivery.PROGRESSIVE -> 3
        StreamDelivery.HLS -> 2
        StreamDelivery.DASH -> 1
        StreamDelivery.OTHER -> 0
    }

    private fun codecScore(stream: StreamSource): Int {
        val codec = stream.codec.orEmpty().lowercase()
        val mime = stream.mimeType.lowercase()
        return when {
            codec.startsWith("avc") || codec.contains("h264") -> 4
            mime.contains("mp4") && !codec.startsWith("av01") && !codec.startsWith("vp") -> 3
            codec.startsWith("vp9") || codec.startsWith("vp09") || mime.contains("webm") -> 2
            codec.startsWith("av01") -> 1
            else -> 2
        }
    }

    private fun trackTypePriority(type: AudioTrackKind, name: String): Int {
        if (DUBBED_OR_DESCRIPTIVE_REGEX.containsMatchIn(name) && type != AudioTrackKind.ORIGINAL) {
            return 3
        }
        return when (type) {
            AudioTrackKind.ORIGINAL -> 0
            AudioTrackKind.UNKNOWN -> 1
            AudioTrackKind.SECONDARY -> 2
            AudioTrackKind.DUBBED -> 3
            AudioTrackKind.DESCRIPTIVE -> 4
        }
    }

    fun buildAvailableQualities(details: VideoDetails): List<StreamSource> {
        val canMergeAudio = details.audioStreams.isNotEmpty()
        val byHeight = linkedMapOf<Int, StreamSource>()

        val candidates = buildList {
            if (canMergeAudio) addAll(details.videoOnlyStreams)
            addAll(details.progressiveVideoStreams)
        }

        for (source in candidates) {
            if (source.height <= 0) continue
            val existing = byHeight[source.height]
            if (existing == null || isBetterQualityCandidate(source, existing)) {
                byHeight[source.height] = source
            }
        }

        return byHeight.values.sortedByDescending { it.height }
    }

    private fun isBetterQualityCandidate(candidate: StreamSource, existing: StreamSource): Boolean {
        val candDelivery = deliveryScore(candidate.delivery)
        val existDelivery = deliveryScore(existing.delivery)
        if (candDelivery != existDelivery) return candDelivery > existDelivery

        val candCodec = codecScore(candidate)
        val existCodec = codecScore(existing)
        if (candCodec != existCodec) return candCodec > existCodec

        if (candidate.height > 720 && candidate.isVideoOnly != existing.isVideoOnly) {
            return candidate.isVideoOnly
        }
        if (candidate.fps != existing.fps) return candidate.fps > existing.fps
        return candidate.bitrate > existing.bitrate
    }

    fun pickDefaultQuality(qualities: List<StreamSource>, preferredHeight: Int): StreamSource? {
        if (qualities.isEmpty()) return null
        val exactOrLower = qualities.filter { it.height <= preferredHeight }.maxByOrNull { it.height }
        return exactOrLower ?: qualities.minByOrNull { abs(it.height - preferredHeight) }
    }

    fun buildFallbackPlan(
        details: VideoDetails,
        selectedQuality: StreamSource?,
        selectedAudioTrackId: String?,
        backgroundAudioOnly: Boolean
    ): List<PlaybackCandidate> {
        val candidates = mutableListOf<PlaybackCandidate>()
        val seenKeys = mutableSetOf<String>()

        fun addUnique(candidate: PlaybackCandidate, key: String) {
            if (seenKeys.add(key)) {
                candidates.add(candidate)
            }
        }

        val bestAudio = selectBestAudioStream(details.audioStreams, selectedAudioTrackId)
        val altAudio = bestAudio?.let { chosen ->
            details.audioStreams
                .filter { it.url != chosen.url && !isDubbedOrDescriptive(it) }
                .sortedWith(
                    compareByDescending<StreamSource> {
                        if (audioTrackKey(it) == audioTrackKey(chosen)) 1 else 0
                    }.thenByDescending { deliveryScore(it.delivery) }
                        .thenByDescending { it.bitrate }
                )
                .firstOrNull()
        }

        // Audio-only mode
        if (backgroundAudioOnly) {
            if (bestAudio != null) {
                addUnique(
                    PlaybackCandidate.SingleStream(bestAudio, "audio_${bestAudio.audioTrackType}_${bestAudio.delivery}"),
                    "single:${bestAudio.url}"
                )
            }
            if (altAudio != null) {
                addUnique(
                    PlaybackCandidate.SingleStream(altAudio, "audio_alt_${altAudio.delivery}"),
                    "single:${altAudio.url}"
                )
            }
            details.hlsUrl?.takeIf { it.isNotBlank() }?.let { url ->
                addUnique(PlaybackCandidate.HlsManifest(url), "hls:$url")
            }
            return candidates
        }

        // Live stream: prefer HLS manifest first
        if (details.isLive && !details.hlsUrl.isNullOrBlank()) {
            addUnique(PlaybackCandidate.HlsManifest(details.hlsUrl), "hls:${details.hlsUrl}")
        }

        // 1. Primary selected quality
        if (selectedQuality != null) {
            if (selectedQuality.isVideoOnly && bestAudio != null) {
                addUnique(
                    PlaybackCandidate.Merged(
                        video = selectedQuality,
                        audio = bestAudio,
                        label = "primary_${selectedQuality.qualityLabel}_${selectedQuality.codec ?: "v"}_${selectedQuality.delivery}_${bestAudio.audioTrackType}"
                    ),
                    "merged:${selectedQuality.url}|${bestAudio.url}"
                )
            } else if (!selectedQuality.isVideoOnly && !selectedQuality.isAudioOnly) {
                addUnique(
                    PlaybackCandidate.SingleStream(
                        stream = selectedQuality,
                        label = "primary_prog_${selectedQuality.qualityLabel}_${selectedQuality.delivery}"
                    ),
                    "single:${selectedQuality.url}"
                )
            }
        }

        // 2. Alternate video codec/delivery at same or closest resolution (hardware H.264/MP4 fallback)
        if (bestAudio != null && details.videoOnlyStreams.isNotEmpty()) {
            val targetHeight = selectedQuality?.height ?: 720
            val altVideo = details.videoOnlyStreams
                .filter { it.url != selectedQuality?.url }
                .sortedWith(
                    compareBy<StreamSource>(
                        { abs((it.height.takeIf { h -> h > 0 } ?: targetHeight) - targetHeight) },
                        { -deliveryScore(it.delivery) },
                        { -codecScore(it) },
                        { -it.bitrate }
                    )
                )
                .firstOrNull()

            if (altVideo != null) {
                addUnique(
                    PlaybackCandidate.Merged(
                        video = altVideo,
                        audio = bestAudio,
                        label = "alt_video_${altVideo.qualityLabel}_${altVideo.codec ?: "v"}_${altVideo.delivery}"
                    ),
                    "merged:${altVideo.url}|${bestAudio.url}"
                )
            }

            // Alternate audio stream variant with primary video if audio URL failed
            if (selectedQuality != null && selectedQuality.isVideoOnly && altAudio != null) {
                addUnique(
                    PlaybackCandidate.Merged(
                        video = selectedQuality,
                        audio = altAudio,
                        label = "alt_audio_${selectedQuality.qualityLabel}_${altAudio.delivery}"
                    ),
                    "merged:${selectedQuality.url}|${altAudio.url}"
                )
            }
        }

        // 3. Best progressive muxed stream (video + audio together — very reliable)
        details.progressiveVideoStreams
            .sortedWith(
                compareByDescending<StreamSource> { deliveryScore(it.delivery) }
                    .thenByDescending { codecScore(it) }
                    .thenByDescending { it.height }
            )
            .take(2)
            .forEach { prog ->
                addUnique(
                    PlaybackCandidate.SingleStream(prog, "prog_${prog.qualityLabel}_${prog.delivery}"),
                    "single:${prog.url}"
                )
            }

        // 4. HLS Manifest fallback
        details.hlsUrl?.takeIf { it.isNotBlank() }?.let { url ->
            addUnique(PlaybackCandidate.HlsManifest(url), "hls:$url")
        }

        // 5. DASH Manifest fallback
        details.dashMpdUrl?.takeIf { it.isNotBlank() }?.let { url ->
            addUnique(PlaybackCandidate.DashManifest(url), "dash:$url")
        }

        // 6. Last resort: audio only
        if (bestAudio != null) {
            addUnique(
                PlaybackCandidate.SingleStream(bestAudio, "last_resort_audio"),
                "single:${bestAudio.url}"
            )
        }

        return candidates
    }
}
