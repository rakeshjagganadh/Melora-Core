package com.maxrave.domain.data.model.update

/**
 * The only result a Phase 2 download may hand to a future installer.
 *
 * [filePath] points at the verified, promoted file in app-private storage; it is never a
 * temporary/partial path. All identity fields are the ones actually checked against the APK,
 * not merely copied from the manifest.
 */
data class VerifiedUpdate(
    val release: UpdateRelease,
    val artifact: UpdateArtifact,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val signingCertificate: String,
)
