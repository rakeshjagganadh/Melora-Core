package com.maxrave.data.update

import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.update.UpdateFailure
import com.maxrave.domain.update.UpdateFailureKind
import com.maxrave.domain.update.UpdateManifestParser
import com.maxrave.domain.update.UpdateRedirectPolicy
import com.maxrave.ktorext.getEngine
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

internal sealed class UpdateDownloadException(
    message: String,
    cause: Throwable? = null,
    override val kind: UpdateFailureKind,
) : Exception(message, cause), UpdateFailure {
    object DisallowedUrl :
        UpdateDownloadException("download URL is not an approved MELORA release asset", null, UpdateFailureKind.NETWORK)

    class Http(
        status: Int,
    ) : UpdateDownloadException("HTTP $status downloading update", null, UpdateFailureKind.NETWORK)

    object MissingBody : UpdateDownloadException("update response had no body", null, UpdateFailureKind.NETWORK)

    object TooManyRedirects :
        UpdateDownloadException("update URL redirected too many times", null, UpdateFailureKind.NETWORK)

    class SizeMismatch(
        expected: Long,
        actual: Long,
    ) : UpdateDownloadException(
        "download size $actual does not match declared $expected",
        null,
        UpdateFailureKind.SIZE_MISMATCH,
    )

    class ChecksumMismatch(
        expected: String,
        actual: String,
    ) : UpdateDownloadException(
        "download SHA-256 $actual does not match expected $expected",
        null,
        UpdateFailureKind.CHECKSUM_MISMATCH,
    )

    object Timeout : UpdateDownloadException("download timed out", null, UpdateFailureKind.NETWORK)

    class Storage(
        message: String,
        cause: Throwable?,
    ) : UpdateDownloadException(message, cause, UpdateFailureKind.STORAGE)
}

/** A fully streamed, checksummed file. Still untrusted until APK inspection passes. */
internal data class DownloadedFile(
    val path: Path,
    val sizeBytes: Long,
    val sha256: String,
)

/** Fixed-time comparison over the hex string; the length is public manifest data. */
internal fun constantTimeHexEquals(
    expected: String,
    actual: String,
): Boolean {
    if (expected.length != actual.length) return false
    var difference = 0
    for (i in expected.indices) {
        difference = difference or (expected[i].code xor actual[i].code)
    }
    return difference == 0
}

/**
 * Streams one approved artifact to an app-private temporary file while hashing every byte.
 * Redirects are followed manually: the manifest URL keeps the strict MELORA rule, and every hop
 * is checked against the explicit GitHub asset-delivery allowlist. Nothing here installs
 * anything, and a failed download leaves no partial file.
 */
internal class UpdateDownloader(
    private val fileSystem: FileSystem = FileSystem.SYSTEM,
    private val httpClientFactory: () -> HttpClient = ::createUpdateHttpClient,
    private val sha256Factory: () -> Sha256Digest = { platformSha256Digest() },
    private val overallTimeout: Duration = OVERALL_TIMEOUT,
) {
    suspend fun download(
        artifact: UpdateArtifact,
        cacheRoot: String,
        onProgress: suspend (DownloadProgress) -> Unit = {},
    ): DownloadedFile {
        val root = cacheRoot.toPath()
        fileSystem.createDirectories(root)
        val temporary = root / "${artifact.fileName}.${Random.nextLong()}.part"
        return try {
            withTimeout(overallTimeout) {
                val client = httpClientFactory()
                try {
                    // The manifest URL keeps the strict MELORA-only rule; redirect hops use the
                    // separate, explicitly allowlisted CDN policy.
                    if (!UpdateManifestParser.isAllowedArtifactUrl(artifact.url)) {
                        throw UpdateDownloadException.DisallowedUrl
                    }
                    var url = artifact.url
                    var redirects = 0
                    var complete = false
                    while (!complete) {
                        client.prepareGet(url).execute { response ->
                            when {
                                response.status.value in 300..399 -> {
                                    val location = response.headers[HttpHeaders.Location]
                                        ?: throw UpdateDownloadException.DisallowedUrl
                                    // Validated before the hop is taken; signed CDN queries are
                                    // passed through untouched and never logged.
                                    if (!UpdateRedirectPolicy.isAllowedRedirect(location, artifact)) {
                                        throw UpdateDownloadException.DisallowedUrl
                                    }
                                    url = location
                                    if (++redirects > MAX_REDIRECTS) throw UpdateDownloadException.TooManyRedirects
                                }

                                response.status.isSuccess() -> {
                                    val declared = response.contentLength()
                                    if (declared != null && declared != artifact.sizeBytes) {
                                        throw UpdateDownloadException.SizeMismatch(artifact.sizeBytes, declared)
                                    }
                                    val digest = sha256Factory()
                                    var total = 0L
                                    fileSystem.write(temporary) {
                                        val channel = response.bodyAsChannel()
                                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                                        while (true) {
                                            val count = channel.readAvailable(buffer, 0, buffer.size)
                                            if (count == -1) break
                                            if (count == 0) continue
                                            if (total + count > artifact.sizeBytes) {
                                                throw UpdateDownloadException.SizeMismatch(
                                                    artifact.sizeBytes,
                                                    total + count,
                                                )
                                            }
                                            digest.update(buffer, 0, count)
                                            write(buffer, 0, count)
                                            total += count
                                            onProgress(DownloadProgress(total, artifact.sizeBytes))
                                        }
                                    }
                                    if (total != artifact.sizeBytes) {
                                        throw UpdateDownloadException.SizeMismatch(artifact.sizeBytes, total)
                                    }
                                    val actualSha = digest.hex()
                                    if (!constantTimeHexEquals(artifact.sha256, actualSha)) {
                                        throw UpdateDownloadException.ChecksumMismatch(artifact.sha256, actualSha)
                                    }
                                    complete = true
                                }

                                else -> throw UpdateDownloadException.Http(response.status.value)
                            }
                        }
                    }
                } finally {
                    client.close()
                }
            }
            DownloadedFile(temporary, artifact.sizeBytes, artifact.sha256)
        } catch (timeout: TimeoutCancellationException) {
            fileSystem.delete(temporary, mustExist = false)
            throw UpdateDownloadException.Timeout
        } catch (cancellation: CancellationException) {
            fileSystem.delete(temporary, mustExist = false)
            throw cancellation
        } catch (failure: Exception) {
            fileSystem.delete(temporary, mustExist = false)
            if (failure is UpdateDownloadException) throw failure
            throw UpdateDownloadException.Storage("download failed: ${failure.message}", failure)
        }
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val SOCKET_TIMEOUT_MS = 30_000L
        private const val REQUEST_TIMEOUT_MS = 60_000L
        private val OVERALL_TIMEOUT = 15.minutes
    }
}

private fun createUpdateHttpClient(): HttpClient =
    HttpClient(getEngine()) {
        expectSuccess = false
        // Handled explicitly so each hop can be validated before it is followed.
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 30_000
            requestTimeoutMillis = 60_000
            socketTimeoutMillis = 30_000
        }
    }
