package com.maxrave.data.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionEnvelopeTest {
    @Test
    fun wraps_and_unwraps_iv_and_ciphertext() {
        val iv = ByteArray(12) { it.toByte() }
        val ciphertext = byteArrayOf(1, 2, 3, 4)
        val stored = SessionEnvelope.wrap(iv, ciphertext)
        assertTrue(SessionEnvelope.isProtected(stored))
        val (outIv, outCt) = checkNotNull(SessionEnvelope.unwrap(stored))
        assertTrue(iv.contentEquals(outIv))
        assertTrue(ciphertext.contentEquals(outCt))
    }

    @Test
    fun legacy_plaintext_is_not_protected() {
        assertFalse(SessionEnvelope.isProtected("SID=abc; HSID=def"))
        assertNull(SessionEnvelope.unwrap("SID=abc"))
        assertNull(SessionEnvelope.unwrap("enc:v1:00"))
    }

    @Test
    fun platform_cipher_round_trips_and_preserves_legacy_values() {
        val secret = "SID=not-a-real-session; HSID=test"
        val stored = SessionCipher.protect(secret)
        assertTrue(SessionEnvelope.isProtected(stored))
        assertEquals(secret, SessionCipher.reveal(stored))
        assertEquals("legacy-plain", SessionCipher.reveal("legacy-plain"))
        assertEquals(stored, SessionCipher.protect(stored))
    }
}
