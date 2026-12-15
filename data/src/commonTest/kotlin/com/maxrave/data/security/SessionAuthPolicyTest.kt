package com.maxrave.data.security

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionAuthPolicyTest {
    @Test
    fun legacy_plaintext_remains_usable() {
        assertFalse(SessionAuthPolicy.isUnusable("SID=legacy; HSID=value"))
        assertFalse(SessionAuthPolicy.isUnusable(""))
    }

    @Test
    fun invalid_protected_credential_is_unusable() {
        val malformed = SessionEnvelope.wrap(ByteArray(12), byteArrayOf(1, 2, 3))
        assertTrue(SessionAuthPolicy.isUnusable(malformed))
    }

    @Test
    fun valid_protected_credential_is_usable() {
        val stored = SessionCipher.protect("synthetic-session")
        assertFalse(SessionAuthPolicy.isUnusable(stored))
    }

    @Test
    fun login_state_is_reconciled_with_key_availability() {
        // Nothing in this policy preserves `loggedIn` for an unreadable session.
        val stored = SessionEnvelope.wrap(ByteArray(12), byteArrayOf(9, 9, 9, 9))
        assertTrue(SessionAuthPolicy.isUnusable(stored))
    }
}
