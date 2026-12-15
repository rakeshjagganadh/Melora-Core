package com.maxrave.domain.repository

import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.UpdateData
import com.maxrave.domain.data.model.update.UpdateManifest
import com.maxrave.domain.data.model.update.VerifiedUpdate
import com.maxrave.domain.utils.Resource
import kotlinx.coroutines.flow.Flow

interface UpdateRepository {
    fun checkForGithubReleaseUpdate(): Flow<Resource<UpdateData>>
    fun checkForFdroidUpdate(): Flow<Resource<UpdateData>>

    /** Trusted MELORA certificate fingerprints, fetched, validated and cached. */
    fun getTrustedSigningFingerprints(expectedVersion: String): Flow<Resource<List<String>>>

    /**
     * The validated MELORA manifest, or a previously validated cached copy when the network or
     * the remote manifest is unusable. No APKs are downloaded here.
     */
    fun getUpdateManifest(): Flow<Resource<UpdateManifest>>

    /**
     * Selects an approved artifact for the installed variant and this device. Uses versionCode
     * as the authority and the persisted variant marker from DataStore; returns null when
     * nothing compatible or newer exists.
     */
    suspend fun selectCompatibleUpdate(
        manifest: UpdateManifest,
        currentVersionCode: Int,
        supportedAbis: List<String>,
    ): CompatibleUpdate?

    /**
     * Downloads exactly [update], verifies the bytes and the APK itself against the manifest and
     * MELORA's trusted fingerprints, then promotes it to a verified app-private file. Returns a
     * failure for every problem; a partial APK is never exposed as a result.
     *
     * [expectedVersion] is this build's versionName, used to validate the signing-trust manifest.
     * No installation is performed here.
     */
    suspend fun downloadAndVerify(
        update: CompatibleUpdate,
        currentVersionCode: Int,
        expectedVersion: String,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onVerifying: suspend () -> Unit = {},
    ): Result<VerifiedUpdate>

    /** Plain-text release notes from an approved manifest URL. Never rendered as HTML. */
    fun getReleaseNotes(url: String): Flow<Resource<String>>
}