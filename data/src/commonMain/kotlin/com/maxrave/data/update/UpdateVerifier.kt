package com.maxrave.data.update

import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.trust.MeloraTrust
import com.maxrave.domain.update.UpdateFailureKind
import com.maxrave.domain.update.UpdateSelection

/** What was actually established from the APK file, not from the manifest. */
internal data class ApkVerification(
    val signingCertificate: String,
)

internal sealed interface VerificationOutcome {
    data class Verified(
        val apk: ApkVerification,
    ) : VerificationOutcome

    data class Rejected(
        val kind: UpdateFailureKind,
        val detail: String,
    ) : VerificationOutcome
}

/**
 * Every check here uses the downloaded APK itself. Manifest metadata alone can never make a file
 * trusted, and an empty/unusable trust set always rejects.
 */
internal fun verifyApk(
    apk: ApkInfo?,
    update: CompatibleUpdate,
    trustedFingerprints: List<String>,
    storedVariant: String?,
    expectedPackageId: String,
): VerificationOutcome {
    fun reject(
        kind: UpdateFailureKind,
        detail: String,
    ) = VerificationOutcome.Rejected(kind, detail)

    if (apk == null) return reject(UpdateFailureKind.APK_IDENTITY, "file is not a readable APK")
    if (apk.packageId != expectedPackageId) {
        return reject(UpdateFailureKind.APK_IDENTITY, "APK package id does not match MELORA")
    }
    if (apk.versionCode != update.release.versionCode) {
        return reject(UpdateFailureKind.APK_IDENTITY, "APK version code does not match the release")
    }

    // Reusing MeloraTrust here is deliberate: there is no second pin or trust file.
    if (trustedFingerprints.isEmpty()) {
        return reject(UpdateFailureKind.UNTRUSTED_SIGNER, "no trusted MELORA signing fingerprint")
    }
    if (apk.signingCertificates.isEmpty()) {
        return reject(UpdateFailureKind.UNTRUSTED_SIGNER, "APK has no signer certificate")
    }
    if (!MeloraTrust.matches(apk.signingCertificates, trustedFingerprints)) {
        return reject(UpdateFailureKind.UNTRUSTED_SIGNER, "APK signing certificate is not approved for MELORA")
    }
    val expected = trustedFingerprints.map { it.trim().lowercase() }.toSet()
    val normalized = apk.signingCertificates.map { it.trim().lowercase() }
    // Multiple signers (e.g. an unexpected signing lineage) are only acceptable when every one
    // of them is MELORA-approved; a single unknown signer is never enough to pass.
    if (normalized.any { it !in expected }) {
        return reject(UpdateFailureKind.UNTRUSTED_SIGNER, "APK contains an unapproved signer")
    }
    val matched = normalized.first()

    if (!UpdateSelection.isVariantCompatible(storedVariant, update.artifact.variant)) {
        return reject(UpdateFailureKind.UNSUPPORTED_VARIANT, "distribution variant does not match this installation")
    }

    val abi = UpdateAbi.from(update.artifact.abi)
        ?: return reject(UpdateFailureKind.APK_IDENTITY, "artifact ABI is not recognised")
    if (abi == UpdateAbi.UNIVERSAL) {
        if (apk.abis.isEmpty()) return reject(UpdateFailureKind.APK_IDENTITY, "APK declares no supported ABI")
    } else if (update.artifact.abi !in apk.abis) {
        return reject(UpdateFailureKind.APK_IDENTITY, "APK ABI does not match the artifact metadata")
    }

    return VerificationOutcome.Verified(ApkVerification(matched))
}
