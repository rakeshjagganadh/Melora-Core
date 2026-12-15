package com.maxrave.data.update

internal actual fun updateCacheDirectory(): String = "${com.maxrave.data.io.fileDir()}/update-cache"

/** iOS has no APK verification path in this project: fail closed. */
internal actual fun platformApkInspector(): ApkInspector = ApkInspector { null }

internal actual fun platformSha256Digest(): Sha256Digest =
    object : Sha256Digest {
        override fun update(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ) = throw UnsupportedOperationException("APK verification is Android-only")

        override fun hex(): String = throw UnsupportedOperationException("APK verification is Android-only")
    }
