package com.cleantube.app.core.auth

import java.security.MessageDigest

object SapisidHashGenerator {

    private const val YOUTUBE_ORIGIN = "https://www.youtube.com"

    fun parseCookies(cookieHeader: String?): Map<String, String> {
        if (cookieHeader.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        cookieHeader.split(';').forEach { part ->
            val trimmed = part.trim()
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex > 0) {
                val key = trimmed.substring(0, eqIndex).trim()
                val value = trimmed.substring(eqIndex + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    result[key] = value
                }
            }
        }
        return result
    }

    fun mergeCookies(vararg rawCookieHeaders: String?): String {
        val merged = linkedMapOf<String, String>()
        rawCookieHeaders.forEach { header ->
            parseCookies(header).forEach { (key, value) ->
                merged[key] = value
            }
        }
        return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    fun hasAuthCookies(cookieHeader: String?): Boolean {
        val cookies = parseCookies(cookieHeader)
        return cookies.containsKey("SAPISID") ||
            cookies.containsKey("__Secure-3PAPISID") ||
            cookies.containsKey("__Secure-1PAPISID")
    }

    fun hasFullSessionCookies(cookieHeader: String?): Boolean {
        val cookies = parseCookies(cookieHeader)
        val hasApiSid = cookies.containsKey("SAPISID") ||
            cookies.containsKey("__Secure-3PAPISID") ||
            cookies.containsKey("__Secure-1PAPISID")
        val hasSid = cookies.containsKey("SID") ||
            cookies.containsKey("__Secure-3PSID") ||
            cookies.containsKey("__Secure-1PSID")
        return hasApiSid && hasSid
    }

    fun buildAuthorizationHeader(
        cookieHeader: String,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
        origin: String = YOUTUBE_ORIGIN
    ): String? {
        val cookies = parseCookies(cookieHeader)
        val sapisid = cookies["SAPISID"]
            ?: cookies["__Secure-3PAPISID"]
            ?: cookies["__Secure-1PAPISID"]
            ?: return null

        val parts = mutableListOf<String>()
        parts.add("SAPISIDHASH ${epochSeconds}_${sha1Hex("$epochSeconds $sapisid $origin")}")

        cookies["__Secure-1PAPISID"]?.let { p1 ->
            parts.add("SAPISID1PHASH ${epochSeconds}_${sha1Hex("$epochSeconds $p1 $origin")}")
        }
        cookies["__Secure-3PAPISID"]?.let { p3 ->
            parts.add("SAPISID3PHASH ${epochSeconds}_${sha1Hex("$epochSeconds $p3 $origin")}")
        }

        return parts.joinToString(" ")
    }

    fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4])
            hex.append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
