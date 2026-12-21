package com.maxrave.domain.data.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerErrorClassifierTest {
    @Test
    fun `timeout and connection failures are network`() {
        assertEquals(
            PlayerErrorKind.NETWORK,
            PlayerErrorClassifier.classify("ERROR_CODE_TIMEOUT"),
        )
        assertEquals(
            PlayerErrorKind.NETWORK,
            PlayerErrorClassifier.classify("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"),
        )
        assertEquals(
            PlayerErrorKind.NETWORK,
            PlayerErrorClassifier.classify("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"),
        )
    }

    @Test
    fun `unresolved stream is an unavailable source, not a network failure`() {
        assertEquals(
            PlayerErrorKind.UNAVAILABLE_SOURCE,
            PlayerErrorClassifier.classify(
                "ERROR_CODE_IO_UNSPECIFIED",
                detail = "IOException: Failed to resolve stream URL for abc123 <- ",
            ),
        )
        assertEquals(
            PlayerErrorKind.UNAVAILABLE_SOURCE,
            PlayerErrorClassifier.classify(
                "ERROR_UNKNOWN",
                message = "Can not extract playable URL or playback error",
            ),
        )
    }

    @Test
    fun `http refusal is restricted`() {
        assertEquals(
            PlayerErrorKind.RESTRICTED,
            PlayerErrorClassifier.classify(
                "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
                detail = "InvalidResponseCodeException: Response code: 403",
            ),
        )
        assertEquals(
            PlayerErrorKind.RESTRICTED,
            PlayerErrorClassifier.classify(
                "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
                detail = "InvalidResponseCodeException: Response code: 401",
            ),
        )
    }

    @Test
    fun `other http statuses fall through to the network bucket by code name`() {
        // Only 401/403 are restricted; any other HTTP failure arrives under the generic
        // network code name and is reported as a connection problem.
        assertEquals(
            PlayerErrorKind.NETWORK,
            PlayerErrorClassifier.classify(
                "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
                detail = "InvalidResponseCodeException: Response code: 500",
            ),
        )
    }

    @Test
    fun `unknown codes stay generic`() {
        assertEquals(
            PlayerErrorKind.GENERIC,
            PlayerErrorClassifier.classify("ERROR_CODE_PARSING_CONTAINER_MALFORMED"),
        )
        assertEquals(
            PlayerErrorKind.GENERIC,
            PlayerErrorClassifier.classify("ERROR_CODE_DECODER_INIT_FAILED"),
        )
    }
}
