package com.cleantube.app.core.extractor

import com.cleantube.app.core.model.VideoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs

/**
 * Pure Kotlin anti-Shorts filter with zero Android framework dependencies.
 */
object ShortsFilter {

    const val DEFAULT_MAX_SHORT_DURATION_SECONDS = 60L

    private val SHORTS_PATH_REGEX = Regex("/shorts(?:/|\\?|#|$)", RegexOption.IGNORE_CASE)
    private val SHORTS_VIDEO_ID_REGEX = Regex("/shorts/([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)

    private val ALLOWED_CHANNEL_TABS: Set<String> = setOf(
        ChannelTabs.VIDEOS,
        ChannelTabs.LIVESTREAMS,
        ChannelTabs.PLAYLISTS
    )

    fun isShortUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return SHORTS_PATH_REGEX.containsMatchIn(url.trim())
    }

    fun extractVideoIdFromShortsUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val match = SHORTS_VIDEO_ID_REGEX.find(url.trim()) ?: return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    fun toStandardWatchUrl(videoId: String): String {
        return "https://www.youtube.com/watch?v=${videoId.trim()}"
    }

    fun isAllowedChannelTab(contentFilters: List<String>, url: String?): Boolean {
        if (isShortUrl(url)) return false
        if (contentFilters.any { it.equals(ChannelTabs.SHORTS, ignoreCase = true) }) {
            return false
        }
        return contentFilters.any { filter ->
            ALLOWED_CHANNEL_TABS.any { allowed -> allowed.equals(filter, ignoreCase = true) }
        }
    }

    fun shouldExcludeVideo(
        url: String?,
        isShortFormContent: Boolean,
        durationSeconds: Long,
        isLive: Boolean,
        strictShortDurationEnabled: Boolean,
        maxShortDurationSeconds: Long = DEFAULT_MAX_SHORT_DURATION_SECONDS
    ): Boolean {
        if (isShortUrl(url) || isShortFormContent) return true
        // Never exclude livestreams based on duration (often 0 or unknown).
        if (isLive) return false
        // Optional strict mode excludes short clips with duration in 1..maxShortDurationSeconds (default 60s).
        if (strictShortDurationEnabled && durationSeconds in 1L..maxShortDurationSeconds) {
            return true
        }
        return false
    }

    fun filterVideos(
        items: List<VideoItem>,
        strictShortDurationEnabled: Boolean,
        maxShortDurationSeconds: Long = DEFAULT_MAX_SHORT_DURATION_SECONDS
    ): List<VideoItem> {
        return items.filterNot { item ->
            shouldExcludeVideo(
                url = item.url,
                isShortFormContent = item.isShortFormContent,
                durationSeconds = item.durationSeconds,
                isLive = item.isLive,
                strictShortDurationEnabled = strictShortDurationEnabled,
                maxShortDurationSeconds = maxShortDurationSeconds
            )
        }
    }
}
