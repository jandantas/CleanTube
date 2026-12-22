package com.cleantube.app.core.extractor

import com.cleantube.app.core.auth.InnerTubeClient
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.ChannelRepository
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.domain.VideoRepository
import com.cleantube.app.core.model.CommentItem
import com.cleantube.app.core.model.HomeCategory
import com.cleantube.app.core.model.PagedResult
import com.cleantube.app.core.model.VideoDetails
import com.cleantube.app.core.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VideoRepositoryImpl @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val channelRepository: ChannelRepository,
    private val authRepository: AuthRepository,
    private val innerTubeClient: InnerTubeClient,
    private val pageTokenStore: PageTokenStore
) : VideoRepository {

    override suspend fun getHomeFeed(
        category: HomeCategory,
        pageToken: String?,
        subscribedChannelUrls: List<String>,
        forceRefresh: Boolean,
        excludeVideoIds: Set<String>,
        refreshContinuationToken: String?
    ): Result<PagedResult<VideoItem>> = withContext(Dispatchers.IO) {
        try {
            val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled

            if (category == HomeCategory.ALL) {
                return@withContext loadAllHomeFeed(
                    pageToken = pageToken,
                    subscribedChannelUrls = subscribedChannelUrls,
                    strictDuration = strictDuration,
                    forceRefresh = forceRefresh,
                    excludeVideoIds = excludeVideoIds,
                    refreshContinuationToken = refreshContinuationToken
                )
            }

            val query = category.queryHint.orEmpty()
            if (pageToken != null) {
                val stored = pageTokenStore.getPage(pageToken)
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))
                val handler = stored.searchQueryHandler
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))

                val morePage = SearchInfo.getMoreItems(ServiceList.YouTube, handler, stored.page)
                val mapped = morePage.items
                    .filterIsInstance<StreamInfoItem>()
                    .map { NewPipeMappers.toVideoItem(it) }
                val filtered = ShortsFilter.filterVideos(mapped, strictDuration)
                    .distinctBy { it.id }
                    .let { list ->
                        if (category == HomeCategory.LIVE) list.sortedByDescending { it.isLive } else list
                    }
                val nextToken = if (morePage.hasNextPage()) {
                    pageTokenStore.putPage(page = morePage.nextPage, searchQueryHandler = handler)
                } else {
                    null
                }
                return@withContext Result.success(PagedResult(filtered, nextToken))
            }

            val queryHandler = ServiceList.YouTube.searchQHFactory.fromQuery(
                query,
                listOf(YoutubeSearchQueryHandlerFactory.VIDEOS),
                ""
            )
            val searchInfo = SearchInfo.getInfo(ServiceList.YouTube, queryHandler)
            val mapped = searchInfo.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { NewPipeMappers.toVideoItem(it) }
            val filtered = ShortsFilter.filterVideos(mapped, strictDuration)
                .distinctBy { it.id }
                .let { list ->
                    if (category == HomeCategory.LIVE) list.sortedByDescending { it.isLive } else list
                }
            val nextToken = if (searchInfo.hasNextPage()) {
                pageTokenStore.putPage(page = searchInfo.nextPage, searchQueryHandler = queryHandler)
            } else {
                null
            }
            Result.success(PagedResult(filtered, nextToken))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun loadAllHomeFeed(
        pageToken: String?,
        subscribedChannelUrls: List<String>,
        strictDuration: Boolean,
        forceRefresh: Boolean,
        excludeVideoIds: Set<String>,
        refreshContinuationToken: String?
    ): Result<PagedResult<VideoItem>> {
        val kioskList = ServiceList.YouTube.kioskList
        val cookie = authRepository.getCookieHeader()

        if (pageToken != null) {
            if (pageToken.startsWith(INNERTUBE_TOKEN_PREFIX) && cookie != null) {
                val continuation = pageToken.removePrefix(INNERTUBE_TOKEN_PREFIX)
                val authPage = innerTubeClient.fetchHomeFeed(
                    cookie = cookie,
                    continuation = continuation,
                    strictShortDurationEnabled = strictDuration
                ).getOrNull()
                if (authPage != null) {
                    return Result.success(
                        authPage.copy(
                            nextPageToken = authPage.nextPageToken?.let { "$INNERTUBE_TOKEN_PREFIX$it" }
                        )
                    )
                }
            }

            val stored = pageTokenStore.getPage(pageToken)
                ?: return Result.success(PagedResult(emptyList(), null))

            val fallbackHandler = stored.searchQueryHandler
            if (fallbackHandler != null) {
                val morePage = SearchInfo.getMoreItems(ServiceList.YouTube, fallbackHandler, stored.page)
                val mapped = morePage.items
                    .filterIsInstance<StreamInfoItem>()
                    .map { NewPipeMappers.toVideoItem(it) }
                val filtered = ShortsFilter.filterVideos(mapped, strictDuration).distinctBy { it.id }
                val nextToken = if (morePage.hasNextPage()) {
                    pageTokenStore.putPage(page = morePage.nextPage, searchQueryHandler = fallbackHandler)
                } else {
                    null
                }
                return Result.success(PagedResult(filtered, nextToken))
            }

            val kioskUrl = stored.kioskId
                ?: return Result.success(PagedResult(emptyList(), null))
            val morePage = KioskInfo.getMoreItems(ServiceList.YouTube, kioskUrl, stored.page)
            val mapped = morePage.items
                .filterIsInstance<StreamInfoItem>()
                .map { NewPipeMappers.toVideoItem(it) }
            val filtered = ShortsFilter.filterVideos(mapped, strictDuration).distinctBy { it.id }
            val nextToken = if (morePage.hasNextPage()) {
                pageTokenStore.putPage(page = morePage.nextPage, kioskId = kioskUrl)
            } else {
                null
            }
            return Result.success(PagedResult(filtered, nextToken))
        }

        // Personalized ad-free & Shorts-free Home feed when signed in
        if (cookie != null) {
            val authFeed = innerTubeClient.fetchHomeFeed(
                cookie = cookie,
                continuation = null,
                strictShortDurationEnabled = strictDuration,
                forceRefresh = forceRefresh
            ).getOrNull()
            if (authFeed != null && authFeed.items.isNotEmpty()) {
                if (!forceRefresh || excludeVideoIds.isEmpty()) {
                    return Result.success(
                        authFeed.copy(
                            nextPageToken = authFeed.nextPageToken?.let { "$INNERTUBE_TOKEN_PREFIX$it" }
                        )
                    )
                }

                // Partition fresh unseen recommendations vs already-shown items
                val freshItems = LinkedHashMap<String, VideoItem>()
                val seenItems = LinkedHashMap<String, VideoItem>()
                authFeed.items.forEach { item ->
                    if (item.id !in excludeVideoIds) freshItems[item.id] = item
                    else seenItems[item.id] = item
                }

                var latestCont = authFeed.nextPageToken
                // If YouTube returned mostly already-seen videos, advance up to 2 continuation pages
                var nextContToTry = refreshContinuationToken
                    ?.takeIf { it.startsWith(INNERTUBE_TOKEN_PREFIX) }
                    ?.removePrefix(INNERTUBE_TOKEN_PREFIX)
                    ?: latestCont

                var hops = 0
                while (freshItems.size < MIN_FRESH_REFRESH_ITEMS && !nextContToTry.isNullOrBlank() && hops < MAX_REFRESH_CONT_HOPS) {
                    hops++
                    val contPage = innerTubeClient.fetchHomeFeed(
                        cookie = cookie,
                        continuation = nextContToTry,
                        strictShortDurationEnabled = strictDuration,
                        forceRefresh = true
                    ).getOrNull() ?: break

                    contPage.items.forEach { item ->
                        if (item.id !in excludeVideoIds) freshItems[item.id] = item
                        else if (!seenItems.containsKey(item.id)) seenItems[item.id] = item
                    }
                    latestCont = contPage.nextPageToken
                    nextContToTry = contPage.nextPageToken
                }

                val combined = if (freshItems.isNotEmpty()) {
                    freshItems.values.toList()
                } else {
                    (freshItems.values + seenItems.values).toList()
                }
                return Result.success(
                    PagedResult(
                        items = combined,
                        nextPageToken = latestCont?.let { "$INNERTUBE_TOKEN_PREFIX$it" }
                    )
                )
            }
        }

        val kioskResult = runCatching {
            val kioskUrl = resolveDefaultKioskUrl(kioskList)
            val kioskInfo = KioskInfo.getInfo(ServiceList.YouTube, kioskUrl)
            val items = kioskInfo.relatedItems
                .orEmpty()
                .map { NewPipeMappers.toVideoItem(it) }
            val filteredItems = ShortsFilter.filterVideos(items, strictDuration).distinctBy { it.id }
            val token = if (kioskInfo.hasNextPage()) {
                pageTokenStore.putPage(page = kioskInfo.nextPage, kioskId = kioskInfo.url ?: kioskUrl)
            } else {
                null
            }
            filteredItems to token
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
        }

        var discoveryVideos: List<VideoItem> = emptyList()
        var nextToken: String? = null

        val kioskPair = kioskResult.getOrNull()
        if (kioskPair != null && kioskPair.first.isNotEmpty()) {
            discoveryVideos = kioskPair.first
            nextToken = kioskPair.second
        } else {
            // Fallback to pt-BR trending video search if kiosk is unavailable or empty after filtering
            val queryHandler = ServiceList.YouTube.searchQHFactory.fromQuery(
                FALLBACK_HOME_QUERY,
                listOf(YoutubeSearchQueryHandlerFactory.VIDEOS),
                ""
            )
            val searchInfo = SearchInfo.getInfo(ServiceList.YouTube, queryHandler)
            val mapped = searchInfo.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { NewPipeMappers.toVideoItem(it) }
            discoveryVideos = ShortsFilter.filterVideos(mapped, strictDuration).distinctBy { it.id }
            nextToken = if (searchInfo.hasNextPage()) {
                pageTokenStore.putPage(page = searchInfo.nextPage, searchQueryHandler = queryHandler)
            } else {
                null
            }
        }

        val subscribedVideos = if (subscribedChannelUrls.isNotEmpty()) {
            coroutineScope {
                subscribedChannelUrls
                    .distinct()
                    .take(MAX_HOME_SUBSCRIPTION_CHANNELS)
                    .map { url ->
                        async {
                            channelRepository.getChannelLatestVideos(url, includeLives = true)
                                .getOrDefault(emptyList())
                                .take(MAX_VIDEOS_PER_HOME_SUBSCRIPTION)
                        }
                    }
                    .awaitAll()
                    .flatten()
            }
        } else {
            emptyList()
        }

        val merged = mergeFeedLists(subscribedVideos, discoveryVideos)
        val filtered = ShortsFilter.filterVideos(merged, strictDuration).distinctBy { it.id }
        return Result.success(PagedResult(filtered, nextToken))
    }

    private fun resolveDefaultKioskUrl(kioskList: org.schabi.newpipe.extractor.kiosk.KioskList): String {
        runCatching { kioskList.defaultKioskExtractor.url }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
            return it
        }
        val kioskId = kioskList.defaultKioskId ?: FALLBACK_KIOSK_ID
        val factory = kioskList.getListLinkHandlerFactoryByType(kioskId)
        return factory.fromId(kioskId).url
    }

    private fun mergeFeedLists(
        primary: List<VideoItem>,
        secondary: List<VideoItem>
    ): List<VideoItem> {
        if (primary.isEmpty()) return secondary
        if (secondary.isEmpty()) return primary
        val result = mutableListOf<VideoItem>()
        var pIdx = 0
        var sIdx = 0
        while (pIdx < primary.size || sIdx < secondary.size) {
            if (pIdx < primary.size) {
                result.add(primary[pIdx++])
            }
            repeat(2) {
                if (sIdx < secondary.size) {
                    result.add(secondary[sIdx++])
                }
            }
        }
        return result
    }

    override suspend fun getVideoDetails(videoUrl: String): Result<VideoDetails> =
        withContext(Dispatchers.IO) {
            try {
                val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled
                val normalizedUrl = normalizeVideoUrl(videoUrl)
                val info = StreamInfo.getInfo(ServiceList.YouTube, normalizedUrl)
                Result.success(
                    NewPipeMappers.toVideoDetails(
                        info = info,
                        strictShortDurationEnabled = strictDuration
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    override suspend fun getComments(
        videoUrl: String,
        pageToken: String?
    ): Result<PagedResult<CommentItem>> = withContext(Dispatchers.IO) {
        try {
            val normalizedUrl = normalizeVideoUrl(videoUrl)

            if (pageToken != null) {
                val stored = pageTokenStore.getPage(pageToken)
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))
                val targetUrl = stored.url ?: normalizedUrl
                val morePage = CommentsInfo.getMoreItems(ServiceList.YouTube, targetUrl, stored.page)
                val items = morePage.items.map { item ->
                    val replyToken = item.replies?.let { repliesPage ->
                        pageTokenStore.putPage(page = repliesPage, url = targetUrl)
                    }
                    NewPipeMappers.toCommentItem(item, replyToken)
                }
                val nextToken = if (morePage.hasNextPage()) {
                    pageTokenStore.putPage(page = morePage.nextPage, url = targetUrl)
                } else {
                    null
                }
                return@withContext Result.success(PagedResult(items, nextToken))
            }

            val commentsInfo = CommentsInfo.getInfo(ServiceList.YouTube, normalizedUrl)
            if (commentsInfo.isCommentsDisabled) {
                return@withContext Result.success(PagedResult(emptyList(), null, totalCount = 0L))
            }

            val items = commentsInfo.relatedItems.orEmpty().map { item ->
                val replyToken = item.replies?.let { repliesPage ->
                    pageTokenStore.putPage(page = repliesPage, url = normalizedUrl)
                }
                NewPipeMappers.toCommentItem(item, replyToken)
            }
            val nextToken = if (commentsInfo.hasNextPage()) {
                pageTokenStore.putPage(page = commentsInfo.nextPage, url = normalizedUrl)
            } else {
                null
            }
            Result.success(
                PagedResult(
                    items = items,
                    nextPageToken = nextToken,
                    totalCount = commentsInfo.commentsCount.toLong()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun getCommentReplies(
        videoUrl: String,
        repliesPageToken: String
    ): Result<PagedResult<CommentItem>> = withContext(Dispatchers.IO) {
        try {
            val stored = pageTokenStore.getPage(repliesPageToken)
                ?: return@withContext Result.success(PagedResult(emptyList(), null))
            val targetUrl = stored.url ?: normalizeVideoUrl(videoUrl)
            val morePage = CommentsInfo.getMoreItems(ServiceList.YouTube, targetUrl, stored.page)
            val items = morePage.items.map { item ->
                val nestedReplyToken = item.replies?.let { repliesPage ->
                    pageTokenStore.putPage(page = repliesPage, url = targetUrl)
                }
                NewPipeMappers.toCommentItem(item, nestedReplyToken)
            }
            val nextToken = if (morePage.hasNextPage()) {
                pageTokenStore.putPage(page = morePage.nextPage, url = targetUrl)
            } else {
                null
            }
            Result.success(PagedResult(items, nextToken))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun getNotificationVideos(
        subscribedChannelUrls: List<String>
    ): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        try {
            if (subscribedChannelUrls.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled
            val semaphore = Semaphore(MAX_CONCURRENT_CHANNEL_FETCHES)

            val allVideos = coroutineScope {
                subscribedChannelUrls
                    .distinct()
                    .map { channelUrl ->
                        async {
                            semaphore.withPermit {
                                channelRepository.getChannelLatestVideos(
                                    channelUrl = channelUrl,
                                    includeLives = true
                                ).getOrDefault(emptyList()).take(MAX_NOTIFICATION_VIDEOS_PER_CHANNEL)
                            }
                        }
                    }
                    .awaitAll()
                    .flatten()
            }

            val filtered = ShortsFilter.filterVideos(allVideos, strictDuration)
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

    private fun normalizeVideoUrl(rawUrl: String): String {
        val shortId = ShortsFilter.extractVideoIdFromShortsUrl(rawUrl)
        if (shortId != null) {
            return ShortsFilter.toStandardWatchUrl(shortId)
        }
        return when (val parsed = DeepLinkParser.parse(rawUrl)) {
            is com.cleantube.app.core.model.DeepLinkTarget.Video -> parsed.url
            else -> rawUrl
        }
    }

    companion object {
        private const val INNERTUBE_TOKEN_PREFIX = "it:"
        private const val MIN_FRESH_REFRESH_ITEMS = 10
        private const val MAX_REFRESH_CONT_HOPS = 2
        private const val FALLBACK_KIOSK_ID = "Trending"
        private const val FALLBACK_HOME_QUERY = "em alta brasil"
        private const val MAX_HOME_SUBSCRIPTION_CHANNELS = 3
        private const val MAX_VIDEOS_PER_HOME_SUBSCRIPTION = 3
        private const val MAX_CONCURRENT_CHANNEL_FETCHES = 3
        private const val MAX_NOTIFICATION_VIDEOS_PER_CHANNEL = 5
    }
}
