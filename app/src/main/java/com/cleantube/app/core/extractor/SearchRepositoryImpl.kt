package com.cleantube.app.core.extractor

import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.domain.SearchRepository
import com.cleantube.app.core.model.DurationFilter
import com.cleantube.app.core.model.PagedResult
import com.cleantube.app.core.model.SearchFilter
import com.cleantube.app.core.model.SearchResultItem
import com.cleantube.app.core.model.SortByFilter
import com.cleantube.app.core.model.UploadDateFilter
import com.cleantube.app.core.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchRepositoryImpl @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val pageTokenStore: PageTokenStore
) : SearchRepository {

    override suspend fun search(
        query: String,
        filter: SearchFilter,
        pageToken: String?
    ): Result<PagedResult<SearchResultItem>> = withContext(Dispatchers.IO) {
        try {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.success(PagedResult(emptyList(), null))
            }

            val strictDuration = preferencesRepository.settings.first().strictShortDurationFilterEnabled

            if (pageToken != null) {
                val stored = pageTokenStore.getPage(pageToken)
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))
                val handler = stored.searchQueryHandler
                    ?: return@withContext Result.success(PagedResult(emptyList(), null))

                val morePage = SearchInfo.getMoreItems(ServiceList.YouTube, handler, stored.page)
                val results = mapAndFilterResults(
                    rawItems = morePage.items,
                    filter = filter,
                    strictDuration = strictDuration
                )
                val nextToken = if (morePage.hasNextPage()) {
                    pageTokenStore.putPage(page = morePage.nextPage, searchQueryHandler = handler)
                } else {
                    null
                }
                return@withContext Result.success(PagedResult(results, nextToken))
            }

            val contentFilters = NewPipeMappers.toNewPipeContentFilters(filter)
            val sortFilter = NewPipeMappers.toNewPipeSortFilter(filter)
            val queryHandler = ServiceList.YouTube.searchQHFactory.fromQuery(
                trimmed,
                contentFilters,
                sortFilter
            )
            val searchInfo = SearchInfo.getInfo(ServiceList.YouTube, queryHandler)
            val results = mapAndFilterResults(
                rawItems = searchInfo.relatedItems.orEmpty(),
                filter = filter,
                strictDuration = strictDuration
            )
            val nextToken = if (searchInfo.hasNextPage()) {
                pageTokenStore.putPage(page = searchInfo.nextPage, searchQueryHandler = queryHandler)
            } else {
                null
            }

            Result.success(PagedResult(results, nextToken))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun getSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val trimmed = query.trim()
                if (trimmed.isEmpty()) {
                    return@withContext Result.success(emptyList())
                }
                val suggestions = ServiceList.YouTube.suggestionExtractor.suggestionList(trimmed)
                Result.success(suggestions.orEmpty().filter { it.isNotBlank() }.distinct())
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    private fun mapAndFilterResults(
        rawItems: List<InfoItem>,
        filter: SearchFilter,
        strictDuration: Boolean
    ): List<SearchResultItem> {
        val mapped = rawItems.mapNotNull { item ->
            when (item) {
                is StreamInfoItem -> {
                    val video = NewPipeMappers.toVideoItem(item)
                    if (shouldExcludeSearchVideo(video, filter, strictDuration)) {
                        null
                    } else {
                        SearchResultItem.Video(video)
                    }
                }
                is ChannelInfoItem -> {
                    SearchResultItem.Channel(NewPipeMappers.toChannelSummary(item))
                }
                is PlaylistInfoItem -> {
                    SearchResultItem.Playlist(NewPipeMappers.toPlaylistSummary(item))
                }
                else -> null
            }
        }

        return applyClientSort(mapped, filter.sortBy)
    }

    private fun shouldExcludeSearchVideo(
        video: VideoItem,
        filter: SearchFilter,
        strictDuration: Boolean
    ): Boolean {
        if (ShortsFilter.shouldExcludeVideo(
                url = video.url,
                isShortFormContent = video.isShortFormContent,
                durationSeconds = video.durationSeconds,
                isLive = video.isLive,
                strictShortDurationEnabled = strictDuration
            )
        ) {
            return true
        }

        if (!matchesDurationFilter(video, filter.duration)) {
            return true
        }

        if (!matchesUploadDateFilter(video, filter.uploadDate)) {
            return true
        }

        return false
    }

    private fun matchesDurationFilter(video: VideoItem, durationFilter: DurationFilter): Boolean {
        return when (durationFilter) {
            DurationFilter.ANY -> true
            DurationFilter.MEDIUM -> video.durationSeconds in MEDIUM_MIN_SECONDS..MEDIUM_MAX_SECONDS
            DurationFilter.LONG -> video.durationSeconds > MEDIUM_MAX_SECONDS
        }
    }

    private fun matchesUploadDateFilter(video: VideoItem, uploadDateFilter: UploadDateFilter): Boolean {
        if (uploadDateFilter == UploadDateFilter.ANY) return true
        val epochMillis = video.uploadedAtEpochMillis ?: return true
        val elapsed = Duration.between(Instant.ofEpochMilli(epochMillis), Instant.now())
        if (elapsed.isNegative) return true

        val maxDuration = when (uploadDateFilter) {
            UploadDateFilter.ANY -> return true
            UploadDateFilter.LAST_HOUR -> Duration.ofHours(1)
            UploadDateFilter.TODAY -> Duration.ofDays(1)
            UploadDateFilter.THIS_WEEK -> Duration.ofDays(7)
            UploadDateFilter.THIS_MONTH -> Duration.ofDays(31)
            UploadDateFilter.THIS_YEAR -> Duration.ofDays(365)
        }
        return elapsed <= maxDuration
    }

    private fun applyClientSort(
        items: List<SearchResultItem>,
        sortBy: SortByFilter
    ): List<SearchResultItem> {
        return when (sortBy) {
            SortByFilter.RELEVANCE,
            SortByFilter.RATING -> items
            SortByFilter.UPLOAD_DATE -> items.sortedByDescending { item ->
                when (item) {
                    is SearchResultItem.Video -> item.item.uploadedAtEpochMillis ?: Long.MIN_VALUE
                    else -> Long.MIN_VALUE
                }
            }
            SortByFilter.VIEW_COUNT -> items.sortedByDescending { item ->
                when (item) {
                    is SearchResultItem.Video -> item.item.viewCount
                    else -> Long.MIN_VALUE
                }
            }
        }
    }

    companion object {
        private const val MEDIUM_MIN_SECONDS = 4L * 60L
        private const val MEDIUM_MAX_SECONDS = 20L * 60L
    }
}
