package com.maxrave.domain.data.model.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Android distribution this artifact was built for. Values are the ones used in the manifest. */
enum class UpdateVariant(
    val value: String,
) {
    FULL("full"),
    FOSS("foss"),
    ;

    companion object {
        fun from(value: String?): UpdateVariant? = entries.firstOrNull { it.value == value }
    }
}

/** APK split identity. `UNIVERSAL` is the all-ABI artifact. */
enum class UpdateAbi(
    val value: String,
) {
    UNIVERSAL("universal"),
    ARM64_V8A("arm64-v8a"),
    ARMEABI_V7A("armeabi-v7a"),
    X86_64("x86_64"),
    ;

    companion object {
        fun from(value: String?): UpdateAbi? = entries.firstOrNull { it.value == value }
    }
}

/**
 * The F-Droid-shaped [UpdateManifest.packages] entry. Kept so a 2.5.1 client, which only reads
 * `suggestedVersionCode` and `packages`, can still read the extended manifest.
 */
@Serializable
data class LegacyUpdatePackage(
    @SerialName("versionName") val versionName: String,
    @SerialName("versionCode") val versionCode: Int,
)

/** One approved, verified downloadable APK. */
@Serializable
data class UpdateArtifact(
    @SerialName("variant") val variant: String,
    @SerialName("abi") val abi: String,
    @SerialName("fileName") val fileName: String,
    @SerialName("url") val url: String,
    @SerialName("sizeBytes") val sizeBytes: Long,
    @SerialName("sha256") val sha256: String,
)

/** A release approved for the Stable channel. */
@Serializable
data class UpdateRelease(
    @SerialName("versionName") val versionName: String,
    @SerialName("versionCode") val versionCode: Int,
    @SerialName("tag") val tag: String,
    @SerialName("publishedAt") val publishedAt: String? = null,
    @SerialName("minAppVersion") val minAppVersion: String? = null,
    @SerialName("releaseNotes") val releaseNotes: Map<String, String> = emptyMap(),
    @SerialName("artifacts") val artifacts: List<UpdateArtifact>,
)

/**
 * Versioned MELORA update manifest. [releases] is empty until an approved release has actually
 * been published — an empty list is valid and means "nothing offered", never "install this".
 */
@Serializable
data class UpdateManifest(
    @SerialName("schemaVersion") val schemaVersion: Int,
    @SerialName("packageId") val packageId: String,
    /** Legacy F-Droid-shaped field, still read by 2.5.1 clients. Kept equal to [packageId]. */
    @SerialName("packageName") val legacyPackageName: String,
    @SerialName("channel") val channel: String,
    @SerialName("suggestedVersionCode") val suggestedVersionCode: Int,
    @SerialName("packages") val packages: List<LegacyUpdatePackage>,
    @SerialName("releases") val releases: List<UpdateRelease>,
)

/** A release plus the one artifact that matches the installed variant and this device. */
data class CompatibleUpdate(
    val release: UpdateRelease,
    val artifact: UpdateArtifact,
)
