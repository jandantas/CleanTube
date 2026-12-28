package com.cleantube.app.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.HttpUtil
import androidx.media3.datasource.TransferListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.zip.GZIPInputStream
import kotlin.math.min

/**
 * Pure JVM helper for YouTube `/videoplayback` URL decoration (unit-testable without Android).
 */
object YoutubePlaybackUrlHelper {

    fun isVideoPlaybackUrl(url: String): Boolean {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        return path.startsWith("/videoplayback")
    }

    fun buildRangeParameter(position: Long, length: Long): String? {
        if (position == 0L && length == C.LENGTH_UNSET.toLong()) {
            return null
        }
        return if (length != C.LENGTH_UNSET.toLong()) {
            "&range=$position-${position + length - 1}"
        } else {
            "&range=$position-"
        }
    }

    /**
     * Appends `&rn=<requestNumber>` and `&range=<start>-<end>` when enabled on `/videoplayback` URLs.
     * Returns Pair(decoratedUrl, rnWasAppended).
     */
    fun decoratePlaybackUrl(
        url: String,
        position: Long,
        length: Long,
        rangeParameterEnabled: Boolean,
        rnParameterEnabled: Boolean,
        requestNumber: Long
    ): Pair<String, Boolean> {
        if (!isVideoPlaybackUrl(url)) {
            return url to false
        }

        var result = url
        var rnAdded = false

        if (rnParameterEnabled && !result.contains("&rn=") && !result.contains("?rn=")) {
            val sep = if (result.contains('?')) '&' else '?'
            result += "${sep}rn=$requestNumber"
            rnAdded = true
        }

        if (rangeParameterEnabled && !result.contains("&range=") && !result.contains("?range=")) {
            val rangeParam = buildRangeParameter(position, length)
            if (rangeParam != null) {
                result += rangeParam
            }
        }

        return result to rnAdded
    }
}

/**
 * Media3 [HttpDataSource] backed by OkHttp (HTTP/2 + connection pooling) implementing
 * YouTube's official client request format (matching NewPipe's `YoutubeHttpDataSource`):
 * - Appends `&rn=` and `&range=` parameters on `/videoplayback` URLs to prevent server throttling
 * - Uses `POST` with 2-byte body `[0x78, 0x00]` on `/videoplayback` URLs
 * - Sends `Origin`, `Referer`, `Sec-Fetch-*` for WEB streams and VisionOS UA for VisionOS streams
 */
