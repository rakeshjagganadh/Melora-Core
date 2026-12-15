package com.maxrave.data.update

import com.maxrave.domain.update.UpdateFailure
import com.maxrave.domain.update.UpdateFailureKind

/** Typed failure for verification and installer pre-checks; no user-facing text is derived from [message]. */
internal class UpdateOperationException(
    override val kind: UpdateFailureKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause), UpdateFailure
