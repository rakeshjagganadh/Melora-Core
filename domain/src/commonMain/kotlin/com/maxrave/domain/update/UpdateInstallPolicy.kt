package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.VerifiedUpdate
import com.maxrave.domain.trust.MeloraTrust

/** Checks performed again immediately before handing a file to the system installer. */
object UpdateInstallPolicy {
    /** A verified APK must be exactly the pipeline's own file, never a copied or user path. */
    fun isExpectedVerifiedFile(
        filePath: String,
        cacheRoot: String,
        fileName: String,
    ): Boolean {
        if (filePath.isBlank() || fileName.isBlank()) return false
        val path = filePath.replace('\\', '/')
        val root = cacheRoot.replace('\\', '/').trimEnd('/')
        if (path.contains("..") || path.contains("/./") || path.contains("//")) return false
        return path == "$root/verified/$fileName"
    }

    /** Identity is the recorded, already-trusted result — not manifest metadata alone. */
    fun matchesRecordedIdentity(
        verified: VerifiedUpdate,
        actualSize: Long,
        actualSha256: String,
        apkPackageId: String,
        apkVersionCode: Int,
        apkCertificates: List<String>,
        expectedPackageId: String,
    ): Boolean =
        actualSize == verified.sizeBytes &&
            actualSha256.equals(verified.sha256, ignoreCase = true) &&
            apkPackageId == expectedPackageId &&
            apkVersionCode == verified.release.versionCode &&
            apkCertificates.any { it.equals(verified.signingCertificate, ignoreCase = true) }

    /**
     * Installation success is only established when the installer was launched for this target
     * AND the installed app is MELORA at an adequate version with a trusted signer and the
     * expected distribution. A version increase from any other path is not success.
     */
    fun isInstallationConfirmed(
        launchedForTarget: Boolean,
        installedPackageId: String?,
        installedVersionCode: Int,
        installedCertificates: List<String>,
        targetVersionCode: Int,
        trustedFingerprints: List<String>,
        storedVariant: String?,
        expectedPackageId: String,
    ): Boolean =
        launchedForTarget &&
            installedPackageId == expectedPackageId &&
            installedVersionCode >= targetVersionCode &&
            targetVersionCode > 0 &&
            trustedFingerprints.isNotEmpty() &&
            MeloraTrust.matches(installedCertificates, trustedFingerprints) &&
            storedVariant == "full"
}
