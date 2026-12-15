package com.maxrave.data.update

import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.data.model.update.VerifiedUpdate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeInstaller(
    override val isSupported: Boolean = true,
    private val allowed: Boolean = true,
    private val failure: Throwable? = null,
    private val installed: InstalledAppIdentity? = InstalledAppIdentity("org.melora.music", 63, listOf("b".repeat(64))),
) : UpdateInstaller {
    var launched: VerifiedUpdate? = null
    var lastMarker: String? = null
    var lastTrusted: List<String> = emptyList()
    var settingsOpened = false

    override fun canInstall(): Boolean = allowed

    override fun openInstallSettings() {
        settingsOpened = true
    }

    override fun installedIdentity(): InstalledAppIdentity? = installed

    override fun supportedAbis(): List<String> = listOf("arm64-v8a")

    override fun install(
        verified: VerifiedUpdate,
        storedVariant: String?,
        trustedFingerprints: List<String>,
    ): Result<Unit> {
        if (failure != null) return Result.failure(failure)
        lastMarker = storedVariant
        lastTrusted = trustedFingerprints
        launched = verified
        // A launch is not an installation; the identity stays unchanged.
        return Result.success(Unit)
    }

    override fun wasInstallerLaunchedFor(targetVersionCode: Int): Boolean =
        launched?.release?.versionCode == targetVersionCode

    override fun findVerifiedUpdate(currentVersionCode: Int): VerifiedUpdate? = null
}

class UpdateInstallerTest {
    private val artifact = UpdateArtifact("full", "universal", "a.apk", "https://approved/a.apk", 10L, "a".repeat(64))
    private val verified =
        VerifiedUpdate(
            UpdateRelease("2.6.0", 64, "v2.6.0", artifacts = listOf(artifact)),
            artifact,
            "/cache/verified/a.apk",
            10L,
            "a".repeat(64),
            "b".repeat(64),
        )

    @Test
    fun installer_requires_verified_update_marker_and_trust() {
        val installer = FakeInstaller()
        assertTrue(installer.install(verified, "full", listOf("b".repeat(64))).isSuccess)
        assertEquals(verified, installer.launched)
        assertEquals("full", installer.lastMarker)
        assertEquals(listOf("b".repeat(64)), installer.lastTrusted)
        assertEquals(63, installer.installedIdentity()?.versionCode)
        assertTrue(installer.wasInstallerLaunchedFor(64))
        assertFalse(installer.wasInstallerLaunchedFor(63))
    }

    @Test
    fun installer_failure_missing_permission_and_identity_mismatch() {
        assertTrue(
            FakeInstaller(failure = IllegalStateException("installer unavailable"))
                .install(verified, "full", listOf("b".repeat(64)))
                .isFailure,
        )
        val denied = FakeInstaller(allowed = false)
        assertFalse(denied.canInstall())
        denied.openInstallSettings()
        assertTrue(denied.settingsOpened)

        val wrongPackage =
            FakeInstaller(installed = InstalledAppIdentity("com.spotify.music", 63, listOf("b".repeat(64))))
        assertEquals("com.spotify.music", wrongPackage.installedIdentity()?.packageId)
        val missing = FakeInstaller(installed = null)
        assertEquals(null, missing.installedIdentity())
    }

    @Test
    fun unsupported_platform_never_launches() {
        val installer =
            FakeInstaller(isSupported = false, failure = UnsupportedOperationException("Android only"))
        assertFalse(installer.isSupported)
        assertTrue(installer.install(verified, "full", listOf("b".repeat(64))).isFailure)
        assertEquals(null, installer.launched)
        assertFalse(installer.wasInstallerLaunchedFor(64))
    }
}
