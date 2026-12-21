package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.data.model.update.VerifiedUpdate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateCenterStateTest {
    private val artifact =
        UpdateArtifact("full", "universal", "a.apk", "https://example.invalid/a.apk", 100L, "a".repeat(64))
    private val release = UpdateRelease("2.6.0", 64, "v2.6.0", artifacts = listOf(artifact))
    private val verified =
        VerifiedUpdate(release, artifact, "/cache/verified/a.apk", 100L, "a".repeat(64), "b".repeat(64))
    private val initial = UpdateCenterState(currentVersion = "2.5.1", currentVersionCode = 63)

    @Test
    fun checking_to_available_to_ready_to_installed() {
        var state = UpdateCenterReducer.checkStarted(initial)
        assertEquals(UpdateCenterStatus.CHECKING, state.status)
        state = UpdateCenterReducer.checked(state, release, artifact, "notes", blocked = false, error = null)
        assertEquals(UpdateCenterStatus.AVAILABLE, state.status)
        assertEquals("notes", state.releaseNotes)

        state = UpdateCenterReducer.downloadStarted(state)
        assertEquals(UpdateCenterStatus.DOWNLOADING, state.status)
        state = UpdateCenterReducer.progress(state, DownloadProgress(50L, 100L))
        assertEquals(50L, state.progress?.downloadedBytes)
        state = UpdateCenterReducer.verifying(state)
        assertEquals(UpdateCenterStatus.VERIFYING, state.status)
        state = UpdateCenterReducer.ready(state, verified)
        assertEquals(UpdateCenterStatus.READY_TO_INSTALL, state.status)

        state =
            UpdateCenterReducer.resumed(
                state,
                installedVersionCode = 64,
                restored = null,
                installConfirmed = true,
            )
        assertEquals(UpdateCenterStatus.UP_TO_DATE, state.status)
        assertEquals(64, state.currentVersionCode)
        assertTrue(state.verified == null)
    }

    @Test
    fun download_failure_can_be_retried_without_success() {
        var state = UpdateCenterReducer.downloadStarted(
            UpdateCenterReducer.checked(initial, release, artifact, null, blocked = false, error = null),
        )
        state = UpdateCenterReducer.failed(state, "connection lost", UpdateFailureKind.NETWORK)
        assertEquals(UpdateCenterStatus.FAILED, state.status)
        assertEquals(UpdateFailureKind.NETWORK, state.failure)
        state = UpdateCenterReducer.checkStarted(state)
        state = UpdateCenterReducer.checked(state, release, artifact, null, blocked = false, error = null)
        assertEquals(UpdateCenterStatus.AVAILABLE, state.status)
        assertTrue(state.failure == null)
    }

    @Test
    fun cancelled_download_returns_to_available_not_ready() {
        var state = UpdateCenterReducer.downloadStarted(
            UpdateCenterReducer.checked(initial, release, artifact, null, blocked = false, error = null),
        )
        state = UpdateCenterReducer.cancelled(state)
        assertEquals(UpdateCenterStatus.AVAILABLE, state.status)
        assertTrue(state.progress == null)
        assertTrue(state.verified == null)
    }

    @Test
    fun distribution_policy_and_missing_marker_block_updates() {
        val blocked = UpdateCenterReducer.checked(initial, null, null, null, blocked = true, error = null)
        assertEquals(UpdateCenterStatus.UNAVAILABLE, blocked.status)
        assertTrue(UpdateSelection.isVariantCompatible(null, "full") == false)
        assertTrue(UpdateSelection.isVariantCompatible("bogus", "full") == false)
        assertTrue(UpdateSelection.isVariantCompatible("foss", "full") == false)
        assertTrue(UpdateSelection.isVariantCompatible("foss", "foss") == false)
        assertTrue(UpdateSelection.isVariantCompatible("full", "full") == true)
        assertTrue(UpdateSelection.isVariantCompatible("full", "foss") == false)
    }

    @Test
    fun failed_check_is_failed_not_up_to_date() {
        var state = UpdateCenterReducer.checkStarted(initial)
        state = UpdateCenterReducer.failed(state, "NETWORK", UpdateFailureKind.NETWORK)
        assertEquals(UpdateCenterStatus.FAILED, state.status)
        assertEquals(UpdateFailureKind.NETWORK, state.failure)
        state = UpdateCenterReducer.failed(state, "MANIFEST", UpdateFailureKind.MANIFEST)
        assertEquals(UpdateCenterStatus.FAILED, state.status)
        assertEquals(UpdateFailureKind.MANIFEST, state.failure)
    }

    @Test
    fun version_change_without_confirmation_is_never_reported_as_success() {
        val ready = UpdateCenterReducer.ready(initial, verified)
        val resumed =
            UpdateCenterReducer.resumed(
                ready,
                installedVersionCode = 65,
                restored = null,
                installConfirmed = false,
            )
        assertEquals(UpdateCenterStatus.READY_TO_INSTALL, resumed.status)
        assertEquals(verified, resumed.verified)
    }

    @Test
    fun resume_without_version_change_keeps_verified_apk_ready() {
        val ready = UpdateCenterReducer.ready(initial, verified)
        val resumed =
            UpdateCenterReducer.resumed(
                ready,
                installedVersionCode = 63,
                restored = null,
                installConfirmed = false,
            )
        assertEquals(UpdateCenterStatus.READY_TO_INSTALL, resumed.status)
        assertEquals(verified, resumed.verified)
    }
}
