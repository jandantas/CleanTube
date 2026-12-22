package com.cleantube.app.core.database

import com.cleantube.app.core.model.ChannelSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val subscriptions: List<BackupSubscription> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val watchHistory: List<BackupHistoryItem> = emptyList(),
    val reactions: List<BackupReaction> = emptyList()
)

@Serializable
data class BackupSubscription(
    val channelUrl: String,
    val channelId: String,
    val name: String,
    val handle: String? = null,
    val avatarUrl: String? = null,
    val subscriberCount: Long = -1L,
    val videoCount: Long = -1L,
    val description: String? = null,
    val hasNewVideos: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val subscribedAt: Long = 0L
)

@Serializable
data class BackupPlaylist(
    val id: String,
    val title: String,
    val isSystem: Boolean = false,
    val createdAt: Long = 0L,
    val items: List<BackupPlaylistItem> = emptyList()
)

@Serializable
data class BackupPlaylistItem(
    val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelUrl: String,
    val channelAvatarUrl: String? = null,
    val thumbnailUrl: String,
    val durationSeconds: Long = 0L,
    val viewCount: Long = -1L,
    val uploadDateText: String? = null,
    val isLive: Boolean = false,
    val addedAt: Long = 0L
)

@Serializable
data class BackupHistoryItem(
    val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelUrl: String,
    val channelAvatarUrl: String? = null,
    val thumbnailUrl: String,
    val durationSeconds: Long = 0L,
    val viewCount: Long = -1L,
    val uploadDateText: String? = null,
    val isLive: Boolean = false,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watchedAt: Long = 0L
)

@Serializable
data class BackupReaction(
    val videoId: String,
    val reaction: String,
    val updatedAt: Long = 0L
)

class BackupManager {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun encodeBackup(payload: BackupPayload): String =
        json.encodeToString(BackupPayload.serializer(), payload)

    fun decodeBackup(rawJson: String): BackupPayload =
        json.decodeFromString(BackupPayload.serializer(), rawJson)

    fun parseTakeoutSubscriptions(
        content: String,
        fileName: String? = null
    ): List<ChannelSummary> {
        val cleaned = content.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return emptyList()

        val lowerName = fileName?.lowercase().orEmpty()
        val isJson = when {
            lowerName.endsWith(".json") -> true
            lowerName.endsWith(".csv") -> false
            else -> cleaned.startsWith("[") || cleaned.startsWith("{")
        }

        val parsed = if (isJson) {
            parseTakeoutJson(cleaned)
        } else {
            parseTakeoutCsv(cleaned)
        }

        return parsed.distinctBy { it.url }
    }

