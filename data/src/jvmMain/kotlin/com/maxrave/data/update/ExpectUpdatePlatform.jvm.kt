package com.maxrave.data.update

import com.maxrave.data.io.getHomeFolderPath
import java.io.File
import java.security.MessageDigest

internal actual fun updateCacheDirectory(): String =
    File(getHomeFolderPath(listOf(".simpmusic")), "update-cache").absolutePath

/** Desktop has no Android package installer and no APK trust model here: fail closed. */
internal actual fun platformApkInspector(): ApkInspector = ApkInspector { null }

internal actual fun platformSha256Digest(): Sha256Digest = JavaSha256Digest()

private class JavaSha256Digest : Sha256Digest {
    private val digest = MessageDigest.getInstance("SHA-256")

    override fun update(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ) {
        digest.update(bytes, offset, length)
    }

    override fun hex(): String = digest.digest().joinToString("") { "%02x".format(it) }
}
