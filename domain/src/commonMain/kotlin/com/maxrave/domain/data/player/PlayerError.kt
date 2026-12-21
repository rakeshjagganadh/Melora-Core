package com.maxrave.domain.data.player

/**
 * Generic player error wrapper
 */
data class PlayerError(
    val errorCode: Int,
    val errorCodeName: String,
    val message: String?,
    /**
     * Sanitized cause detail (exception chain class names/messages, never URLs or
     * credentials) so the UI can tell a dead source apart from a network failure
     * instead of blaming the connection for every error.
     */
    val detail: String? = null,
)