    private fun parseTakeoutJson(rawJson: String): List<ChannelSummary> {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val entries = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                root["items"]?.let { runCatching { it.jsonArray }.getOrNull() }
                    ?: JsonArray(listOf(root))
            }
            else -> return emptyList()
        }

        val result = mutableListOf<ChannelSummary>()
        for (element in entries) {
            val obj = element as? JsonObject ?: continue

            // Standard Google Takeout JSON format: snippet.resourceId.channelId & snippet.title
            val snippet = obj["snippet"] as? JsonObject
            val resourceId = snippet?.get("resourceId") as? JsonObject

            val channelId = resourceId?.stringOrNull("channelId")
                ?: obj.stringOrNull("channelId")
                ?: obj.stringOrNull("channel_id")
                ?: obj.stringOrNull("id")
                ?: extractChannelIdFromUrl(
                    obj.stringOrNull("url") ?: obj.stringOrNull("channelUrl")
                )

            val rawUrl = obj.stringOrNull("channelUrl")
                ?: obj.stringOrNull("url")
                ?: channelId?.takeIf { it.isNotBlank() }
                    ?.let { "https://www.youtube.com/channel/$it" }

            if (rawUrl.isNullOrBlank()) continue
            val normalizedUrl = normalizeChannelUrl(rawUrl)
            val finalId = channelId?.takeIf { it.isNotBlank() }
                ?: extractChannelIdFromUrl(normalizedUrl)
                ?: normalizedUrl

            val title = snippet?.stringOrNull("title")
                ?: obj.stringOrNull("title")
                ?: obj.stringOrNull("name")
                ?: obj.stringOrNull("channelTitle")
                ?: finalId

            val description = snippet?.stringOrNull("description")
                ?: obj.stringOrNull("description")

            val avatarUrl = extractThumbnailUrl(snippet)
                ?: obj.stringOrNull("avatarUrl")

            result.add(
                ChannelSummary(
                    id = finalId,
                    url = normalizedUrl,
                    name = title.ifBlank { finalId },
                    avatarUrl = avatarUrl,
                    description = description
                )
            )
        }
        return result
    }

    private fun parseTakeoutCsv(content: String): List<ChannelSummary> {
        val rows = parseCsvRows(content)
        if (rows.isEmpty()) return emptyList()

        var idCol = 0
        var urlCol = 1
        var titleCol = 2
        var startIndex = 0

        val header = rows.first().map { it.trim().lowercase() }
        val looksLikeHeader = header.any {
            it == "channel id" || it == "channel url" || it == "channel title" ||
                it == "channel_id" || it == "channel_url" || it == "channel_title"
        }

        if (looksLikeHeader) {
            startIndex = 1
            header.indexOfFirst { it == "channel id" || it == "channel_id" || it == "id" }
                .takeIf { it >= 0 }?.let { idCol = it }
            header.indexOfFirst { it == "channel url" || it == "channel_url" || it == "url" }
                .takeIf { it >= 0 }?.let { urlCol = it }
            header.indexOfFirst {
                it == "channel title" || it == "channel_title" || it == "title" || it == "name"
            }.takeIf { it >= 0 }?.let { titleCol = it }
        }

        val result = mutableListOf<ChannelSummary>()
        for (i in startIndex until rows.size) {
            val cols = rows[i]
            if (cols.isEmpty() || cols.all { it.isBlank() }) continue

            val rawId = cols.getOrNull(idCol)?.trim().orEmpty()
            val rawUrl = cols.getOrNull(urlCol)?.trim().orEmpty()
            val rawTitle = cols.getOrNull(titleCol)?.trim().orEmpty()

            val effectiveUrl = when {
                rawUrl.isNotEmpty() && looksLikeUrl(rawUrl) -> normalizeChannelUrl(rawUrl)
                rawId.isNotEmpty() && looksLikeChannelId(rawId) ->
                    "https://www.youtube.com/channel/$rawId"
                else -> continue
            }

            val effectiveId = rawId.ifEmpty { extractChannelIdFromUrl(effectiveUrl) ?: effectiveUrl }
            val effectiveTitle = rawTitle.ifEmpty { effectiveId }

            result.add(
                ChannelSummary(
                    id = effectiveId,
                    url = effectiveUrl,
                    name = effectiveTitle
                )
            )
        }
        return result
    }

    private fun parseCsvRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < input.length) {
            val ch = input[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < input.length && input[i + 1] == '"') {
                            currentField.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        currentField.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(currentField.toString())
                    currentField.setLength(0)
                }
                ch == '\r' || ch == '\n' -> {
                    currentRow.add(currentField.toString())
                    currentField.setLength(0)
                    if (currentRow.any { it.isNotBlank() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                    if (ch == '\r' && i + 1 < input.length && input[i + 1] == '\n') {
                        i++
                    }
                }
                else -> currentField.append(ch)
            }
            i++
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()?.trim()

    private fun extractThumbnailUrl(snippet: JsonObject?): String? {
        val thumbnails = snippet?.get("thumbnails") as? JsonObject ?: return null
        for (key in listOf("medium", "default", "high")) {
            val thumb = thumbnails[key] as? JsonObject
            val url = thumb?.stringOrNull("url")
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    private fun normalizeChannelUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring(7)
        } else {
            trimmed
        }
    }

    private fun extractChannelIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val match = CHANNEL_ID_REGEX.find(url) ?: return null
        return match.groupValues[1]
    }

    private fun looksLikeUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)

    private fun looksLikeChannelId(value: String): Boolean =
        CHANNEL_ID_VALUE_REGEX.matches(value)

    companion object {
        private val CHANNEL_ID_REGEX = Regex("/channel/([A-Za-z0-9_-]+)")
        private val CHANNEL_ID_VALUE_REGEX = Regex("^UC[A-Za-z0-9_-]{6,}$")
    }
}
