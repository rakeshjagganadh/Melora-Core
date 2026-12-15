package com.maxrave.data.update

import com.maxrave.domain.data.model.update.VerifiedUpdate

actual fun platformUpdateInstaller(): UpdateInstaller =
    object : UpdateInstaller {
        override val isSupported: Boolean = false

        override fun canInstall(): Boolean = false

        override fun openInstallSettings() = Unit

        override fun installedIdentity(): InstalledAppIdentity? = null

        override fun supportedAbis(): List<String> = emptyList()

        override fun install(
            verified: VerifiedUpdate,
            storedVariant: String?,
            trustedFingerprints: List<String>,
        ): Result<Unit> = Result.failure(UnsupportedOperationException("APK installation is Android-only"))

        override fun wasInstallerLaunchedFor(targetVersionCode: Int): Boolean = false

        override fun findVerifiedUpdate(currentVersionCode: Int): VerifiedUpdate? = null
    }
