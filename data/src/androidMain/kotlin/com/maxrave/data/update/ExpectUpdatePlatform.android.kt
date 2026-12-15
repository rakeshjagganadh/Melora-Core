package com.maxrave.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.koin.mp.KoinPlatform.getKoin
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

internal actual fun updateCacheDirectory(): String =
    File(getKoin().get<Context>().cacheDir, "melora-updates").absolutePath

internal actual fun platformApkInspector(): ApkInspector = AndroidApkInspector()

internal actual fun platformSha256Digest(): Sha256Digest = JavaSha256Digest()

/** Uses the same platform APIs as OfficialBuild.kt, but on an arbitrary archive path. */
private class AndroidApkInspector : ApkInspector {
    override fun inspect(path: String): ApkInfo? =
        try {
            val flags =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    @Suppress("DEPRECATION")
                    PackageManager.GET_SIGNATURES
                }
            val info = getKoin().get<Context>().packageManager.getPackageArchiveInfo(path, flags) ?: return null
            if (info.applicationInfo == null || info.packageName.isNullOrBlank()) return null
            val code =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val long = info.longVersionCode
                    if (long > Int.MAX_VALUE) return null
                    long.toInt()
                } else {
                    @Suppress("DEPRECATION")
                    info.versionCode
                }
            val signatures =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.signingInfo?.apkContentsSigners
                } else {
                    @Suppress("DEPRECATION")
                    info.signatures
                }
            if (signatures.isNullOrEmpty()) return null
            ApkInfo(
                packageId = info.packageName!!,
                versionCode = code,
                signingCertificates = signatures.map { sha256Hex(it.toByteArray()) },
                abis = nativeAbis(path),
            )
        } catch (_: Exception) {
            // A corrupt or unreadable archive is simply not an APK we can trust.
            null
        }

    /** ABI names come from real `lib/<abi>/` entries, never from manifest metadata. */
    private fun nativeAbis(path: String): Set<String> =
        try {
            ZipFile(path).use { zip ->
                zip
                    .entries()
                    .asSequence()
                    .mapNotNull { entry ->
                        val name = entry.name
                        if (!name.startsWith("lib/")) return@mapNotNull null
                        val abi = name.substringAfter("lib/").substringBefore("/")
                        abi.takeIf { it.isNotBlank() && it != name }
                    }.toSet()
            }
        } catch (_: Exception) {
            emptySet()
        }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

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
