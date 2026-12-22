package com.cleantube.app.core.extractor

import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class StoredPage(
    val page: Page,
    val kioskId: String? = null,
    val url: String? = null,
    val searchQueryHandler: SearchQueryHandler? = null,
    val listLinkHandler: ListLinkHandler? = null,
    val sequence: Long = 0L
)

private data class StoredTab(
    val handler: ListLinkHandler,
    val sequence: Long
)

@Singleton
class PageTokenStore @Inject constructor() {

    private val sequence = AtomicLong(0L)
    private val pages = ConcurrentHashMap<String, StoredPage>()
    private val tabs = ConcurrentHashMap<String, StoredTab>()

    fun putPage(
        page: Page?,
        kioskId: String? = null,
        url: String? = null,
        searchQueryHandler: SearchQueryHandler? = null,
        listLinkHandler: ListLinkHandler? = null
    ): String? {
        if (page == null || !Page.isValid(page)) return null
        val token = UUID.randomUUID().toString()
        pages[token] = StoredPage(
            page = page,
            kioskId = kioskId,
            url = url,
            searchQueryHandler = searchQueryHandler,
            listLinkHandler = listLinkHandler,
            sequence = sequence.incrementAndGet()
        )
        pruneIfNeeded(pages, MAX_PAGES) { it.sequence }
        return token
    }

    fun getPage(token: String?): StoredPage? {
        if (token.isNullOrBlank()) return null
        return pages[token]
    }

    fun putTabHandler(handler: ListLinkHandler): String {
        val token = UUID.randomUUID().toString()
        tabs[token] = StoredTab(
            handler = handler,
            sequence = sequence.incrementAndGet()
        )
        pruneIfNeeded(tabs, MAX_TABS) { it.sequence }
        return token
    }

    fun getTabHandler(token: String?): ListLinkHandler? {
        if (token.isNullOrBlank()) return null
        return tabs[token]?.handler
    }

    private fun <V> pruneIfNeeded(
        map: ConcurrentHashMap<String, V>,
        maxSize: Int,
        seqSelector: (V) -> Long
    ) {
        if (map.size <= maxSize) return
        val toRemove = map.size - maxSize
        map.entries
            .sortedBy { seqSelector(it.value) }
            .take(toRemove)
            .forEach { map.remove(it.key) }
    }

    companion object {
        private const val MAX_PAGES = 250
        private const val MAX_TABS = 150
    }
}
