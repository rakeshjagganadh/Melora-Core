package com.maxrave.data.update

import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.VerifiedUpdate
import com.maxrave.domain.update.UpdateFailureKind
import com.maxrave.domain.update.UpdateSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * One download-and-verify transaction. The repository supplies the persisted marker and the
 * trusted fingerprints from the existing trust path; everything else is decided here.
 */
internal class UpdateDownloadCoordinator(
    private val downloader: UpdateDownloader,
    private val fileStore: UpdateFileStore,
    private val apkInspector: ApkInspector,
    private val cacheDirectory: String,
    private val storedVariant: String?,
    private val trustedFingerprints: List<String>,
    private val expectedPackageId: String,
) {
    suspend fun run(
        update: CompatibleUpdate,
        currentVersionCode: Int,
        onProgress: suspend (DownloadProgress) -> Unit = {},
        onVerifying: suspend () -> Unit = {},
    ): Result<VerifiedUpdate> =
        withContext(Dispatchers.IO) {
            try {
                if (update.release.versionCode <= currentVersionCode) {
                    return@withContext Result.failure(
                        UpdateOperationException(UpdateFailureKind.APK_IDENTITY, "update is not newer than installed"),
                    )
                }
                if (!UpdateSelection.isVariantCompatible(storedVariant, update.artifact.variant)) {
                    return@withContext Result.failure(
                        UpdateOperationException(UpdateFailureKind.UNSUPPORTED_VARIANT, "variant does not match installation"),
                    )
                }
                if (trustedFingerprints.isEmpty()) {
                    return@withContext Result.failure(
                        UpdateOperationException(UpdateFailureKind.UNTRUSTED_SIGNER, "no trusted MELORA signing fingerprint"),
                    )
                }

                val downloaded = downloader.download(update.artifact, cacheDirectory, onProgress)
                onVerifying()
                try {
                    val outcome =
                        verifyApk(
                            apk = apkInspector.inspect(downloaded.path.toString()),
                            update = update,
                            trustedFingerprints = trustedFingerprints,
                            storedVariant = storedVariant,
                            expectedPackageId = expectedPackageId,
                        )
                    when (outcome) {
                        is VerificationOutcome.Rejected ->
                            return@withContext Result.failure(
                                UpdateOperationException(outcome.kind, outcome.detail),
                            )

                        is VerificationOutcome.Verified -> Unit
                    }
                    val target = fileStore.verifiedPath(cacheDirectory, update.artifact.fileName)
                    // Re-check the bytes on disk before replacing any previously verified APK.
                    fileStore.checkBytes(downloaded.path, update.artifact)
                    fileStore.promote(downloaded.path, target)
                    Result.success(
                        VerifiedUpdate(
                            release = update.release,
                            artifact = update.artifact,
                            filePath = target.toString(),
                            sizeBytes = downloaded.sizeBytes,
                            sha256 = downloaded.sha256,
                            signingCertificate = (outcome as VerificationOutcome.Verified).apk.signingCertificate,
                        ),
                    )
                } finally {
                    // No-op after promotion; removes the partial file on every failure path.
                    fileStore.discard(downloaded.path)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
}
