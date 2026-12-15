package com.maxrave.data.security

/**
 * Wire format for credentials protected at rest. A value without the prefix is legacy plaintext
 * and is read as-is so an upgrade never logs a user out.
 */
object SessionEnvelope {
    private const val PREFIX = "enc:v1:"

    fun wrap(
        iv: ByteArray,
        ciphertext: ByteArray,
    ): String = PREFIX + (iv + ciphertext).toHex()

    fun isProtected(value: String): Boolean = value.startsWith(PREFIX)

    fun unwrap(value: String): Pair<ByteArray, ByteArray>? {
        if (!isProtected(value)) return null
        val raw = runCatching { hexToBytes(value.removePrefix(PREFIX)) }.getOrNull() ?: return null
        if (raw.size <= 12) return null
        return raw.copyOfRange(0, 12) to raw.copyOfRange(12, raw.size)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun hexToBytes(value: String): ByteArray {
        require(value.length % 2 == 0)
        return ByteArray(value.length / 2) { i ->
            value.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}

/** Platform-backed AES-GCM protection for YouTube session credentials. */
expect object SessionCipher {
    fun protect(plaintext: String): String
    fun reveal(stored: String): String

    /** True only when the platform key is missing or cannot be opened — not for transient I/O. */
    fun isKeyUnavailable(): Boolean

    /** True for a definite invalid credential/key, false for a temporary crypto/storage failure. */
    fun isUnrecoverable(stored: String): Boolean
}
