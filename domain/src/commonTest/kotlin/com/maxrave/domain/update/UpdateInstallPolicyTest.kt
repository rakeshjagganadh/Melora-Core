package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.data.model.update.VerifiedUpdate
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateInstallPolicyTest {
    private val root = "/data/user/0/org.melora.music/cache/melora-updates"
    private val artifact = UpdateArtifact("full", "universal", "a.apk", "https://approved/a.apk", 10L, "a".repeat(64))
    private val verified =
        VerifiedUpdate(
            UpdateRelease("2.6.0", 64, "v2.6.0", artifacts = listOf(artifact)),
            artifact,
            "$root/verified/a.apk",
            10L,
            "a".repeat(64),
            "b".repeat(64),
        )

    @Test
    fun only_the_pipelines_verified_path_is_accepted() {
        assertTrue(UpdateInstallPolicy.isExpectedVerifiedFile(verified.filePath, root, "a.apk"))
        assertFalse(UpdateInstallPolicy.isExpectedVerifiedFile("$root/a.apk", root, "a.apk"))
        assertFalse(UpdateInstallPolicy.isExpectedVerifiedFile("/sdcard/download/a.apk", root, "a.apk"))
        assertFalse(UpdateInstallPolicy.isExpectedVerifiedFile("$root/verified/../a.apk", root, "a.apk"))
        assertFalse(UpdateInstallPolicy.isExpectedVerifiedFile("$root/verified/b.apk", root, "a.apk"))
        assertFalse(UpdateInstallPolicy.isExpectedVerifiedFile("", root, "a.apk"))
    }

    @Test
    fun pre_install_identity_must_match_the_recorded_verification() {
        val good =
            UpdateInstallPolicy.matchesRecordedIdentity(
                verified,
                10L,
                "a".repeat(64),
                "org.melora.music",
                64,
                listOf("b".repeat(64)),
                "org.melora.music",
            )
        assertTrue(good)
        assertFalse(
            UpdateInstallPolicy.matchesRecordedIdentity(
                verified,
                9L,
                "a".repeat(64),
                "org.melora.music",
                64,
                listOf("b".repeat(64)),
                "org.melora.music",
            ),
        )
        assertFalse(
            UpdateInstallPolicy.matchesRecordedIdentity(
                verified,
                10L,
                "c".repeat(64),
                "org.melora.music",
                64,
                listOf("b".repeat(64)),
                "org.melora.music",
            ),
        )
        assertFalse(
            UpdateInstallPolicy.matchesRecordedIdentity(
                verified,
                10L,
                "a".repeat(64),
                "com.spotify.music",
                64,
                listOf("b".repeat(64)),
                "org.melora.music",
            ),
        )
        assertFalse(
            UpdateInstallPolicy.matchesRecordedIdentity(
                verified,
                10L,
                "a".repeat(64),
                "org.melora.music",
                63,
                listOf("b".repeat(64)),
                "org.melora.music",
            ),
        )
        assertFalse(
            UpdateInstallPolicy.matchesRecordedIdentity(
                verified,
                10L,
                "a".repeat(64),
                "org.melora.music",
                64,
                listOf("c".repeat(64)),
                "org.melora.music",
            ),
        )
    }

    @Test
    fun installation_success_requires_launch_identity_version_trust_and_full_marker() {
        fun confirmed(
            launched: Boolean = true,
            packageId: String? = "org.melora.music",
            version: Int = 64,
            certs: List<String> = listOf("b".repeat(64)),
            trusted: List<String> = listOf("b".repeat(64)),
            marker: String? = "full",
        ) =
            UpdateInstallPolicy.isInstallationConfirmed(
                launchedForTarget = launched,
                installedPackageId = packageId,
                installedVersionCode = version,
                installedCertificates = certs,
                targetVersionCode = 64,
                trustedFingerprints = trusted,
                storedVariant = marker,
                expectedPackageId = "org.melora.music",
            )

        assertTrue(confirmed())
        assertFalse(confirmed(launched = false), "version change from another path is not success")
        assertFalse(confirmed(packageId = "com.spotify.music"))
        assertFalse(confirmed(packageId = null))
        assertFalse(confirmed(version = 63))
        assertFalse(confirmed(certs = listOf("c".repeat(64))))
        assertFalse(confirmed(trusted = emptyList()))
        assertFalse(confirmed(marker = "foss"))
        assertFalse(confirmed(marker = null))
        assertFalse(confirmed(marker = "bogus"))
    }
}
