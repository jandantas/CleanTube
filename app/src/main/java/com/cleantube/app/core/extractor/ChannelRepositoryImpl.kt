package com.cleantube.app.core.extractor

import com.cleantube.app.core.domain.ChannelRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.model.ChannelDetails
import com.cleantube.app.core.model.ChannelTabType
import com.cleantube.app.core.model.PagedResult
import com.cleantube.app.core.model.PlaylistSummary
import com.cleantube.app.core.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChannelRepositoryImpl @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val pageTokenStore: PageTokenStore
) : ChannelRepository {

    override suspend fun getChannelDetails(channelUrl: String): Result<ChannelDetails> =
        withContext(Dispatchers.IO) {
            try {
                val info = ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
                val allowedTabs = extractAllowedTabHandlers(info)

                val tabTokens = linkedMapOf<ChannelTabType, String>()
                val availableTabs = mutableListOf(ChannelTabType.HOME)

                allowedTabs.forEach { (tabType, handler) ->
                    val token = pageTokenStore.putTabHandler(handler)
                    tabTokens[tabType] = token
                    if (tabType !in availableTabs) {
                        availableTabs.add(tabType)
                    }
                }

                Result.success(
                    NewPipeMappers.toChannelDetails(
                        info = info,
                        availableTabs = availableTabs,
                        tabTokens = tabTokens
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    override suspend fun getChannelTabContent(
        channelUrl: String,
        tab: ChannelTabType,
        tabToken: String?,
        pageToken: String?
    ): Result<PagedResult<Any>> = withContext(Dispatchers.IO) {
        try {
            val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled

            if (tab == ChannelTabType.HOME) {
                val info = ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
                val fallbackAvatar = NewPipeMappers.pickBestImageUrl(info.avatars)
                val fallbackChannelUrl = info.url?.takeIf { it.isNotBlank() } ?: channelUrl
                return@withContext loadHomeCuratedPreview(
                    info = info,
                    fallbackAvatarUrl = fallbackAvatar,
                    fallbackChannelUrl = fallbackChannelUrl,
                    strictDuration = strictDuration
                )
            }

            if (pageToken != null) {
                val stored = pageTokenStore.getPage(pageToken)
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))
                val handler = stored.listLinkHandler
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))

                // Defense-in-depth: never paginate a Shorts tab.
                if (!ShortsFilter.isAllowedChannelTab(handler.contentFilters, handler.url)) {
                    return@withContext Result.success(PagedResult(emptyList(), null))
                }

                val morePage = ChannelTabInfo.getMoreItems(ServiceList.YouTube, handler, stored.page)
                val mappedItems = mapTabItems(tab, morePage.items, strictDuration, null, channelUrl)
                val nextToken = if (morePage.hasNextPage()) {
                    pageTokenStore.putPage(page = morePage.nextPage, listLinkHandler = handler)
                } else {
                    null
                }
                return@withContext Result.success(PagedResult(mappedItems, nextToken))
            }

            val handler = resolveTabHandler(channelUrl, tab, tabToken)
                ?: return@withContext Result.success(PagedResult(emptyList(), null))

            // Strictly block ChannelTabs.SHORTS or any /shorts URL.
            if (!ShortsFilter.isAllowedChannelTab(handler.contentFilters, handler.url)) {
                return@withContext Result.success(PagedResult(emptyList(), null))
            }

            val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, handler)
            val fallbackAvatar = runCatching {
                NewPipeMappers.pickBestImageUrl(ChannelInfo.getInfo(ServiceList.YouTube, channelUrl).avatars)
            }.getOrNull()
            val mappedItems = mapTabItems(tab, tabInfo.relatedItems, strictDuration, fallbackAvatar, channelUrl)
            val nextToken = if (tabInfo.hasNextPage()) {
                pageTokenStore.putPage(page = tabInfo.nextPage, listLinkHandler = handler)
            } else {
                null
            }

            Result.success(PagedResult(mappedItems, nextToken))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun getChannelLatestVideos(
        channelUrl: String,
        includeLives: Boolean
    ): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        try {
            val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled
            val info = ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
            val allowedTabs = extractAllowedTabHandlers(info)

            val collected = mutableListOf<VideoItem>()

            allowedTabs[ChannelTabType.VIDEOS]?.let { videosHandler ->
                runCatching {
                    val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, videosHandler)
                    tabInfo.relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .map { NewPipeMappers.toVideoItem(it) }
                }.onSuccess { collected.addAll(it) }
            }

            if (includeLives) {
                allowedTabs[ChannelTabType.LIVESTREAMS]?.let { liveHandler ->
                    runCatching {
                        val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, liveHandler)
                        tabInfo.relatedItems
                            .filterIsInstance<StreamInfoItem>()
                            .map { NewPipeMappers.toVideoItem(it) }
                    }.onSuccess { collected.addAll(it) }
                }
            }

            val filtered = ShortsFilter.filterVideos(collected, strictDuration)
                .distinctBy { it.id }
                .sortedWith(
                    compareByDescending<VideoItem> { it.isLive }
                        .thenByDescending { it.uploadedAtEpochMillis ?: Long.MIN_VALUE }
                )

            Result.success(filtered)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun loadHomeCuratedPreview(
        info: ChannelInfo,
        fallbackAvatarUrl: String?,
        fallbackChannelUrl: String,
        strictDuration: Boolean
    ): Result<PagedResult<Any>> {
        val allowedTabs = extractAllowedTabHandlers(info)
        val combined = mutableListOf<Any>()

        allowedTabs[ChannelTabType.LIVESTREAMS]?.let { liveHandler ->
            runCatching {
                val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, liveHandler)
                val liveVideos = tabInfo.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .map { backfillChannelInfo(NewPipeMappers.toVideoItem(it), fallbackAvatarUrl, fallbackChannelUrl) }
                ShortsFilter.filterVideos(liveVideos, strictDuration)
                    .filter { it.isLive }
                    .take(4)
            }.onSuccess { combined.addAll(it) }
        }

        allowedTabs[ChannelTabType.VIDEOS]?.let { videosHandler ->
            runCatching {
                val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, videosHandler)
                val videos = tabInfo.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .map { backfillChannelInfo(NewPipeMappers.toVideoItem(it), fallbackAvatarUrl, fallbackChannelUrl) }
                ShortsFilter.filterVideos(videos, strictDuration)
                    .take(12)
            }.onSuccess { combined.addAll(it) }
        }

        allowedTabs[ChannelTabType.PLAYLISTS]?.let { playlistsHandler ->
            runCatching {
                val tabInfo = ChannelTabInfo.getInfo(ServiceList.YouTube, playlistsHandler)
                tabInfo.relatedItems
                    .filterIsInstance<PlaylistInfoItem>()
                    .map { NewPipeMappers.toPlaylistSummary(it) }
                    .take(6)
            }.onSuccess { combined.addAll(it) }
        }

        return Result.success(PagedResult(items = combined, nextPageToken = null))
    }

    private fun backfillChannelInfo(
        video: VideoItem,
        fallbackAvatarUrl: String?,
        fallbackChannelUrl: String
    ): VideoItem {
        return video.copy(
            channelAvatarUrl = video.channelAvatarUrl?.takeIf { it.isNotBlank() } ?: fallbackAvatarUrl,
            channelUrl = video.channelUrl.ifBlank { fallbackChannelUrl }
        )
    }

    private fun resolveTabHandler(
        channelUrl: String,
        tab: ChannelTabType,
        tabToken: String?
    ): ListLinkHandler? {
        val cached = pageTokenStore.getTabHandler(tabToken)
        if (cached != null && ShortsFilter.isAllowedChannelTab(cached.contentFilters, cached.url)) {
            return cached
        }
        val info = ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
        return extractAllowedTabHandlers(info)[tab]
    }

    private fun extractAllowedTabHandlers(info: ChannelInfo): Map<ChannelTabType, ListLinkHandler> {
        val result = linkedMapOf<ChannelTabType, ListLinkHandler>()
        info.tabs.orEmpty().forEach { handler ->
            val filters = handler.contentFilters.orEmpty()
            if (!ShortsFilter.isAllowedChannelTab(filters, handler.url)) {
                return@forEach
            }
            val mappedType = when {
                filters.any { it.equals(ChannelTabs.VIDEOS, ignoreCase = true) } -> ChannelTabType.VIDEOS
                filters.any { it.equals(ChannelTabs.LIVESTREAMS, ignoreCase = true) } -> ChannelTabType.LIVESTREAMS
                filters.any { it.equals(ChannelTabs.PLAYLISTS, ignoreCase = true) } -> ChannelTabType.PLAYLISTS
                else -> null
            }
            if (mappedType != null && !result.containsKey(mappedType)) {
                result[mappedType] = handler
            }
        }
        return result
    }

    private fun mapTabItems(
        tab: ChannelTabType,
        items: List<InfoItem>,
        strictDuration: Boolean,
        fallbackAvatarUrl: String? = null,
        fallbackChannelUrl: String = ""
    ): List<Any> {
        return when (tab) {
            ChannelTabType.PLAYLISTS -> {
                items.filterIsInstance<PlaylistInfoItem>()
                    .map<PlaylistInfoItem, PlaylistSummary> { NewPipeMappers.toPlaylistSummary(it) }
            }
            ChannelTabType.VIDEOS,
            ChannelTabType.LIVESTREAMS -> {
                val videos = items.filterIsInstance<StreamInfoItem>()
                    .map { backfillChannelInfo(NewPipeMappers.toVideoItem(it), fallbackAvatarUrl, fallbackChannelUrl) }
                ShortsFilter.filterVideos(videos, strictDuration)
                    .distinctBy { it.id }
            }
            ChannelTabType.HOME -> emptyList()
        }
    }
}
