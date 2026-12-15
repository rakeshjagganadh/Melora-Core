package com.maxrave.data.update

import com.maxrave.common.Config
import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.update.UpdateFailureKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TRUSTED = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
private const val OTHER = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

class UpdateVerifierTest {
    private val artifact =
        UpdateArtifact(
            variant = "full",
            abi = "universal",
            fileName = "Melora-full-universal-release.apk",
            url = "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/Melora-full-universal-release.apk",
            sizeBytes = 100,
            sha256 = "c".repeat(64),
        )

    private val update =
        CompatibleUpdate(
            release = UpdateRelease("2.6.0", 64, "v2.6.0", artifacts = listOf(artifact)),
            artifact = artifact,
        )

    private fun info(
        packageId: String = Config.MELORA_APPLICATION_ID,
        versionCode: Int = 64,
        certs: List<String> = listOf(TRUSTED),
        abis: Set<String> = setOf("arm64-v8a"),
    ) = ApkInfo(packageId, versionCode, certs, abis)

    private fun verify(
        apk: ApkInfo?,
        marker: String? = "full",
        trusted: List<String> = listOf(TRUSTED),
    ) = verifyApk(apk, update, trusted, marker, Config.MELORA_APPLICATION_ID)

    private fun assertRejected(
        outcome: VerificationOutcome,
        kind: UpdateFailureKind,
    ) {
        assertTrue(outcome is VerificationOutcome.Rejected)
        assertEquals(kind, outcome.kind)
    }

    @Test
    fun trusted_signer_is_accepted() {
        val outcome = verify(info())
        assertTrue(outcome is VerificationOutcome.Verified)
        assertEquals(TRUSTED, outcome.apk.signingCertificate)
    }

    @Test
    fun empty_or_missing_signer_information_fails_closed() {
        assertRejected(verify(null), UpdateFailureKind.APK_IDENTITY)
        assertRejected(verify(info(certs = emptyList())), UpdateFailureKind.UNTRUSTED_SIGNER)
        assertRejected(verify(info(), trusted = emptyList()), UpdateFailureKind.UNTRUSTED_SIGNER)
    }

    @Test
    fun untrusted_and_mixed_signer_sets_are_rejected() {
        assertRejected(verify(info(certs = listOf(OTHER))), UpdateFailureKind.UNTRUSTED_SIGNER)
        val mixed = verify(info(certs = listOf(TRUSTED, OTHER)))
        assertRejected(mixed, UpdateFailureKind.UNTRUSTED_SIGNER)
        assertTrue((mixed as VerificationOutcome.Rejected).detail.isNotBlank())
    }

    @Test
    fun signing_lineage_with_only_approved_signers_is_accepted() {
        val outcome = verify(info(certs = listOf(TRUSTED, TRUSTED.uppercase())))
        assertTrue(outcome is VerificationOutcome.Verified)
    }

    @Test
    fun package_version_abi_and_marker_are_read_from_the_apk_and_policy() {
        assertRejected(verify(info(packageId = "com.spotify.music")), UpdateFailureKind.APK_IDENTITY)
        assertRejected(verify(info(versionCode = 63)), UpdateFailureKind.APK_IDENTITY)
        assertRejected(verify(info(abis = emptySet())), UpdateFailureKind.APK_IDENTITY)
        assertRejected(verify(info(), marker = null), UpdateFailureKind.UNSUPPORTED_VARIANT)
        assertRejected(verify(info(), marker = "bogus"), UpdateFailureKind.UNSUPPORTED_VARIANT)
        assertRejected(verify(info(), marker = "foss"), UpdateFailureKind.UNSUPPORTED_VARIANT)
    }

    @Test
    fun abi_specific_artifact_must_match_apk_contents() {
        val abiArtifact = artifact.copy(abi = "arm64-v8a")
        val abiUpdate = update.copy(artifact = abiArtifact, release = update.release.copy(artifacts = listOf(abiArtifact)))
        val outcome =
            verifyApk(
                apk = info(abis = setOf("x86_64")),
                update = abiUpdate,
                trustedFingerprints = listOf(TRUSTED),
                storedVariant = "full",
                expectedPackageId = Config.MELORA_APPLICATION_ID,
            )
        assertRejected(outcome, UpdateFailureKind.APK_IDENTITY)
        assertTrue((outcome as VerificationOutcome.Rejected).detail.isNotBlank())
        assertEquals(UpdateAbi.from("arm64-v8a"), UpdateAbi.ARM64_V8A)
    }
}
