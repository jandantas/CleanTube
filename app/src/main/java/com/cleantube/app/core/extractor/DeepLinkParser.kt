package com.cleantube.app.core.extractor

import com.cleantube.app.core.model.DeepLinkTarget
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin YouTube deep-link parser using java.net.URI (no android.net.Uri dependency).
 */
object DeepLinkParser {

    fun parse(rawUrl: String?): DeepLinkTarget {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return DeepLinkTarget.Unknown

        val candidate = if (!trimmed.contains("://")) {
            "https://$trimmed"
        } else {
            trimmed
        }

        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return DeepLinkTarget.Unknown
        }

        val scheme = uri.scheme?.lowercase() ?: return DeepLinkTarget.Unknown
        if (scheme != "http" && scheme != "https") return DeepLinkTarget.Unknown

        val host = uri.host?.lowercase() ?: return DeepLinkTarget.Unknown
        val path = uri.path.orEmpty()
        val segments = path.split('/').filter { it.isNotBlank() }
        val queryParams = parseQueryParams(uri.rawQuery)

        if (isYoutuBeHost(host)) {
            val videoId = segments.firstOrNull()?.takeIf { it.isNotBlank() }
            return if (videoId != null) {
                DeepLinkTarget.Video(
                    videoId = videoId,
                    url = ShortsFilter.toStandardWatchUrl(videoId),
                    wasShortUrl = false
                )
            } else {
                DeepLinkTarget.Unknown
            }
        }

        if (!isYouTubeHost(host)) return DeepLinkTarget.Unknown

        // Shorts URL -> normalize to standard horizontal watch URL and flag wasShortUrl = true.
        val shortId = ShortsFilter.extractVideoIdFromShortsUrl(candidate)
        if (shortId != null) {
            return DeepLinkTarget.Video(
                videoId = shortId,
                url = ShortsFilter.toStandardWatchUrl(shortId),
                wasShortUrl = true
            )
        }

        val first = segments.firstOrNull()
        return when {
            first.equals("watch", ignoreCase = true) -> {
                val videoId = queryParams["v"]?.takeIf { it.isNotBlank() }
                if (videoId != null) {
                    DeepLinkTarget.Video(
                        videoId = videoId,
                        url = ShortsFilter.toStandardWatchUrl(videoId),
                        wasShortUrl = false
                    )
                } else {
                    DeepLinkTarget.Unknown
                }
            }

            first.equals("live", ignoreCase = true) || first.equals("embed", ignoreCase = true) -> {
                val videoId = segments.getOrNull(1)?.takeIf { it.isNotBlank() }
                if (videoId != null) {
                    DeepLinkTarget.Video(
                        videoId = videoId,
                        url = ShortsFilter.toStandardWatchUrl(videoId),
                        wasShortUrl = false
                    )
                } else {
                    DeepLinkTarget.Unknown
                }
            }

            first.equals("playlist", ignoreCase = true) -> {
                val listId = queryParams["list"]?.takeIf { it.isNotBlank() }
                if (listId != null) {
                    DeepLinkTarget.Playlist(
                        url = "https://www.youtube.com/playlist?list=$listId"
                    )
                } else {
                    DeepLinkTarget.Unknown
                }
            }

            first != null && first.startsWith("@") && first.length > 1 -> {
                DeepLinkTarget.Channel(url = "https://www.youtube.com/$first")
            }

            first.equals("channel", ignoreCase = true) -> {
                val channelId = segments.getOrNull(1)?.takeIf { it.isNotBlank() }
                if (channelId != null) {
                    DeepLinkTarget.Channel(url = "https://www.youtube.com/channel/$channelId")
                } else {
                    DeepLinkTarget.Unknown
                }
            }

            first.equals("c", ignoreCase = true) -> {
                val customName = segments.getOrNull(1)?.takeIf { it.isNotBlank() }
                if (customName != null) {
                    DeepLinkTarget.Channel(url = "https://www.youtube.com/c/$customName")
                } else {
                    DeepLinkTarget.Unknown
                }
            }

            first.equals("user", ignoreCase = true) -> {
                val username = segments.getOrNull(1)?.takeIf { it.isNotBlank() }
                if (username != null) {
                    DeepLinkTarget.Channel(url = "https://www.youtube.com/user/$username")
                } else {
                    DeepLinkTarget.Unknown
                }
            }

            else -> DeepLinkTarget.Unknown
        }
    }

    private fun isYouTubeHost(host: String): Boolean {
        return host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtube-nocookie.com"
    }

    private fun isYoutuBeHost(host: String): Boolean {
        return host == "youtu.be" || host == "www.youtu.be"
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx <= 0) return@forEach
            val key = decode(pair.substring(0, idx))
            val value = decode(pair.substring(idx + 1))
            if (key.isNotBlank() && !result.containsKey(key)) {
                result[key] = value
            }
        }
        return result
    }

    private fun decode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}
