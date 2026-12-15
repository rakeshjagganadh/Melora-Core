package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateManifest

/** Synthetic manifests only. No download URL here names a real published MELORA asset. */
object UpdateFixtures {
    const val PACKAGE_ID = "org.melora.music"

    val GOOD_SHA: String = "a".repeat(64)

    val NOTES =
        """{"en":"https://raw.githubusercontent.com/rakeshjagganadh/Melora/main/changelogs/2.6.0/en-US.md"}"""

    val LEGACY_PACKAGES =
        """[{"versionName":"2.5.1","versionCode":63},{"versionName":"2.6.0","versionCode":64}]"""

    fun artifact(
        variant: String = "full",
        abi: String = "universal",
        sha256: String = GOOD_SHA,
        sizeBytes: Long = 12_345_678L,
        fileName: String = "Melora-full-universal-release.apk",
        url: String = "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/Melora-full-universal-release.apk",
    ): String =
        """{"variant":"$variant","abi":"$abi","fileName":"$fileName","url":"$url","sizeBytes":$sizeBytes,"sha256":"$sha256"}"""

    /** [artifacts] and [releases] are the inner comma-separated lists. */
    fun release(
        versionName: String = "2.6.0",
        versionCode: Int = 64,
        tag: String = "v2.6.0",
        artifacts: String = artifact(),
        notes: String = NOTES,
    ): String =
        """{"versionName":"$versionName","versionCode":$versionCode,"tag":"$tag","publishedAt":"2026-12-10T00:00:00Z","minAppVersion":"2.5.1","releaseNotes":$notes,"artifacts":[$artifacts]}"""

    fun manifestJson(
        schema: Int = 2,
        packageId: String = PACKAGE_ID,
        legacyPackageName: String = PACKAGE_ID,
        channel: String = "stable",
        suggestedVersionCode: Int = 64,
        packages: String = LEGACY_PACKAGES,
        releases: String = release(),
    ): String =
        """{"schemaVersion":$schema,"packageId":"$packageId","packageName":"$legacyPackageName","channel":"$channel","suggestedVersionCode":$suggestedVersionCode,"packages":$packages,"releases":[$releases]}"""

    /** Exactly the shape currently shipped in distribution/updates.json: no offered releases. */
    val productionJson =
        """{"schemaVersion":2,"packageId":"org.melora.music","packageName":"org.melora.music","channel":"stable","suggestedVersionCode":63,"packages":[{"versionName":"2.5.1","versionCode":63}],"releases":[]}"""

    val validManifest: UpdateManifest
        get() = checkNotNull(UpdateManifestParser.parse(manifestJson(), PACKAGE_ID))
}
