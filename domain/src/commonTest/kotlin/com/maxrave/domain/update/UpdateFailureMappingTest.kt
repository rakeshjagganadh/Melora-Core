package com.maxrave.domain.update

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals

private class TypedFailure(
    override val kind: UpdateFailureKind,
) : Exception("deliberately misleading: manifest download checksum"),
    UpdateFailure

class UpdateFailureMappingTest {
    @Test
    fun every_typed_category_maps_without_reading_the_message() {
        UpdateFailureKind.entries.forEach { kind ->
            assertEquals(kind, UpdateFailures.of(TypedFailure(kind)))
        }
    }

    @Test
    fun message_text_never_influences_classification() {
        assertEquals(
            UpdateFailureKind.CHECKSUM_MISMATCH,
            UpdateFailures.of(TypedFailure(UpdateFailureKind.CHECKSUM_MISMATCH)),
        )
        assertEquals(
            UpdateFailureKind.MANIFEST,
            UpdateFailures.of(TypedFailure(UpdateFailureKind.MANIFEST)),
        )
        assertEquals(UpdateFailureKind.UNKNOWN, UpdateFailures.of(Exception("checksum manifest size variant")))
        assertEquals(UpdateFailureKind.UNKNOWN, UpdateFailures.of(null))
    }

    @Test
    fun cancellation_and_untyped_failures_stay_distinct() {
        assertEquals(UpdateFailureKind.CANCELLED, UpdateFailures.of(CancellationException()))
        assertEquals(UpdateFailureKind.UNKNOWN, UpdateFailures.of(IllegalStateException("no category")))
    }

    @Test
    fun reducer_preserves_the_typed_failure_for_ui_mapping() {
        val state = UpdateCenterReducer.failed(UpdateCenterState(), "safe detail", UpdateFailureKind.UNTRUSTED_SIGNER)
        assertEquals(UpdateFailureKind.UNTRUSTED_SIGNER, state.failure)
        assertEquals(UpdateCenterStatus.FAILED, state.status)
    }
}