@OptIn(UnstableApi::class)
class YoutubeOkHttpDataSource private constructor(
    private val okHttpClient: OkHttpClient,
    private val rangeParameterEnabled: Boolean,
    private val rnParameterEnabled: Boolean,
    private val defaultRequestProperties: HttpDataSource.RequestProperties?
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    class Factory(
        private val okHttpClient: OkHttpClient,
        private val rangeParameterEnabled: Boolean,
        private val rnParameterEnabled: Boolean
    ) : HttpDataSource.Factory {

        private val defaultRequestProperties = HttpDataSource.RequestProperties()
        private var transferListener: TransferListener? = null

        override fun setDefaultRequestProperties(
            defaultRequestProperties: MutableMap<String, String>
        ): Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }

        fun setTransferListener(listener: TransferListener?): Factory {
            this.transferListener = listener
            return this
        }

        override fun createDataSource(): YoutubeOkHttpDataSource {
            return YoutubeOkHttpDataSource(
                okHttpClient = okHttpClient,
                rangeParameterEnabled = rangeParameterEnabled,
                rnParameterEnabled = rnParameterEnabled,
                defaultRequestProperties = defaultRequestProperties
            ).also { ds ->
                transferListener?.let(ds::addTransferListener)
            }
        }
    }

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var inputStream: InputStream? = null
    private var opened = false
    private var responseCode = -1
    private var bytesToRead = 0L
    private var bytesRead = 0L
    private var requestNumber = 0L

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse)

    override fun getResponseCode(): Int = if (response == null || responseCode <= 0) -1 else responseCode

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> {
        val resp = response ?: return mutableMapOf()
        val result = mutableMapOf<String, MutableList<String>>()
        for ((key, values) in resp.headers.toMultimap()) {
            result[key] = values.toMutableList()
        }
        return result
    }

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0L
        bytesToRead = 0L
        transferInitializing(dataSpec)

        val request = buildOkHttpRequest(dataSpec)
        val execResponse: Response
        try {
            execResponse = okHttpClient.newCall(request).execute()
            this.response = execResponse
            this.responseCode = execResponse.code
        } catch (e: IOException) {
            closeQuietly()
            throw HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSourceException.TYPE_OPEN
            )
        }

        if (responseCode !in 200..299) {
            val headers = responseHeaders
            if (responseCode == 416) {
                val docSize = HttpUtil.getDocumentSize(execResponse.header("Content-Range"))
                if (dataSpec.position == docSize) {
                    opened = true
                    transferStarted(dataSpec)
                    return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else 0L
                }
            }
            val errorBody = runCatching { execResponse.body.bytes() }.getOrDefault(ByteArray(0))
            val message = execResponse.message
            closeQuietly()
            val cause = if (responseCode == 416) {
                DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            } else {
                null
            }
            throw InvalidResponseCodeException(
                responseCode,
                message,
                cause,
                headers,
                dataSpec,
                errorBody
            )
        }

        val isVideoPlayback = YoutubePlaybackUrlHelper.isVideoPlaybackUrl(dataSpec.uri.toString())
        val bytesToSkip = if (!(rangeParameterEnabled && isVideoPlayback) &&
            responseCode == 200 && dataSpec.position != 0L
        ) {
            dataSpec.position
        } else {
            0L
        }

        val isCompressed = "gzip".equals(execResponse.header("Content-Encoding"), ignoreCase = true)
        bytesToRead = if (!isCompressed) {
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                val contentLength = HttpUtil.getContentLength(
                    execResponse.header("Content-Length"),
                    execResponse.header("Content-Range")
                )
                if (contentLength != C.LENGTH_UNSET.toLong()) contentLength - bytesToSkip else C.LENGTH_UNSET.toLong()
            }
        } else {
            dataSpec.length
        }

        try {
            val rawStream = execResponse.body.byteStream()
            inputStream = if (isCompressed) GZIPInputStream(rawStream) else rawStream
        } catch (e: IOException) {
            closeQuietly()
            throw HttpDataSourceException(
                e,
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSourceException.TYPE_OPEN
            )
        }

        opened = true
        transferStarted(dataSpec)

        try {
            skipFully(bytesToSkip, dataSpec)
        } catch (e: IOException) {
            closeQuietly()
            if (e is HttpDataSourceException) throw e
            throw HttpDataSourceException(
                e,
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSourceException.TYPE_OPEN
            )
        }

        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val currentSpec = dataSpec ?: return C.RESULT_END_OF_INPUT
        val readLimit = if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val remaining = bytesToRead - bytesRead
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            min(length.toLong(), remaining).toInt()
        } else {
            length
        }

        return try {
            val stream = inputStream ?: return C.RESULT_END_OF_INPUT
            val read = stream.read(buffer, offset, readLimit)
            if (read == -1) {
                C.RESULT_END_OF_INPUT
            } else {
                bytesRead += read
                bytesTransferred(read)
                read
            }
        } catch (e: IOException) {
            throw HttpDataSourceException.createForIOException(
                e,
                currentSpec,
                HttpDataSourceException.TYPE_READ
            )
        }
    }

    override fun close() {
        try {
            runCatching { inputStream?.close() }
        } finally {
            inputStream = null
            closeQuietly()
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun buildOkHttpRequest(dataSpec: DataSpec): Request {
        val rawUrl = dataSpec.uri.toString()
        val isVideoPlayback = YoutubePlaybackUrlHelper.isVideoPlaybackUrl(rawUrl)
        val (requestUrl, rnAdded) = YoutubePlaybackUrlHelper.decoratePlaybackUrl(
            url = rawUrl,
            position = dataSpec.position,
            length = dataSpec.length,
            rangeParameterEnabled = rangeParameterEnabled,
            rnParameterEnabled = rnParameterEnabled,
            requestNumber = requestNumber
        )
        if (rnAdded) {
            requestNumber++
        }

        val builder = Request.Builder().url(requestUrl)

        val headers = LinkedHashMap<String, String>()
        defaultRequestProperties?.snapshot?.let(headers::putAll)
        headers.putAll(requestProperties.snapshot)
        headers.putAll(dataSpec.httpRequestHeaders)
        headers.forEach { (k, v) -> builder.header(k, v) }

        if (!(rangeParameterEnabled && isVideoPlayback)) {
            HttpUtil.buildRangeRequestHeader(dataSpec.position, dataSpec.length)?.let { rangeHdr ->
                builder.header("Range", rangeHdr)
            }
        }

        val allowGzip = dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)
        builder.header("Accept-Encoding", if (allowGzip) "gzip" else "identity")

        if (isVideoPlayback) {
            val isWeb = runCatching { YoutubeParsingHelper.isWebStreamingUrl(requestUrl) }.getOrDefault(false)
            val isVisionOs = runCatching { YoutubeParsingHelper.isVisionOsStreamingUrl(requestUrl) }.getOrDefault(false)

            if (isWeb) {
                builder.header("Origin", YOUTUBE_BASE_URL)
                builder.header("Referer", YOUTUBE_BASE_URL)
                builder.header("Sec-Fetch-Dest", "empty")
                builder.header("Sec-Fetch-Mode", "cors")
                builder.header("Sec-Fetch-Site", "cross-site")
            }

            builder.header("TE", "trailers")

            val userAgent = if (isVisionOs) {
                runCatching { YoutubeParsingHelper.getVisionOsUserAgent(null) }
                    .getOrDefault(DESKTOP_USER_AGENT)
            } else {
                DESKTOP_USER_AGENT
            }
            builder.header("User-Agent", userAgent)

            // Official YouTube client POST body avoids GET throttling on /videoplayback
            builder.post(YOUTUBE_POST_BODY.toRequestBody(BINARY_MEDIA_TYPE))
        } else {
            builder.header("User-Agent", DESKTOP_USER_AGENT)
            builder.get()
        }

        return builder.build()
    }

    private fun skipFully(bytesToSkipInput: Long, dataSpec: DataSpec) {
        var remaining = bytesToSkipInput
        if (remaining <= 0L) return
        val skipBuffer = ByteArray(4096)
        val stream = inputStream ?: return
        while (remaining > 0L) {
            val toRead = min(remaining, skipBuffer.size.toLong()).toInt()
            val read = stream.read(skipBuffer, 0, toRead)
            if (read == -1) {
                throw HttpDataSourceException(
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSourceException.TYPE_OPEN
                )
            }
            remaining -= read
            bytesTransferred(read)
        }
    }

    private fun closeQuietly() {
        runCatching { response?.close() }
        response = null
    }

    companion object {
        private const val YOUTUBE_BASE_URL = "https://www.youtube.com"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0x00)
        private val BINARY_MEDIA_TYPE = "application/octet-stream".toMediaType()
    }
}
