package com.maxrave.domain.update

import kotlinx.coroutines.CancellationException

/** Safe, UI-facing categories. No secret or internal detail crosses this boundary. */
enum class UpdateFailureKind {
    MANIFEST,
    NETWORK,
    CANCELLED,
    SIZE_MISMATCH,
    CHECKSUM_MISMATCH,
    APK_IDENTITY,
    UNTRUSTED_SIGNER,
    UNSUPPORTED_VARIANT,
    STORAGE,
    INSTALLER_PERMISSION,
    INSTALLER_LAUNCH,
    UNKNOWN,
}

/** Implemented by typed failures from the update pipeline; never by message matching. */
interface UpdateFailure {
    val kind: UpdateFailureKind
}

object UpdateFailures {
    fun of(failure: Throwable?): UpdateFailureKind =
        when (failure) {
            null -> UpdateFailureKind.UNKNOWN
            is UpdateFailure -> failure.kind
            is CancellationException -> UpdateFailureKind.CANCELLED
            else -> UpdateFailureKind.UNKNOWN
        }
}
