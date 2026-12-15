package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.data.model.update.VerifiedUpdate

enum class UpdateCenterStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    READY_TO_INSTALL,
    FAILED,
    UNAVAILABLE,
}

/** All UI-visible facts. No success state is reachable from an HTTP response or installer launch. */
data class UpdateCenterState(
    val status: UpdateCenterStatus = UpdateCenterStatus.IDLE,
    val currentVersion: String = "",
    val currentVersionCode: Int = 0,
    val latest: UpdateRelease? = null,
    val artifact: UpdateArtifact? = null,
    val releaseNotes: String? = null,
    val progress: DownloadProgress? = null,
    val verified: VerifiedUpdate? = null,
    val failure: UpdateFailureKind? = null,
    val message: String? = null,
)

/** Pure transitions so status handling is testable without Android or Compose. */
object UpdateCenterReducer {
    fun checkStarted(state: UpdateCenterState) =
        state.copy(status = UpdateCenterStatus.CHECKING, message = null, failure = null, progress = null)

    fun checked(
        state: UpdateCenterState,
        release: UpdateRelease?,
        artifact: UpdateArtifact?,
        notes: String?,
        blocked: Boolean,
        error: String?,
    ): UpdateCenterState =
        when {
            error != null ->
                state.copy(
                    status = UpdateCenterStatus.FAILED,
                    message = error,
                    failure = UpdateFailureKind.MANIFEST,
                )

            blocked -> state.copy(status = UpdateCenterStatus.UNAVAILABLE, message = null, failure = null)
            release == null || artifact == null ->
                state.copy(status = UpdateCenterStatus.UP_TO_DATE, message = null, failure = null)

            else ->
                state.copy(
                    status = UpdateCenterStatus.AVAILABLE,
                    latest = release,
                    artifact = artifact,
                    releaseNotes = notes?.takeIf { it.isNotBlank() },
                    progress = null,
                    message = null,
                    failure = null,
                )
        }

    fun downloadStarted(state: UpdateCenterState) =
        state.copy(
            status = UpdateCenterStatus.DOWNLOADING,
            progress = DownloadProgress(0L, state.artifact?.sizeBytes ?: 0L),
            message = null,
            failure = null,
        )

    fun progress(
        state: UpdateCenterState,
        value: DownloadProgress,
    ) = if (state.status == UpdateCenterStatus.DOWNLOADING) state.copy(progress = value) else state

    fun verifying(state: UpdateCenterState) =
        state.copy(status = UpdateCenterStatus.VERIFYING, progress = null, message = null, failure = null)

    fun ready(
        state: UpdateCenterState,
        verified: VerifiedUpdate,
    ) =
        state.copy(
            status = UpdateCenterStatus.READY_TO_INSTALL,
            verified = verified,
            message = null,
            failure = null,
        )

    fun failed(
        state: UpdateCenterState,
        message: String,
        reason: UpdateFailureKind = UpdateFailureKind.UNKNOWN,
    ) = state.copy(status = UpdateCenterStatus.FAILED, message = message, failure = reason, progress = null)

    fun cancelled(state: UpdateCenterState) =
        state.copy(status = UpdateCenterStatus.AVAILABLE, progress = null, message = null, failure = null)

    /**
     * The only reliable success signal: the installed versionCode after returning from the system
     * installer. A launch without a version change leaves the verified APK ready, never "success".
     */
    fun resumed(
        state: UpdateCenterState,
        installedVersionCode: Int,
        restored: VerifiedUpdate?,
        installConfirmed: Boolean,
    ): UpdateCenterState =
        when {
            // Success requires the full installer-side reconciliation, not just a higher version.
            installConfirmed ->
                state.copy(
                    status = UpdateCenterStatus.UP_TO_DATE,
                    currentVersionCode = installedVersionCode,
                    verified = null,
                    message = null,
                    failure = null,
                )

            state.verified != null || restored != null ->
                state.copy(
                    status = UpdateCenterStatus.READY_TO_INSTALL,
                    verified = state.verified ?: restored,
                    message = null,
                    failure = null,
                )

            else ->
                state.copy(
                    status = UpdateCenterStatus.UP_TO_DATE,
                    currentVersionCode = maxOf(state.currentVersionCode, installedVersionCode),
                    message = null,
                    failure = null,
                )
        }
}
