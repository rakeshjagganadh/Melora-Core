package com.maxrave.kotlinytmusicscraper

import com.maxrave.logger.Logger
import io.ktor.client.plugins.logging.LogLevel

/**
 * Ktor request/response logger that keeps method, URL path, status and timing diagnostics but
 * masks session credentials. Used instead of Ktor's DEFAULT logger so verbose HTTP logging cannot
 * print cookies, SAPISID hashes or account metadata.
 */
internal object RedactingLogger : io.ktor.client.plugins.logging.Logger {
    private const val TAG = "Http"
    private const val REDACTED = "<redacted>"

    private val sensitiveHeaders =
        setOf(
            "authorization",
            "cookie",
            "set-cookie",
            "proxy-authorization",
            "x-goog-visitor-id",
            "x-goog-pageid",
            "x-goog-authuser",
            "x-goog-fieldmask",
        )

    private val sensitiveJson =
        Regex(
            """(?i)"(email|name|pageId|authUser|cookie|token|access_token|refresh_token|sessionKey|channelId)"\s*:\s*("(?:[^"\\]|\\.)*"|-?\d+|true|false|null)""",
        )

    /** Pure helper so redaction can be tested without performing a request. */
    fun redact(message: String): String =
        message
            .lineSequence()
            .map(::redactLine)
            .joinToString("\n")

    private fun redactLine(line: String): String {
        val colon = line.indexOf(':')
        if (colon > 0) {
            val name = line.substring(0, colon).trim().removePrefix("> ").removePrefix("< ")
            if (name.lowercase() in sensitiveHeaders) return "$name: $REDACTED"
        }
        return sensitiveJson.replace(line) { match ->
            "${match.groupValues[1]}\":\"$REDACTED\""
        }
    }

    override fun log(message: String) {
        Logger.d(TAG, redact(message))
    }
}

/** Kept local so the logger's level choice is visible next to its redaction rules. */
internal val VERBOSE_HTTP_LOG_LEVEL = LogLevel.ALL
