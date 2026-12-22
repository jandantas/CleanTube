package com.cleantube.app.core.network

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OkHttpDownloader @Inject constructor(
    private val client: OkHttpClient
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBuilder = OkHttpRequest.Builder().url(url)

        var hasUserAgent = false
        var hasAcceptLanguage = false
        var hasCookie = false
        var contentType: String? = null

        headers.forEach { (headerName, headerValues) ->
            if (headerName.isNullOrBlank()) return@forEach
            when {
                headerName.equals(HEADER_USER_AGENT, ignoreCase = true) -> hasUserAgent = true
                headerName.equals(HEADER_ACCEPT_LANGUAGE, ignoreCase = true) -> hasAcceptLanguage = true
                headerName.equals(HEADER_COOKIE, ignoreCase = true) -> hasCookie = true
                headerName.equals(HEADER_CONTENT_TYPE, ignoreCase = true) -> {
                    contentType = headerValues.firstOrNull { !it.isNullOrBlank() }
                }
            }
            if (headerValues.size > 1) {
                requestBuilder.removeHeader(headerName)
                headerValues.forEach { value ->
                    if (value != null) {
                        requestBuilder.addHeader(headerName, value)
                    }
                }
            } else if (headerValues.size == 1) {
                val singleValue = headerValues[0]
                if (singleValue != null) {
                    requestBuilder.header(headerName, singleValue)
                }
            }
        }

        if (!hasUserAgent) {
            requestBuilder.header(HEADER_USER_AGENT, DEFAULT_USER_AGENT)
        }
        if (!hasAcceptLanguage) {
            requestBuilder.header(HEADER_ACCEPT_LANGUAGE, DEFAULT_ACCEPT_LANGUAGE)
        }
        if (!hasCookie) {
            requestBuilder.header(HEADER_COOKIE, DEFAULT_CONSENT_COOKIE)
        }

        val okRequest = when (httpMethod.uppercase()) {
            "GET" -> requestBuilder.get().build()
            "HEAD" -> requestBuilder.head().build()
            "POST" -> {
                val body: RequestBody = (dataToSend ?: ByteArray(0))
                    .toRequestBody(contentType?.toMediaTypeOrNull())
                requestBuilder.post(body).build()
            }
            else -> {
                val body: RequestBody? = dataToSend?.toRequestBody(contentType?.toMediaTypeOrNull())
                requestBuilder.method(httpMethod, body).build()
            }
        }

        client.newCall(okRequest).execute().use { response ->
            if (response.code == HTTP_TOO_MANY_REQUESTS) {
                throw ReCaptchaException("reCaptcha Challenge requested (HTTP 429)", url)
            }

            val bodyString = if (httpMethod.equals("HEAD", ignoreCase = true)) {
                ""
            } else {
                response.body?.string().orEmpty()
            }

            val latestUrl = response.request.url.toString()
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                bodyString,
                latestUrl
            )
        }
    }

    companion object {
        private const val HEADER_USER_AGENT = "User-Agent"
        private const val HEADER_ACCEPT_LANGUAGE = "Accept-Language"
        private const val HEADER_COOKIE = "Cookie"
        private const val HEADER_CONTENT_TYPE = "Content-Type"

        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val DEFAULT_ACCEPT_LANGUAGE = "pt-BR,pt;q=0.9,en;q=0.8"
        private const val DEFAULT_CONSENT_COOKIE = "SOCS=CAI"

        private const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
