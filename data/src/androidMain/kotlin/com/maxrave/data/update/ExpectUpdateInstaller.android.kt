package com.maxrave.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.maxrave.common.Config
import com.maxrave.domain.data.model.update.VerifiedUpdate
import com.maxrave.domain.trust.MeloraTrust
import com.maxrave.domain.update.UpdateFailureKind
import com.maxrave.domain.update.UpdateInstallPolicy
import com.maxrave.domain.update.UpdateSelection
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import org.koin.mp.KoinPlatform.getKoin
import java.io.File
import java.security.MessageDigest

actual fun platformUpdateInstaller(): UpdateInstaller = AndroidUpdateInstaller()

private class AndroidUpdateInstaller : UpdateInstaller {
    override val isSupported: Boolean = true

    private val context: Context get() = getKoin().get()
    private val cacheRoot: String get() = updateCacheDirectory()
    private val fileStore: UpdateFileStore get() = UpdateFileStore(fileSystem = FileSystem.SYSTEM)

    /** In-memory only: deliberately does not survive process death. */
    @Volatile
    private var launchedForVersionCode = 0

    override fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    override fun openInstallSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent =
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    override fun supportedAbis(): List<String> = Build.SUPPORTED_ABIS.toList()

    override fun installedIdentity(): InstalledAppIdentity? =
        try {
            val flags =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    @Suppress("DEPRECATION")
                    android.content.pm.PackageManager.GET_SIGNATURES
                }
            val info = context.packageManager.getPackageInfo(Config.MELORA_APPLICATION_ID, flags) ?: return null
            val code = versionCode(info) ?: return null
            val certs = signerCertificates(info)
            if (certs.isEmpty()) return null
            InstalledAppIdentity(info.packageName ?: return null, code, certs)
        } catch (_: Exception) {
            null
        }

    override fun install(
        verified: VerifiedUpdate,
        storedVariant: String?,
        trustedFingerprints: List<String>,
    ): Result<Unit> =
        runCatching {
            fun requireUpdate(
                condition: Boolean,
                kind: UpdateFailureKind,
                detail: String,
            ) {
                if (!condition) throw UpdateOperationException(kind, detail)
            }

            requireUpdate(trustedFingerprints.isNotEmpty(), UpdateFailureKind.UNTRUSTED_SIGNER, "no trusted MELORA signing fingerprint")
            requireUpdate(
                UpdateSelection.isVariantCompatible(storedVariant, verified.artifact.variant),
                UpdateFailureKind.UNSUPPORTED_VARIANT,
                "variant does not match installation",
            )
            val installed = installedIdentity()
            requireUpdate(
                installed != null && installed.packageId == Config.MELORA_APPLICATION_ID,
                UpdateFailureKind.APK_IDENTITY,
                "installed app identity is not MELORA",
            )
            requireUpdate(
                installed!!.versionCode < verified.release.versionCode,
                UpdateFailureKind.APK_IDENTITY,
                "update is not newer than installed",
            )

            requireUpdate(
                UpdateInstallPolicy.isExpectedVerifiedFile(verified.filePath, cacheRoot, verified.artifact.fileName),
                UpdateFailureKind.APK_IDENTITY,
                "APK is not in the app-private verified directory",
            )
            val file = File(verified.filePath)
            requireUpdate(file.isFile, UpdateFailureKind.APK_IDENTITY, "verified APK is missing")
            val path = verified.filePath.toPath()
            fileStore.checkBytes(path, verified.artifact)
            val actualSha = sha256(path)

            val info = platformApkInspector().inspect(path.toString())
            requireUpdate(info != null, UpdateFailureKind.APK_IDENTITY, "verified APK could not be inspected")
            // Identity must match both the recorded verification and MELORA's trusted source.
            requireUpdate(
                UpdateInstallPolicy.matchesRecordedIdentity(
                    verified = verified,
                    actualSize = file.length(),
                    actualSha256 = actualSha,
                    apkPackageId = info!!.packageId,
                    apkVersionCode = info.versionCode,
                    apkCertificates = info.signingCertificates,
                    expectedPackageId = Config.MELORA_APPLICATION_ID,
                ),
                UpdateFailureKind.APK_IDENTITY,
                "verified APK identity changed",
            )
            requireUpdate(
                MeloraTrust.matches(info!!.signingCertificates, trustedFingerprints),
                UpdateFailureKind.UNTRUSTED_SIGNER,
                "APK signing certificate is not trusted by MELORA",
            )
            requireUpdate(canInstall(), UpdateFailureKind.INSTALLER_PERMISSION, "installation from this app is not allowed")

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
            val intent =
                Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            launchedForVersionCode = verified.release.versionCode
            // A launched installer is NOT an installed update; UI reconciles on resume.
            Unit
        }

    override fun wasInstallerLaunchedFor(targetVersionCode: Int): Boolean =
        launchedForVersionCode > 0 && launchedForVersionCode == targetVersionCode

    /**
     * No metadata survives process death, so nothing is offered from a stale file. The user is
     * kept safe by re-checking the installed identity on resume instead.
     */
    override fun findVerifiedUpdate(currentVersionCode: Int): VerifiedUpdate? = null

    private fun versionCode(info: PackageInfo): Int? =
        try {
            val code =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
            if (code > Int.MAX_VALUE || code <= 0) null else code.toInt()
        } catch (_: Exception) {
            null
        }

    private fun signerCertificates(info: PackageInfo): List<String> {
        val signatures =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                info.signatures
            }
        return signatures.orEmpty().map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }

    private fun sha256(path: okio.Path): String {
        val digest = platformSha256Digest()
        FileSystem.SYSTEM.read(path) {
            val scratch = Buffer()
            while (true) {
                val read = read(scratch, 64 * 1024L)
                if (read == -1L) break
                val chunk = scratch.readByteArray(read)
                digest.update(chunk, 0, chunk.size)
            }
        }
        return digest.hex()
    }
}
