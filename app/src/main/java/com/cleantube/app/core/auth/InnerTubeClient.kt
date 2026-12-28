package com.cleantube.app.core.auth

import android.util.Log
import com.cleantube.app.BuildConfig
import com.cleantube.app.core.model.ChannelSummary
import com.cleantube.app.core.model.PagedResult
import com.cleantube.app.core.model.VideoItem
import com.cleantube.app.core.model.VideoReaction
import com.cleantube.app.core.model.YouTubeAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CacheControl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private data class InnerTubeSessionConfig(
    val clientVersion: String = DEFAULT_CLIENT_VERSION,
    val visitorData: String? = null,
    val delegatedSessionId: String? = null,
    val sessionIndex: String = "0"
)

private const val DEFAULT_CLIENT_VERSION = "2.20261222.00.00"

@Singleton
class InnerTubeClient @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    @Volatile
    private var sessionConfig = InnerTubeSessionConfig()

    suspend fun fetchAccountMenu(cookie: String): Result<YouTubeAccount> =
        withContext(Dispatchers.IO) {
            val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)
            postInnerTube(
                endpoint = "account/account_menu",
                cookie = cleanCookie,
                body = buildBaseBody()
            ).mapCatching { body ->
                InnerTubeParser.parseAccountProfile(body)
                    ?: throw IOException("Could not parse YouTube account profile")
            }
        }

    suspend fun fetchHomeFeed(
        cookie: String,
        continuation: String?,
        strictShortDurationEnabled: Boolean,
        forceRefresh: Boolean = false
    ): Result<PagedResult<VideoItem>> = withContext(Dispatchers.IO) {
        val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)

        // On pull-to-refresh, hit POST /youtubei/v1/browse directly (dynamic recommendation ranking)
        // instead of GET / HTML whose server-side ytInitialData is often cached for minutes.
        if (continuation.isNullOrBlank() && forceRefresh) {
            if (sessionConfig.visitorData == null) {
                fetchHomeHtmlAndConfig(cleanCookie)
            }
            val refreshBody = buildBaseBody(extra = mapOf("browseId" to JsonPrimitive("FEwhat_to_watch")))
            val browseResult = postInnerTube(endpoint = "browse", cookie = cleanCookie, body = refreshBody)
                .map { response ->
                    val parsed = InnerTubeParser.parseBrowseVideos(response, strictShortDurationEnabled)
                    if (BuildConfig.DEBUG) {
                        val diag = if (parsed.items.isEmpty()) " " + InnerTubeParser.summarizeEmptyResponse(response) else ""
                        Log.d(
                            TAG_HOME,
                            "source=browse_refresh items=${parsed.items.size} hasNext=${parsed.nextPageToken != null}$diag"
                        )
                    }
                    parsed
                }
                .onFailure { err ->
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG_HOME, "source=browse_refresh error=${err.message}")
                    }
                }
            val browsePage = browseResult.getOrNull()
            if (browsePage != null && browsePage.items.isNotEmpty()) {
                return@withContext Result.success(browsePage)
            }
        }

        // Initial load (or fallback): fetch personalized YouTube HTML with desktop UA + cookies
        // to get live ytcfg headers AND the exact personalized ytInitialData Home feed.
        if (continuation.isNullOrBlank()) {
            val htmlResult = fetchHomeHtmlAndConfig(cleanCookie)
            val html = htmlResult.getOrNull()
            if (html != null) {
                val initialJson = InnerTubeParser.extractYtInitialDataJson(html)
                if (initialJson != null) {
                    val parsed = InnerTubeParser.parseBrowseVideos(initialJson, strictShortDurationEnabled)
                    if (BuildConfig.DEBUG) {
                        val diag = if (parsed.items.isEmpty()) " " + InnerTubeParser.summarizeEmptyResponse(initialJson) else ""
                        Log.d(
                            TAG_HOME,
                            "source=ytInitialData items=${parsed.items.size} hasNext=${parsed.nextPageToken != null}$diag"
                        )
                    }
                    if (parsed.items.isNotEmpty()) {
                        return@withContext Result.success(parsed)
                    }
                } else if (BuildConfig.DEBUG) {
                    Log.d(TAG_HOME, "source=ytInitialData missing_initial_data")
                }
            } else if (BuildConfig.DEBUG) {
                Log.d(TAG_HOME, "source=ytInitialData error=${htmlResult.exceptionOrNull()?.javaClass?.simpleName}")
            }
        }

        val body = if (!continuation.isNullOrBlank()) {
            buildBaseBody(extra = mapOf("continuation" to JsonPrimitive(continuation)))
        } else {
            buildBaseBody(extra = mapOf("browseId" to JsonPrimitive("FEwhat_to_watch")))
        }
        postInnerTube(endpoint = "browse", cookie = cleanCookie, body = body)
            .map { response ->
                val parsed = InnerTubeParser.parseBrowseVideos(response, strictShortDurationEnabled)
                val sourceLabel = if (!continuation.isNullOrBlank()) "browse_cont" else "browse"
                if (BuildConfig.DEBUG) {
                    val diag = if (parsed.items.isEmpty()) " " + InnerTubeParser.summarizeEmptyResponse(response) else ""
                    Log.d(
                        TAG_HOME,
                        "source=$sourceLabel items=${parsed.items.size} hasNext=${parsed.nextPageToken != null}$diag"
                    )
                }
                parsed
            }
            .onFailure { err ->
                if (BuildConfig.DEBUG) {
                    Log.d(TAG_HOME, "source=browse error=${err.message}")
                }
            }
    }

    suspend fun fetchSubscriptionsFeed(
        cookie: String,
        continuation: String?,
        strictShortDurationEnabled: Boolean
    ): Result<PagedResult<VideoItem>> = withContext(Dispatchers.IO) {
        val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)
        val body = if (!continuation.isNullOrBlank()) {
            buildBaseBody(extra = mapOf("continuation" to JsonPrimitive(continuation)))
        } else {
            buildBaseBody(extra = mapOf("browseId" to JsonPrimitive("FEsubscriptions")))
        }
        postInnerTube(endpoint = "browse", cookie = cleanCookie, body = body)
            .map { response ->
                InnerTubeParser.parseBrowseVideos(response, strictShortDurationEnabled)
            }
    }

    suspend fun fetchSubscribedChannels(cookie: String): Result<List<ChannelSummary>> =
        withContext(Dispatchers.IO) {
            val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)
            val body = buildBaseBody(extra = mapOf("browseId" to JsonPrimitive("FEchannels")))
            postInnerTube(endpoint = "browse", cookie = cleanCookie, body = body)
                .map { response -> InnerTubeParser.parseSubscribedChannels(response) }
        }

    suspend fun subscribeChannel(cookie: String, channelId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)
            val body = buildBaseBody(
                extra = mapOf("channelIds" to JsonArray(listOf(JsonPrimitive(channelId))))
            )
            postInnerTube(endpoint = "subscription/subscribe", cookie = cleanCookie, body = body)
                .map { Unit }
        }

    suspend fun unsubscribeChannel(cookie: String, channelId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)
            val body = buildBaseBody(
                extra = mapOf("channelIds" to JsonArray(listOf(JsonPrimitive(channelId))))
            )
            postInnerTube(endpoint = "subscription/unsubscribe", cookie = cleanCookie, body = body)
                .map { Unit }
        }

    suspend fun sendVideoReaction(
        cookie: String,
        videoId: String,
        reaction: VideoReaction
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCookie = SapisidHashGenerator.mergeCookies(cookie)
        val endpoint = when (reaction) {
            VideoReaction.LIKE -> "like/like"
            VideoReaction.DISLIKE -> "like/dislike"
            VideoReaction.NONE -> "like/removelike"
        }
        val target = buildJsonObject {
            put("videoId", videoId)
        }
        val body = buildBaseBody(extra = mapOf("target" to target))
        postInnerTube(endpoint = endpoint, cookie = cleanCookie, body = body).map { Unit }
    }

    private fun fetchHomeHtmlAndConfig(cleanCookie: String): Result<String> {
        return try {
            val request = Request.Builder()
                .url("$YOUTUBE_ORIGIN/?hl=pt&gl=BR")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .get()
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
                .header("Cookie", cleanCookie)
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val html = response.body.string()
                if (!response.isSuccessful) {
                    return Result.failure(IOException("Home HTML HTTP ${response.code}"))
                }
                updateSessionConfigFromHtml(html)
                Result.success(html)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun updateSessionConfigFromHtml(html: String) {
        val clientVersion = CLIENT_VERSION_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() } ?: sessionConfig.clientVersion
        val visitorData = VISITOR_DATA_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() } ?: sessionConfig.visitorData
        val delegatedId = DELEGATED_SESSION_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
        val sessionIdx = SESSION_INDEX_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() } ?: "0"

        sessionConfig = InnerTubeSessionConfig(
            clientVersion = clientVersion,
            visitorData = visitorData,
            delegatedSessionId = delegatedId,
            sessionIndex = sessionIdx
        )
        if (BuildConfig.DEBUG) {
            Log.d(
                TAG_HOME,
                "cfg updated ver=$clientVersion hasVisitor=${visitorData != null} hasPageId=${delegatedId != null} authUser=$sessionIdx"
            )
        }
    }

    private fun buildBaseBody(
        extra: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()
    ): String {
        val cfg = sessionConfig
        val payload = buildJsonObject {
            put(
                "context",
                buildJsonObject {
                    put(
                        "client",
                        buildJsonObject {
                            put("clientName", CLIENT_NAME)
                            put("clientVersion", cfg.clientVersion)
                            put("hl", "pt")
                            put("gl", "BR")
                            put("timeZone", "America/Sao_Paulo")
                            cfg.visitorData?.let { put("visitorData", it) }
                        }
                    )
                    cfg.delegatedSessionId?.let { pageId ->
                        put(
                            "user",
                            buildJsonObject {
                                put("onBehalfOfUser", pageId)
                            }
                        )
                    }
                }
            )
            extra.forEach { (k, v) -> put(k, v) }
        }
        return payload.toString()
    }

    private fun postInnerTube(
        endpoint: String,
        cookie: String,
        body: String
    ): Result<String> {
        return try {
            val authHeader = SapisidHashGenerator.buildAuthorizationHeader(cookie)
                ?: return Result.failure(IllegalStateException("Missing SAPISID auth cookie"))
            val cfg = sessionConfig

            val url = "$YOUTUBE_ORIGIN/youtubei/v1/$endpoint?prettyPrint=false"
            val builder = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .header("Content-Type", "application/json")
                .header("Origin", YOUTUBE_ORIGIN)
                .header("Referer", "$YOUTUBE_ORIGIN/")
                .header("X-Origin", YOUTUBE_ORIGIN)
                .header("X-Goog-AuthUser", cfg.sessionIndex)
                .header("X-YouTube-Client-Name", CLIENT_NAME_ID)
                .header("X-YouTube-Client-Version", cfg.clientVersion)
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
                .header("Cookie", cookie)
                .header("Authorization", authHeader)

            cfg.visitorData?.let { builder.header("X-Goog-Visitor-Id", it) }
            cfg.delegatedSessionId?.let { builder.header("X-Goog-PageId", it) }

            okHttpClient.newCall(builder.build()).execute().use { response ->
                val responseBody = response.body.string()
                if (!response.isSuccessful) {
                    return Result.failure(
                        IOException("InnerTube $endpoint failed with HTTP ${response.code}")
                    )
                }
                Result.success(responseBody)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    companion object {
        private const val TAG_HOME = "CleanTubeHome"
        private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
        private const val CLIENT_NAME = "WEB"
        private const val CLIENT_NAME_ID = "1"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val CLIENT_VERSION_REGEX = Regex(""""INNERTUBE_CLIENT_VERSION"\s*:\s*"([^"]+)"""")
        private val VISITOR_DATA_REGEX = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""")
        private val DELEGATED_SESSION_REGEX = Regex(""""DELEGATED_SESSION_ID"\s*:\s*"([^"]+)"""")
        private val SESSION_INDEX_REGEX = Regex(""""SESSION_INDEX"\s*:\s*"?(\d+)"?""")
    }
}
