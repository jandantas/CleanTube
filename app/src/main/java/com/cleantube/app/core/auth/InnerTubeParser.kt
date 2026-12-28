package com.cleantube.app.core.auth

import com.cleantube.app.core.extractor.ShortsFilter
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PagedResult
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.YouTubeAccount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object InnerTubeParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // Keys that strictly represent YouTube Shorts shelves/items — never traverse into them
    private val SKIP_KEYS = setOf(
        "reelShelfRenderer",
        "reelItemRenderer",
        "shortsLockupViewModel",
        "shortsRenderer",
        "reelWatchEndpoint"
    )

    private val NUMBER_REGEX = Regex("([0-9]+(?:[.,][0-9]+)?)")

    fun parseAccountProfile(rawJson: String): YouTubeAccount? {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return null
        val header = findFirstObjectByKey(root, "activeAccountHeaderRenderer") ?: return null

        val name = extractText(header["accountName"]).orEmpty()
        val handle = extractText(header["channelHandle"])
        val email = extractText(header["email"])
        val avatarUrl = extractBestThumbnailUrl(header["accountPhoto"])

        if (name.isBlank() && handle.isNullOrBlank() && email.isNullOrBlank()) {
            return null
        }

        return YouTubeAccount(
            isSignedIn = true,
            displayName = name.ifBlank { handle ?: email ?: "Conta YouTube" },
            handle = handle,
            email = email,
            avatarUrl = avatarUrl
        )
    }

    fun parseBrowseVideos(
        rawJson: String,
        strictShortDurationEnabled: Boolean
    ): PagedResult<VideoItem> {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return PagedResult(emptyList(), null)

        val collected = mutableListOf<VideoItem>()
        collectVideos(root, collected)

        val filtered = ShortsFilter.filterVideos(
            items = collected.distinctBy { it.id },
            strictShortDurationEnabled = strictShortDurationEnabled
        )

        val continuation = findContinuationToken(root)
        return PagedResult(items = filtered, nextPageToken = continuation)
    }

    /** Safe diagnostic summary (no PII/cookies/tokens) when a browse payload yields 0 videos. */
    fun summarizeEmptyResponse(rawJson: String): String {
        val len = rawJson.length
        val hasLockup = rawJson.contains("lockupViewModel")
        val hasVideoRenderer = rawJson.contains("videoRenderer")
        val hasRichGrid = rawJson.contains("richGridRenderer")
        val hasFeedNudge = rawJson.contains("feedNudgeRenderer")
        val loggedOutHint = rawJson.contains("\"loggedOut\":true") || rawJson.contains("\"LOGGED_IN\":false")
        return "len=$len lockup=$hasLockup vr=$hasVideoRenderer grid=$hasRichGrid nudge=$hasFeedNudge loggedOut=$loggedOutHint"
    }

    fun parseSubscribedChannels(rawJson: String): List<ChannelSummary> {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return emptyList()

        val collected = mutableListOf<ChannelSummary>()
        collectChannels(root, collected)
        return collected.distinctBy { it.id.ifBlank { it.url } }
    }

    fun extractYtInitialDataJson(html: String): String? {
        val markers = listOf(
            "var ytInitialData = ",
            "window[\"ytInitialData\"] = ",
            "var ytInitialData=",
            "window[\"ytInitialData\"]="
        )
        var startIndex = -1
        for (marker in markers) {
            val idx = html.indexOf(marker)
            if (idx >= 0) {
                startIndex = idx + marker.length
                break
            }
        }
        if (startIndex < 0) return null

        val braceStart = html.indexOf('{', startIndex)
        if (braceStart < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in braceStart until html.length) {
            val ch = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inString) {
                when (ch) {
                    '\\' -> escaped = true
                    '"' -> inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return html.substring(braceStart, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun collectVideos(element: JsonElement, out: MutableList<VideoItem>) {
        when (element) {
            is JsonArray -> element.forEach { collectVideos(it, out) }
            is JsonObject -> {
                // Never inspect richShelfRenderer that advertises Shorts
                if (isShortsRichShelf(element)) return

                for ((key, value) in element) {
                    if (key in SKIP_KEYS) continue
                    when (key) {
                        "videoRenderer",
                        "gridVideoRenderer",
                        "compactVideoRenderer",
                        "videoWithContextRenderer" -> {
                            (value as? JsonObject)?.let { renderer ->
                                parseVideoRenderer(renderer)?.let(out::add)
                            }
                        }

                        "lockupViewModel" -> {
                            (value as? JsonObject)?.let { viewModel ->
                                parseLockupViewModel(viewModel)?.let(out::add)
                            }
                        }

                        else -> collectVideos(value, out)
                    }
                }
            }

            else -> Unit
        }
    }

    private fun parseLockupViewModel(obj: JsonObject): VideoItem? {
        val contentType = obj["contentType"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (contentType.isNotBlank() && contentType != "LOCKUP_CONTENT_TYPE_VIDEO") {
            return null
        }

        val onTapCommand = obj["rendererContext"]
            ?.let { it as? JsonObject }
            ?.get("commandContext")
            ?.let { it as? JsonObject }
            ?.get("onTap")
            ?.let { it as? JsonObject }
            ?.get("innertubeCommand") as? JsonObject

        if (onTapCommand?.containsKey("reelWatchEndpoint") == true) {
            return null
        }

        val navUrl = onTapCommand
            ?.get("commandMetadata")
            ?.let { it as? JsonObject }
            ?.get("webCommandMetadata")
            ?.let { it as? JsonObject }
            ?.get("url")
            ?.jsonPrimitive?.contentOrNull

        if (ShortsFilter.isShortUrl(navUrl)) {
            return null
        }

        val videoId = obj["contentId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: onTapCommand?.get("watchEndpoint")
                ?.let { it as? JsonObject }
                ?.get("videoId")
                ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null

        val lockupMeta = obj["metadata"]
            ?.let { it as? JsonObject }
            ?.get("lockupMetadataViewModel") as? JsonObject
            ?: return null

        val title = extractContentText(lockupMeta["title"]).orEmpty().ifBlank { return null }

        val thumbViewModel = obj["contentImage"]
            ?.let { it as? JsonObject }
            ?.get("thumbnailViewModel") as? JsonObject

        val thumbnailUrl = extractBestSourceUrl(thumbViewModel?.get("image"))
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        var isLive = false
        var durationSeconds = 0L
        var isShortBadge = false
        val overlays = thumbViewModel?.get("overlays") as? JsonArray
        overlays?.forEach { overlay ->
            val badges = (overlay as? JsonObject)
                ?.get("thumbnailBottomOverlayViewModel")
                ?.let { it as? JsonObject }
                ?.get("badges") as? JsonArray
            badges?.forEach { badge ->
                val badgeVm = (badge as? JsonObject)?.get("thumbnailBadgeViewModel") as? JsonObject
                    ?: return@forEach
                val badgeStyle = badgeVm["badgeStyle"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val badgeText = badgeVm["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val upperStyle = badgeStyle.uppercase()
                val upperText = badgeText.uppercase()
                when {
                    upperStyle.contains("SHORTS") || upperText == "SHORTS" -> isShortBadge = true
                    upperStyle.contains("LIVE") || upperText == "AO VIVO" || upperText == "LIVE" -> isLive = true
                    badgeText.contains(':') -> durationSeconds = parseDurationText(badgeText)
                }
            }
        }
        if (isShortBadge) return null

        val decoratedAvatar = lockupMeta["image"]
            ?.let { it as? JsonObject }
            ?.get("decoratedAvatarViewModel") as? JsonObject

        val avatarUrl = extractBestSourceUrl(
            decoratedAvatar?.get("avatar")
                ?.let { it as? JsonObject }
                ?.get("avatarViewModel")
                ?.let { it as? JsonObject }
                ?.get("image")
        )

        val channelNavUrl = decoratedAvatar?.get("rendererContext")
            ?.let { it as? JsonObject }
            ?.get("commandContext")
            ?.let { it as? JsonObject }
            ?.get("onTap")
            ?.let { it as? JsonObject }
            ?.get("innertubeCommand")
            ?.let { it as? JsonObject }
            ?.get("commandMetadata")
            ?.let { it as? JsonObject }
            ?.get("webCommandMetadata")
            ?.let { it as? JsonObject }
            ?.get("url")
            ?.jsonPrimitive?.contentOrNull

        val channelUrl = channelNavUrl?.takeIf { it.isNotBlank() }?.let { path ->
            if (path.startsWith("http")) path else "https://www.youtube.com$path"
        }.orEmpty()

        var channelName = ""
        var viewCount = -1L
        var uploadDateText: String? = null

        val metadataRows = lockupMeta["metadata"]
            ?.let { it as? JsonObject }
            ?.get("contentMetadataViewModel")
            ?.let { it as? JsonObject }
            ?.get("metadataRows") as? JsonArray

        metadataRows?.forEachIndexed { rowIdx, rowElement ->
            val parts = (rowElement as? JsonObject)?.get("metadataParts") as? JsonArray ?: return@forEachIndexed
            if (rowIdx == 0 && channelName.isBlank()) {
                val firstPart = parts.firstOrNull() as? JsonObject
                channelName = extractContentText(firstPart?.get("text")).orEmpty()
            } else {
                parts.forEach { partEl ->
                    val part = partEl as? JsonObject ?: return@forEach
                    val text = extractContentText(part["text"]).orEmpty().trim()
                    val a11y = part["accessibilityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                    val normalizedText = text.lowercase()
                    val normalizedA11y = a11y.lowercase()
                    when {
                        normalizedText.contains("ao vivo") || normalizedText.contains("assistindo") ||
                            normalizedA11y.contains("assistindo") -> {
                            isLive = true
                            val parsed = parseAbbreviatedCount(a11y.ifBlank { text })
                            if (parsed >= 0L) viewCount = parsed
                        }

                        normalizedA11y.contains("visualiza") || normalizedText.contains("visualiza") ||
                            part.containsKey("leadingIcon") -> {
                            val parsed = parseAbbreviatedCount(text.ifBlank { a11y })
                            if (parsed >= 0L) viewCount = parsed
                        }

                        normalizedText.startsWith("há ") || normalizedText.startsWith("transmitido") ||
                            normalizedText.contains("ago") || normalizedA11y.startsWith("há ") -> {
                            uploadDateText = text.ifBlank { a11y }
                        }

                        viewCount < 0L && NUMBER_REGEX.containsMatchIn(text) && !text.startsWith("há ") -> {
                            val parsed = parseAbbreviatedCount(text)
                            if (parsed >= 0L) viewCount = parsed
                        }

                        uploadDateText == null && text.isNotBlank() && rowIdx >= 1 -> {
                            uploadDateText = text
                        }
                    }
                }
            }
        }

        return VideoItem(
            id = videoId,
            url = "https://www.youtube.com/watch?v=$videoId",
            title = title,
            channelName = channelName,
            channelUrl = channelUrl,
            channelAvatarUrl = avatarUrl,
            thumbnailUrl = thumbnailUrl,
            durationSeconds = if (isLive) 0L else durationSeconds,
            viewCount = viewCount,
            uploadDateText = uploadDateText,
            isLive = isLive,
            isShortFormContent = false
        )
    }

    private fun extractContentText(element: JsonElement?): String? {
        val obj = element as? JsonObject ?: return (element as? JsonPrimitive)?.contentOrNull
        obj["content"]?.jsonPrimitive?.contentOrNull?.let { return it }
        return extractText(element)
    }

    private fun extractBestSourceUrl(element: JsonElement?): String? {
        val sources = (element as? JsonObject)?.get("sources") as? JsonArray ?: return null
        val best = sources
            .mapNotNull { it as? JsonObject }
            .maxByOrNull { src ->
                src["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            }
        val raw = best?.get("url")?.jsonPrimitive?.contentOrNull ?: return null
        return if (raw.startsWith("//")) "https:$raw" else raw
    }

    private fun isShortsRichShelf(obj: JsonObject): Boolean {
        val title = extractText(obj["title"])?.lowercase().orEmpty()
        if (title == "shorts" || title.contains("youtube shorts")) return true
        val contents = obj["contents"] as? JsonArray
        if (contents != null && contents.isNotEmpty()) {
            val first = contents.firstOrNull() as? JsonObject
            val contentObj = first?.get("richItemRenderer")?.let {
                (it as? JsonObject)?.get("content") as? JsonObject
            }
            if (contentObj != null && (contentObj.containsKey("reelItemRenderer") ||
                    contentObj.containsKey("shortsLockupViewModel"))
            ) {
                return true
            }
        }
        return false
    }

    private fun parseVideoRenderer(obj: JsonObject): VideoItem? {
        val videoId = obj["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null

        // Check navigationEndpoint for /shorts/ URLs
        val navUrl = obj["navigationEndpoint"]
            ?.let { it as? JsonObject }
            ?.get("commandMetadata")
            ?.let { it as? JsonObject }
            ?.get("webCommandMetadata")
            ?.let { it as? JsonObject }
            ?.get("url")
            ?.jsonPrimitive?.contentOrNull

        val watchUrl = navUrl?.takeIf { it.isNotBlank() }?.let { path ->
            if (path.startsWith("http")) path else "https://www.youtube.com$path"
        } ?: "https://www.youtube.com/watch?v=$videoId"

        val title = extractText(obj["title"]).orEmpty().ifBlank { return null }

        val ownerRuns = (obj["ownerText"] ?: obj["shortBylineText"] ?: obj["longBylineText"])
            ?.let { it as? JsonObject }
            ?.get("runs")
            ?.let { it as? JsonArray }
        val firstOwnerRun = ownerRuns?.firstOrNull() as? JsonObject

        val channelName = firstOwnerRun?.get("text")?.jsonPrimitive?.contentOrNull
            ?: extractText(obj["ownerText"] ?: obj["shortBylineText"]).orEmpty()

        val channelEndpoint = firstOwnerRun?.get("navigationEndpoint") as? JsonObject
        val browseId = channelEndpoint?.get("browseEndpoint")
            ?.let { it as? JsonObject }
            ?.get("browseId")
            ?.jsonPrimitive?.contentOrNull
        val canonicalPath = channelEndpoint?.get("commandMetadata")
            ?.let { it as? JsonObject }
            ?.get("webCommandMetadata")
            ?.let { it as? JsonObject }
            ?.get("url")
            ?.jsonPrimitive?.contentOrNull
        val channelUrl = when {
            !canonicalPath.isNullOrBlank() ->
                if (canonicalPath.startsWith("http")) canonicalPath else "https://www.youtube.com$canonicalPath"
            !browseId.isNullOrBlank() -> "https://www.youtube.com/channel/$browseId"
            else -> ""
        }

        val avatarUrl = extractBestThumbnailUrl(
            obj["channelThumbnailSupportedRenderers"]
                ?.let { it as? JsonObject }
                ?.get("channelThumbnailWithLinkRenderer")
                ?.let { it as? JsonObject }
                ?.get("thumbnail")
                ?: obj["channelThumbnail"]
        )

        val thumbnailUrl = extractBestThumbnailUrl(obj["thumbnail"])
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        val lengthText = extractText(obj["lengthText"])
        val isLive = isLiveBadgePresent(obj)
        val durationSeconds = if (isLive) 0L else parseDurationText(lengthText)

        val viewCountText = extractText(obj["viewCountText"] ?: obj["shortViewCountText"])
        val viewCount = parseAbbreviatedCount(viewCountText)
        val uploadDateText = extractText(obj["publishedTimeText"])

        val isShortFlag = ShortsFilter.isShortUrl(watchUrl) ||
            hasShortOverlayStyle(obj)

        return VideoItem(
            id = videoId,
            url = if (isShortFlag) watchUrl else "https://www.youtube.com/watch?v=$videoId",
            title = title,
            channelName = channelName,
            channelUrl = channelUrl,
            channelAvatarUrl = avatarUrl,
            thumbnailUrl = thumbnailUrl,
            durationSeconds = durationSeconds,
            viewCount = viewCount,
            uploadDateText = uploadDateText,
            isLive = isLive,
            isShortFormContent = isShortFlag
        )
    }

    private fun isLiveBadgePresent(obj: JsonObject): Boolean {
        val badges = obj["badges"] as? JsonArray
        if (badges != null) {
            for (b in badges) {
                val style = (b as? JsonObject)
                    ?.get("metadataBadgeRenderer")
                    ?.let { it as? JsonObject }
                    ?.get("style")
                    ?.jsonPrimitive?.contentOrNull
                if (style == "BADGE_STYLE_TYPE_LIVE_NOW") return true
            }
        }
        val overlays = obj["thumbnailOverlays"] as? JsonArray
        if (overlays != null) {
            for (o in overlays) {
                val style = (o as? JsonObject)
                    ?.get("thumbnailOverlayTimeStatusRenderer")
                    ?.let { it as? JsonObject }
                    ?.get("style")
                    ?.jsonPrimitive?.contentOrNull
                if (style == "LIVE") return true
            }
        }
        return false
    }

    private fun hasShortOverlayStyle(obj: JsonObject): Boolean {
        val overlays = obj["thumbnailOverlays"] as? JsonArray ?: return false
        for (o in overlays) {
            val style = (o as? JsonObject)
                ?.get("thumbnailOverlayTimeStatusRenderer")
                ?.let { it as? JsonObject }
                ?.get("style")
                ?.jsonPrimitive?.contentOrNull
            if (style == "SHORTS") return true
        }
        return false
    }

    private fun collectChannels(element: JsonElement, out: MutableList<ChannelSummary>) {
        when (element) {
            is JsonArray -> element.forEach { collectChannels(it, out) }
            is JsonObject -> {
                for ((key, value) in element) {
                    if (key == "channelRenderer" || key == "gridChannelRenderer") {
                        (value as? JsonObject)?.let { renderer ->
                            parseChannelRenderer(renderer)?.let(out::add)
                        }
                    } else {
                        collectChannels(value, out)
                    }
                }
            }

            else -> Unit
        }
    }

    private fun parseChannelRenderer(obj: JsonObject): ChannelSummary? {
        val channelId = obj["channelId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val name = extractText(obj["title"]).orEmpty().ifBlank { return null }

        val canonicalPath = obj["navigationEndpoint"]
            ?.let { it as? JsonObject }
            ?.get("commandMetadata")
            ?.let { it as? JsonObject }
            ?.get("webCommandMetadata")
            ?.let { it as? JsonObject }
            ?.get("url")
            ?.jsonPrimitive?.contentOrNull

        val url = when {
            !canonicalPath.isNullOrBlank() ->
                if (canonicalPath.startsWith("http")) canonicalPath else "https://www.youtube.com$canonicalPath"
            else -> "https://www.youtube.com/channel/$channelId"
        }

        val handle = extractText(obj["subscriberCountText"])?.takeIf { it.startsWith("@") }
            ?: canonicalPath?.substringAfterLast('/')?.takeIf { it.startsWith("@") }

        val subText = if (extractText(obj["subscriberCountText"])?.startsWith("@") == true) {
            extractText(obj["videoCountText"])
        } else {
            extractText(obj["subscriberCountText"])
        }

        val avatarRaw = extractBestThumbnailUrl(obj["thumbnail"])
        val avatarUrl = avatarRaw?.let {
            if (it.startsWith("//")) "https:$it" else it
        }

        return ChannelSummary(
            id = channelId,
            url = url,
            name = name,
            handle = handle,
            avatarUrl = avatarUrl,
            subscriberCount = parseAbbreviatedCount(subText),
            description = extractText(obj["descriptionSnippet"]),
            subscribedAt = System.currentTimeMillis()
        )
    }

    private fun findFirstObjectByKey(element: JsonElement, targetKey: String): JsonObject? {
        when (element) {
            is JsonArray -> {
                for (item in element) {
                    findFirstObjectByKey(item, targetKey)?.let { return it }
                }
            }

            is JsonObject -> {
                val direct = element[targetKey] as? JsonObject
                if (direct != null) return direct
                for (value in element.values) {
                    findFirstObjectByKey(value, targetKey)?.let { return it }
                }
            }

            else -> Unit
        }
        return null
    }

    private fun findContinuationToken(element: JsonElement): String? {
        // Prefer the real infinite-scroll feed continuation inside continuationItemRenderer
        var feedToken: String? = null
        fun walkFeedContinuation(el: JsonElement) {
            if (feedToken != null) return
            when (el) {
                is JsonArray -> el.forEach(::walkFeedContinuation)
                is JsonObject -> {
                    val contItem = el["continuationItemRenderer"] as? JsonObject
                    if (contItem != null) {
                        val token = contItem["continuationEndpoint"]
                            ?.let { it as? JsonObject }
                            ?.get("continuationCommand")
                            ?.let { it as? JsonObject }
                            ?.get("token")
                            ?.jsonPrimitive?.contentOrNull
                        if (!token.isNullOrBlank()) {
                            feedToken = token
                            return
                        }
                    }
                    el.values.forEach(::walkFeedContinuation)
                }

                else -> Unit
            }
        }
        walkFeedContinuation(element)
        if (feedToken != null) return feedToken

        var fallback: String? = null
        fun walkFallback(el: JsonElement) {
            if (fallback != null) return
            when (el) {
                is JsonArray -> el.forEach(::walkFallback)
                is JsonObject -> {
                    val cmd = el["continuationCommand"] as? JsonObject
                    val token = cmd?.get("token")?.jsonPrimitive?.contentOrNull
                    if (!token.isNullOrBlank()) {
                        fallback = token
                        return
                    }
                    el.values.forEach(::walkFallback)
                }

                else -> Unit
            }
        }
        walkFallback(element)
        return fallback
    }

    private fun extractText(element: JsonElement?): String? {
        val obj = element as? JsonObject ?: return (element as? JsonPrimitive)?.contentOrNull
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        val joined = runs.mapNotNull { run ->
            (run as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
        }.joinToString("")
        return joined.takeIf { it.isNotBlank() }
    }

    private fun extractBestThumbnailUrl(element: JsonElement?): String? {
        val thumbnails = (element as? JsonObject)?.get("thumbnails") as? JsonArray ?: return null
        val best = thumbnails
            .mapNotNull { it as? JsonObject }
            .maxByOrNull { thumb ->
                thumb["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            }
        val raw = best?.get("url")?.jsonPrimitive?.contentOrNull ?: return null
        return if (raw.startsWith("//")) "https:$raw" else raw
    }

    internal fun parseDurationText(text: String?): Long {
        val cleaned = text?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
        val parts = cleaned.split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> 0L
        }
    }

    internal fun parseAbbreviatedCount(text: String?): Long {
        val cleaned = text
            ?.replace('\u00A0', ' ')
            ?.replace('\u202F', ' ')
            ?.lowercase()
            ?.trim()
            .orEmpty()
        if (cleaned.isEmpty()) return -1L
        val match = NUMBER_REGEX.find(cleaned) ?: return -1L
        val numStr = match.groupValues[1]
        val hasAbbrev = cleaned.contains("bi") || cleaned.contains("mi") ||
            cleaned.contains("mil") || Regex("\\b[0-9.,]+\\s*[kmb]\\b").containsMatchIn(cleaned)
        val normalized = if (hasAbbrev) {
            numStr.replace(',', '.')
        } else {
            numStr.replace(".", "").replace(",", "")
        }
        val base = normalized.toDoubleOrNull() ?: return -1L
        val multiplier = when {
            cleaned.contains(" bi") || cleaned.contains("bilh") || Regex("[0-9]b\\b").containsMatchIn(cleaned) -> 1_000_000_000.0
            cleaned.contains(" mi") || cleaned.contains("milh") -> 1_000_000.0
            cleaned.contains("mil") || Regex("[0-9]k\\b").containsMatchIn(cleaned) -> 1_000.0
            Regex("[0-9]m\\b").containsMatchIn(cleaned) -> 1_000_000.0
            else -> 1.0
        }
        return (base * multiplier).toLong()
    }
}
