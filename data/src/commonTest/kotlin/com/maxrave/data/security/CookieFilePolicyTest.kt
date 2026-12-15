package com.maxrave.data.security

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CookieFilePolicyTest {
    @Test
    fun guest_startup_deletes_stale_file() {
        assertFalse(SessionAuthPolicy.shouldWriteCookieFile(false, "", "old-cookie"))
        assertFalse(SessionAuthPolicy.shouldWriteCookieFile(false, "session", "old-cookie"))
    }

    @Test
    fun authenticated_startup_writes_only_active_session() {
        assertTrue(SessionAuthPolicy.shouldWriteCookieFile(true, "session", "active-cookie"))
    }

    @Test
    fun interrupted_account_switch_never_reuses_old_file() {
        // Cookie is set but the account record has no netscape cookie yet.
        assertFalse(SessionAuthPolicy.shouldWriteCookieFile(true, "session", null))
        assertFalse(SessionAuthPolicy.shouldWriteCookieFile(true, "session", ""))
    }

    @Test
    fun missing_file_or_session_is_safe() {
        assertFalse(SessionAuthPolicy.shouldWriteCookieFile(true, "", null))
        assertFalse(SessionAuthPolicy.shouldWriteCookieFile(false, "", null))
    }
}
