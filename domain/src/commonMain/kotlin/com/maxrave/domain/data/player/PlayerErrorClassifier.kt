package com.maxrave.domain.data.player

/** What kind of playback failure this was, for choosing an honest user-facing message. */
enum class PlayerErrorKind {
    /** The connection itself failed or timed out. */
    NETWORK,

    /** No stream URL could be resolved for this track (source/refusal, not the connection). */
    UNAVAILABLE_SOURCE,

    /** The source answered but refused the request (HTTP 401/403: sign-in or region). */
    RESTRICTED,

    /** Anything else (decoding, parsing, …). */
    GENERIC,
}

/**
 * Buckets a [PlayerError] by its player error name and sanitized cause detail.
 * The resolution path reports its own failure as an `IOException("Failed to resolve
 * stream URL …")`, which Media3 surfaces as `ERROR_CODE_IO_UNSPECIFIED`; the crossfade
 * adapter's own extraction marker is `ERROR_UNKNOWN`. Both mean "no usable source",
 * which used to be shown to the user as a network timeout.
 */
object PlayerErrorClassifier {
    fun classify(
        errorCodeName: String,
        message: String? = null,
        detail: String? = null,
    ): PlayerErrorKind {
        val cause = detail.orEmpty()
        val text = message.orEmpty()
        return when {
            "Failed to resolve stream URL" in cause ||
                "Can not extract playable URL" in text ||
                errorCodeName == "ERROR_UNKNOWN" -> PlayerErrorKind.UNAVAILABLE_SOURCE

            "InvalidResponseCode" in cause &&
                Regex("""\b(401|403)\b""").containsMatchIn(cause) -> PlayerErrorKind.RESTRICTED

            errorCodeName.contains("TIMEOUT") ||
                errorCodeName.contains("NETWORK_CONNECTION_FAILED") ||
                errorCodeName.contains("IO_NETWORK") -> PlayerErrorKind.NETWORK

            else -> PlayerErrorKind.GENERIC
        }
    }
}
