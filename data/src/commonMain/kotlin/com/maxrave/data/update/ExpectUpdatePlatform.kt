package com.maxrave.data.update

/** What can be established by inspecting the APK file itself, not by trusting the manifest. */
internal data class ApkInfo(
    val packageId: String,
    val versionCode: Int,
    val signingCertificates: List<String>,
    val abis: Set<String>,
)

/** Platform seam for APK inspection. Returns null when the file is not a readable APK. */
internal fun interface ApkInspector {
    fun inspect(path: String): ApkInfo?
}

/** Incremental SHA-256; platform implementations use the platform's vetted digest. */
internal interface Sha256Digest {
    fun update(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    )

    /** Lowercase hex, 64 characters. */
    fun hex(): String
}

/** App-private cache root for update downloads. */
internal expect fun updateCacheDirectory(): String

/** Android can inspect an APK; Desktop/iOS cannot and must fail closed. */
internal expect fun platformApkInspector(): ApkInspector

internal expect fun platformSha256Digest(): Sha256Digest
