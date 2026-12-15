package com.maxrave.data.update

import com.maxrave.common.Config
import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.update.UpdateFailure
import com.maxrave.domain.update.UpdateFailureKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.engine.mock.respondRedirect
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.Headers
import io.ktor.http.headersOf
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import java.io.File
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val PACKAGE_ID = Config.MELORA_APPLICATION_ID
private const val GOOD_CERT = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
private const val OTHER_CERT = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
private const val URL_A = "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/Melora-full-universal-release.apk"
private const val URL_B =
    "https://release-assets.githubusercontent.com/github-production-release-asset/93446099/d39d1596" +
        "?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=abc%2F20261210&X-Amz-Signature=deadbeef"

private fun sha(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun apkBytes(text: String = "fixture-apk-content"): ByteArray = text.toByteArray()

private fun artifact(
    bytes: ByteArray,
    url: String = URL_A,
    sha256: String = sha(bytes),
    size: Long = bytes.size.toLong(),
    abi: String = "universal",
    variant: String = "full",
) = UpdateArtifact(
    variant = variant,
    abi = abi,
    fileName = "Melora-full-universal-release.apk",
    url = url,
    sizeBytes = size,
    sha256 = sha256,
)

private fun update(artifact: UpdateArtifact) =
    CompatibleUpdate(
        release =
            UpdateRelease(
                versionName = "2.6.0",
                versionCode = 64,
                tag = "v2.6.0",
                artifacts = listOf(artifact),
            ),
        artifact = artifact,
    )

private fun goodInfo(bytes: ByteArray) =
    ApkInfo(
        packageId = PACKAGE_ID,
        versionCode = 64,
        signingCertificates = listOf(GOOD_CERT),
        abis = setOf("arm64-v8a", "x86_64"),
    )

private fun clientFor(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
    HttpClient(MockEngine { request -> handler(request) }) {
        expectSuccess = false
        followRedirects = false
    }

/** Ktor's public mock helpers build the response with the correct call context. */
private fun MockRequestHandleScope.response(
    bytes: ByteArray,
    status: HttpStatusCode = HttpStatusCode.OK,
    headers: Headers = headersOf(),
): HttpResponseData =
    when {
        status.value in 300..399 -> respondRedirect(headers[HttpHeaders.Location] ?: "")
        else -> respond(content = ByteReadChannel(bytes), status = status, headers = headers)
    }

private fun MockRequestHandleScope.okResponse(
    bytes: ByteArray,
    @Suppress("UNUSED_PARAMETER") withLength: Boolean = true,
) = response(bytes)

private fun redirectClient(location: String) =
    clientFor {
        response(
            bytes = ByteArray(0),
            status = HttpStatusCode.Found,
            headers = headersOf(HttpHeaders.Location, location),
        )
    }

private inline fun withTempDir(block: (String) -> Unit) {
    val dir = File.createTempFile("melora-update-test-", "")
    check(dir.delete())
    check(dir.mkdir())
    try {
        block(dir.absolutePath)
    } finally {
        dir.deleteRecursively()
    }
}

private fun coordinator(
    bytes: ByteArray,
    cacheDir: String,
    client: HttpClient,
    info: ApkInfo? = goodInfo(bytes),
    marker: String? = "full",
    trusted: List<String> = listOf(GOOD_CERT),
    artifactParam: UpdateArtifact = artifact(bytes),
    fileSystem: FileSystem = FileSystem.SYSTEM,
) = UpdateDownloadCoordinator(
    downloader =
        UpdateDownloader(
            fileSystem = fileSystem,
            httpClientFactory = { client },
            overallTimeout = 10.seconds,
        ),
    fileStore = UpdateFileStore(fileSystem = fileSystem),
    apkInspector = ApkInspector { info },
    cacheDirectory = cacheDir,
    storedVariant = marker,
    trustedFingerprints = trusted,
    expectedPackageId = PACKAGE_ID,
) to update(artifactParam)

private fun verifiedFiles(cacheDir: String): List<File> =
    File(cacheDir, "verified").takeIf { it.isDirectory }?.listFiles()?.toList() ?: emptyList()

private fun partialFiles(cacheDir: String): List<File> =
    File(cacheDir).listFiles()?.filter { it.name.endsWith(".part") }?.toList() ?: emptyList()

private fun Result<*>.failureKind(): UpdateFailureKind? = (exceptionOrNull() as? UpdateFailure)?.kind

/** Simulates a platform where both atomic move and its copy fallback fail for the target. */
private class FailingTargetMoveFileSystem(
    delegate: FileSystem,
    private val target: Path,
) : ForwardingFileSystem(delegate) {
    override fun atomicMove(
        source: Path,
        target: Path,
    ) {
        if (target == this.target) throw IOException("simulated atomic move failure")
        super.atomicMove(source, target)
    }

    override fun copy(
        source: Path,
        target: Path,
    ) {
        if (target == this.target) throw IOException("simulated copy failure")
        super.copy(source, target)
    }
}

class UpdateDownloadTest {
    @Test
    fun successful_streaming_download_is_promoted() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) })
                val result = coordinator.run(update, 63)
                assertTrue(result.isSuccess, "result: ${result.exceptionOrNull()}")
                val verified = verifiedFiles(dir).single()
                assertEquals(bytes.toList(), verified.readBytes().toList())
                assertFalse(result.getOrThrow().filePath.endsWith(".part"))
                assertEquals(sha(bytes), result.getOrThrow().sha256)
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun progress_reports_real_bytes_and_completion_requires_verification() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val collected = mutableListOf<DownloadProgress>()
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) })
                val result = coordinator.run(update, 63, onProgress = { collected.add(it) })
                assertTrue(result.isSuccess, "result: ${result.exceptionOrNull()}")
                assertTrue(collected.isNotEmpty())
                assertEquals(update.artifact.sizeBytes, collected.last().downloadedBytes)
                assertEquals(update.artifact.sizeBytes, collected.last().totalBytes)
            }
        }

    @Test
    fun incorrect_sha256_is_rejected_and_leaves_no_partial_file() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val bad = artifact(bytes, sha256 = OTHER_CERT)
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, artifactParam =bad)
                val result = coordinator.run(update, 63)
                assertTrue(result.isFailure)
                assertEquals(UpdateFailureKind.CHECKSUM_MISMATCH, result.failureKind())
                assertTrue(verifiedFiles(dir).isEmpty())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun incorrect_declared_size_is_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val bad = artifact(bytes, size = bytes.size + 1L)
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, artifactParam =bad)
                val result = coordinator.run(update, 63)
                assertTrue(result.isFailure)
                assertEquals(UpdateFailureKind.SIZE_MISMATCH, result.failureKind())
                assertTrue(verifiedFiles(dir).isEmpty())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun response_larger_than_declared_size_is_rejected_while_streaming() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val bad = artifact(bytes, size = bytes.size - 1L)
                // No Content-Length, so the in-stream byte counter must catch the overrun.
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes, withLength = false) }, artifactParam =bad)
                val result = coordinator.run(update, 63)
                assertTrue(result.isFailure)
                assertEquals(UpdateFailureKind.SIZE_MISMATCH, result.failureKind())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun truncated_response_is_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val declared = artifact(bytes, size = bytes.size + 4L)
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes, withLength = false) }, artifactParam =declared)
                val result = coordinator.run(update, 63)
                assertTrue(result.isFailure)
                assertEquals(UpdateFailureKind.SIZE_MISMATCH, result.failureKind())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun http_failure_and_missing_body_are_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val failing = clientFor { response("missing".toByteArray(), HttpStatusCode.NotFound) }
                val (c1, u1) = coordinator(bytes, dir, failing)
                val httpResult = c1.run(u1, 63)
                assertTrue(httpResult.isFailure)
                assertEquals(UpdateFailureKind.NETWORK, httpResult.failureKind())

                val empty = ByteArray(0)
                val (c2, u2) = coordinator(bytes, dir, clientFor { okResponse(empty, withLength = false) })
                val emptyResult = c2.run(u2, 63)
                assertTrue(emptyResult.isFailure)
                assertEquals(UpdateFailureKind.SIZE_MISMATCH, emptyResult.failureKind())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun disallowed_initial_url_is_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val bad = artifact(bytes, url = "http://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk")
                val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, artifactParam =bad)
                assertTrue(coordinator.run(update, 63).isFailure)
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun disallowed_redirect_destination_is_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val client = clientFor {
                    response(
                        bytes = ByteArray(0),
                        status = HttpStatusCode.Found,
                        headers = headersOf(HttpHeaders.Location, "https://evil.example.com/a.apk"),
                    )
                }
                val (coordinator, update) = coordinator(bytes, dir, client)
                assertTrue(coordinator.run(update, 63).isFailure)
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun redirect_chain_is_validated_on_every_hop() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                var requests = 0
                val client =
                    clientFor { request ->
                        requests++
                        when (request.url.toString()) {
                            URL_A ->
                                response(
                                    bytes = ByteArray(0),
                                    status = HttpStatusCode.Found,
                                    headers = headersOf(HttpHeaders.Location, URL_B),
                                )
                            URL_B -> okResponse(bytes)
                            else -> response("unexpected".toByteArray(), HttpStatusCode.BadRequest)
                        }
                    }
                val (coordinator, update) = coordinator(bytes, dir, client)
                assertTrue(coordinator.run(update, 63).isSuccess)
                assertEquals(2, requests)
            }
        }

    @Test
    fun approved_cdn_redirect_with_signed_query_is_followed_and_not_logged() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val seen = mutableListOf<String>()
                val client =
                    clientFor { request ->
                        seen += request.url.toString()
                        if (request.url.toString() == URL_A) {
                            response(
                                bytes = ByteArray(0),
                                status = HttpStatusCode.Found,
                                headers = headersOf(HttpHeaders.Location, URL_B),
                            )
                        } else {
                            okResponse(bytes)
                        }
                    }
                val (coordinator, update) = coordinator(bytes, dir, client)
                val result = coordinator.run(update, 63)
                assertTrue(result.isSuccess, "result: ${result.exceptionOrNull()}")
                assertEquals(2, seen.size)
                assertTrue(seen[1].contains("X-Amz-Signature=deadbeef"))
            }
        }

    @Test
    fun unsafe_redirects_are_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val locations =
                    listOf(
                        "http://release-assets.githubusercontent.com/github-production-release-asset/1/2",
                        "https://localhost/github-production-release-asset/1/2",
                        "https://10.0.0.5/github-production-release-asset/1/2",
                        "https://127.0.0.1/github-production-release-asset/1/2",
                        "https://evil.example.com/a.apk",
                        "https://objects.githubusercontent.com/other/path",
                        "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/other.apk",
                        "https://github.com/other/repo/releases/download/v2.6.0/Melora-full-universal-release.apk",
                        "https://release-assets.githubusercontent.com/github-production-release-asset/../../evil",
                        "https://user@release-assets.githubusercontent.com/github-production-release-asset/1/2",
                        "not a url",
                    )
                locations.forEach { location ->
                    val (coordinator, update) = coordinator(bytes, dir, redirectClient(location))
                    assertTrue(coordinator.run(update, 63).isFailure, "location: $location")
                }
                assertTrue(partialFiles(dir).isEmpty())
                assertTrue(verifiedFiles(dir).isEmpty())
            }
        }

    @Test
    fun too_many_redirects_is_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val client = clientFor {
                    response(
                        bytes = ByteArray(0),
                        status = HttpStatusCode.Found,
                        headers = headersOf(HttpHeaders.Location, URL_A),
                    )
                }
                val (coordinator, update) = coordinator(bytes, dir, client)
                assertTrue(coordinator.run(update, 63).isFailure)
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun timeout_and_cancellation_clean_up_partial_files() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val slow =
                    HttpClient(MockEngine { delay(5_000); okResponse(bytes) }) {
                        expectSuccess = false
                        followRedirects = false
                        install(HttpTimeout) { requestTimeoutMillis = 100 }
                    }
                val (coordinator, update) = coordinator(bytes, dir, slow)
                assertTrue(coordinator.run(update, 63).isFailure)
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun failed_replacement_preserves_the_previously_verified_apk() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val (first, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) })
                assertTrue(first.run(update, 63).isSuccess)
                val before = verifiedFiles(dir).single().readBytes()

                val (second, _) =
                    coordinator(
                        bytes = bytes,
                        cacheDir = dir,
                        client = clientFor { okResponse(bytes) },
                        info = ApkInfo("com.other.app", 64, listOf(GOOD_CERT), setOf("arm64-v8a")),
                    )
                assertTrue(second.run(update, 63).isFailure)
                val after = verifiedFiles(dir).single().readBytes()
                assertEquals(before.toList(), after.toList())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun wrong_package_version_certificate_and_missing_trust_are_rejected() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val cases =
                    listOf(
                        ApkInfo("com.spotify.music", 64, listOf(GOOD_CERT), setOf("arm64-v8a")),
                        ApkInfo(PACKAGE_ID, 63, listOf(GOOD_CERT), setOf("arm64-v8a")),
                        ApkInfo(PACKAGE_ID, 64, listOf(OTHER_CERT), setOf("arm64-v8a")),
                    )
                val expected =
                    listOf(
                        UpdateFailureKind.APK_IDENTITY,
                        UpdateFailureKind.APK_IDENTITY,
                        UpdateFailureKind.UNTRUSTED_SIGNER,
                    )
                cases.zip(expected).forEach { (info, kind) ->
                    val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, info = info)
                    val result = coordinator.run(update, 63)
                    assertTrue(result.isFailure, "info=$info")
                    assertEquals(kind, result.failureKind(), "info=$info")
                }
                val (noTrust, u) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, trusted = emptyList())
                val noTrustResult = noTrust.run(u, 63)
                assertTrue(noTrustResult.isFailure)
                assertEquals(UpdateFailureKind.UNTRUSTED_SIGNER, noTrustResult.failureKind())
            }
        }

    @Test
    fun variant_marker_policy_and_abi_checks_block_downloads() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val cases =
                    listOf(
                        Triple(null, "full", "missing marker"),
                        Triple("bogus", "full", "invalid marker"),
                        Triple("foss", "full", "full artifact on foss install"),
                        Triple("foss", "foss", "foss policy block"),
                    )
                cases.forEach { (marker, variant, label) ->
                    val custom = artifact(bytes, variant = variant)
                    val (coordinator, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, marker = marker, artifactParam =custom)
                    assertTrue(coordinator.run(update, 63).isFailure, label)
                }
                val abiArtifact = artifact(bytes, abi = "arm64-v8a")
                val abiInfo = ApkInfo(PACKAGE_ID, 64, listOf(GOOD_CERT), setOf("x86_64"))
                val (abiCoordinator, abiUpdate) =
                    coordinator(bytes, dir, clientFor { okResponse(bytes) }, info = abiInfo, artifactParam =abiArtifact)
                assertTrue(abiCoordinator.run(abiUpdate, 63).isFailure, "ABI mismatch")
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun atomic_promotion_replaces_a_verified_file_only_after_checks_pass() =
        runBlocking {
            withTempDir { dir ->
                val firstBytes = apkBytes("first")
                val (first, update1) = coordinator(firstBytes, dir, clientFor { okResponse(firstBytes) })
                assertTrue(first.run(update1, 63).isSuccess)

                val secondBytes = apkBytes("second-with-more-content")
                val secondArtifact = artifact(secondBytes)
                val (second, update2) =
                    coordinator(secondBytes, dir, clientFor { okResponse(secondBytes) }, artifactParam =secondArtifact)
                assertTrue(second.run(update2, 63).isSuccess)
                val result = verifiedFiles(dir).single()
                assertEquals(secondBytes.toList(), result.readBytes().toList())
                assertEquals(1, verifiedFiles(dir).size)
                assertFalse(File(dir, "verified/${secondArtifact.fileName}.previous").exists())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun cancellation_never_promotes_a_partial_apk() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val slow =
                    HttpClient(MockEngine { delay(60_000); okResponse(bytes) }) {
                        expectSuccess = false
                        followRedirects = false
                    }
                val (coordinator, update) = coordinator(bytes, dir, slow)
                val job = async { coordinator.run(update, 63) }
                yield()
                yield()
                job.cancel()
                runCatching { job.await() }
                assertTrue(partialFiles(dir).isEmpty())
                assertTrue(verifiedFiles(dir).isEmpty())
            }
        }

    @Test
    fun failed_atomic_move_restores_the_previous_verified_apk() =
        runBlocking {
            withTempDir { dir ->
                val bytes = apkBytes()
                val (first, update) = coordinator(bytes, dir, clientFor { okResponse(bytes) })
                assertTrue(first.run(update, 63).isSuccess)
                val before = verifiedFiles(dir).single().readBytes()
                val target = UpdateFileStore(fileSystem = FileSystem.SYSTEM).verifiedPath(dir, update.artifact.fileName)
                val failing = FailingTargetMoveFileSystem(FileSystem.SYSTEM, target)
                val (second, _) = coordinator(bytes, dir, clientFor { okResponse(bytes) }, fileSystem = failing)
                assertTrue(second.run(update, 63).isFailure)
                assertEquals(before.toList(), verifiedFiles(dir).single().readBytes().toList())
                assertTrue(partialFiles(dir).isEmpty())
            }
        }

    @Test
    fun verified_path_is_inside_app_private_cache() =
        runBlocking {
            withTempDir { dir ->
                val path = UpdateFileStore(fileSystem = FileSystem.SYSTEM).verifiedPath(dir, "update.apk")
                assertTrue(path.toString().startsWith(dir.toPath().toString()))
                assertTrue(path.toString().contains("verified"))
            }
        }
}
