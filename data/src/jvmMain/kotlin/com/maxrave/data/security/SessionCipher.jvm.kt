package com.maxrave.data.security

import com.maxrave.data.io.getHomeFolderPath
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
/**
 * Desktop fallback: AES-GCM with a key held in a local PKCS#12 keystore. This is not an OS
 * keychain/DPAPI integration; it still removes plaintext credentials from preferences, the database
 * and the cookie file. The keystore and its randomly generated password file are created in the
 * app-private `~/.simpmusic` directory with owner-only permissions where the OS supports them.
 */
actual object SessionCipher {
    private const val ALIAS = "melora-session-key-v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENV_PASSWORD = "MELORA_DESKTOP_KEYSTORE_PASSWORD"

    private val lock = Any()

    private fun files(): Pair<File, File> {
        val dir = File(getHomeFolderPath(listOf(".simpmusic")))
        dir.mkdirs()
        return File(dir, "session-keystore.p12") to File(dir, "session-keystore.pass")
    }

    private fun password(passwordFile: File): CharArray {
        System.getenv(ENV_PASSWORD)?.takeIf { it.isNotEmpty() }?.let { return it.toCharArray() }
        if (passwordFile.exists()) {
            val stored = passwordFile.readText().trim()
            if (stored.isNotEmpty()) return stored.toCharArray()
        }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val generated = Base64.getEncoder().encodeToString(bytes)
        passwordFile.writeText(generated)
        runCatching {
            passwordFile.setReadable(false, false)
            passwordFile.setWritable(false, false)
            passwordFile.setReadable(true, true)
            passwordFile.setWritable(true, true)
        }
        return generated.toCharArray()
    }

    private fun key(): SecretKey =
        synchronized(lock) {
            val (storeFile, passwordFile) = files()
            val pw = password(passwordFile)
            val store = KeyStore.getInstance("PKCS12").apply {
                if (storeFile.exists()) load(storeFile.inputStream(), pw) else load(null, pw)
            }
            (store.getKey(ALIAS, pw) as? SecretKey)?.let { return@synchronized it }
            val generated =
                KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val protection = KeyStore.PasswordProtection(pw)
            store.setEntry(ALIAS, KeyStore.SecretKeyEntry(generated), protection)
            store.store(storeFile.outputStream(), pw)
            runCatching {
                storeFile.setReadable(false, false)
                storeFile.setWritable(false, false)
                storeFile.setReadable(true, true)
                storeFile.setWritable(true, true)
            }
            generated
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
            val (storeFile, passwordFile) = files()
            !storeFile.exists() || !passwordFile.exists()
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
            // Temporary keystore/password failure: leave the session alone this run.
            false
        }
    }
}
