package com.maxrave.kotlinytmusicscraper

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RedactingLoggerTest {
    @Test
    fun redacts_cookie_authorization_and_account_metadata() {
        val input =
            listOf(
                "REQUEST: https://music.youtube.com/youtubei/v1/browse",
                "Cookie: SID=secret-value",
                "Authorization: SAPISIDHASH 123_abc",
                "X-Goog-Authuser: 2",
                "BODY: {\"email\":\"someone@example.com\",\"pageId\":\"abc\"}",
                "RESPONSE: 200 OK",
            ).joinToString("\n")
        val out = RedactingLogger.redact(input)
        assertFalse(out.contains("secret-value"))
        assertFalse(out.contains("SAPISIDHASH 123_abc"))
        assertFalse(out.contains("someone@example.com"))
        assertTrue(out.contains("REQUEST:"))
        assertTrue(out.contains("200 OK"))
    }
}
