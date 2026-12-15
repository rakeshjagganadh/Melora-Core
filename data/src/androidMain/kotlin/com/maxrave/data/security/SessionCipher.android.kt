package com.maxrave.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

actual object SessionCipher {
    private const val ALIAS = "melora_session_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec =
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(spec)
            generateKey()
        }
        return store.getKey(ALIAS, null) as SecretKey
    }

    actual fun protect(plaintext: String): String {
        if (SessionEnvelope.isProtected(plaintext)) return plaintext
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return SessionEnvelope.wrap(cipher.iv, cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8)))
    }

    actual fun reveal(stored: String): String {
        val parts = SessionEnvelope.unwrap(stored) ?: return stored
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, parts.first))
            String(cipher.doFinal(parts.second), Charsets.UTF_8)
        } catch (_: Exception) {
            // Never send an undecryptable envelope as a cookie; an empty session is harmless.
            ""
        }
    }

    actual fun isKeyUnavailable(): Boolean =
        try {
            !KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(ALIAS)
        } catch (_: Exception) {
            true
        }

    actual fun isUnrecoverable(stored: String): Boolean {
        if (!SessionEnvelope.isProtected(stored)) return false
        if (isKeyUnavailable()) return true
        val parts = SessionEnvelope.unwrap(stored) ?: return true
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, parts.first))
            cipher.doFinal(parts.second).isEmpty()
        } catch (_: javax.crypto.AEADBadTagException) {
            true
        } catch (_: Exception) {
            // A temporary keystore/crypto failure must not be treated as key loss.
            false
        }
    }
}
