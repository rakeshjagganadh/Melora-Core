package com.maxrave.data.update

import com.maxrave.domain.data.model.update.VerifiedUpdate

/** Identity of the installed app, read from the installed package itself. */
data class InstalledAppIdentity(
    val packageId: String,
    val versionCode: Int,
    val signingCertificates: List<String>,
)

/**
 * Bridge to the platform's package installer. Accepts only a [VerifiedUpdate], and re-checks the
 * file before launching. [install] returns success only for the launch itself — never for the
 * installation — because Android confirms installation in its own UI.
 */
interface UpdateInstaller {
    val isSupported: Boolean

    /** Android 8+ requires the user to allow installs from this app in system settings. */
    fun canInstall(): Boolean

    fun openInstallSettings()

    /** Null when the installed package cannot be identified. */
    fun installedIdentity(): InstalledAppIdentity?

    /** Device ABI preference order, used by Phase 1 artifact selection. */
    fun supportedAbis(): List<String>

    /**
     * Re-verifies the APK against BOTH the recorded verification and the trusted fingerprints
     * passed in from the existing trust path, then launches the system installer.
     */
    fun install(
        verified: VerifiedUpdate,
        storedVariant: String?,
        trustedFingerprints: List<String>,
    ): Result<Unit>

    /** True only when this process actually launched the installer for this target versionCode. */
    fun wasInstallerLaunchedFor(targetVersionCode: Int): Boolean

    /** Rebuilds a verified result after process recreation; null when nothing is reusable. */
    fun findVerifiedUpdate(currentVersionCode: Int): VerifiedUpdate?
}

expect fun platformUpdateInstaller(): UpdateInstaller
