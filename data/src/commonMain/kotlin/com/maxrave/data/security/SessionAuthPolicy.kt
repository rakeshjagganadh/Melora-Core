package com.maxrave.data.security

/** Pure decisions used at startup and after account changes. No credentials are logged. */
object SessionAuthPolicy {
    /**
     * A protected value is unusable only when its key is genuinely missing/unopenable or its
     * plaintext cannot be recovered. Legacy plaintext remains usable, preserving migration.
     */
    fun isUnusable(stored: String): Boolean {
        if (!SessionEnvelope.isProtected(stored)) return false
        return SessionCipher.isUnrecoverable(stored)
    }

    /** A Netscape cookie file is only valid while an authenticated session and its cookie both exist. */
    fun shouldWriteCookieFile(
        loggedIn: Boolean,
        cookie: String,
        netscapeCookie: String?,
    ): Boolean = loggedIn && cookie.isNotEmpty() && !netscapeCookie.isNullOrEmpty()
}
