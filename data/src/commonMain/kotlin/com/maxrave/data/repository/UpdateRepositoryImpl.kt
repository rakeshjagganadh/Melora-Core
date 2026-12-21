package com.maxrave.data.repository

import com.maxrave.common.Config
import com.maxrave.data.update.ApkInspector
import com.maxrave.data.update.UpdateDownloadCoordinator
import com.maxrave.data.update.UpdateDownloader
import com.maxrave.data.update.UpdateFileStore
import com.maxrave.data.update.platformApkInspector
import com.maxrave.data.update.updateCacheDirectory
import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.DownloadProgress
import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.data.model.update.UpdateData
import com.maxrave.domain.data.model.update.UpdateManifest
import com.maxrave.domain.data.model.update.UpdateVariant
import com.maxrave.domain.data.model.update.VerifiedUpdate
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.UpdateRepository
import com.maxrave.domain.trust.MeloraTrust
import com.maxrave.domain.trust.MeloraTrustManifest
import com.maxrave.domain.update.ManifestFetchOutcome
import com.maxrave.domain.update.UpdateManifestFetchPolicy
import com.maxrave.domain.update.UpdateManifestParser
import com.maxrave.domain.update.UpdateSelection
import com.maxrave.domain.utils.Resource
import com.maxrave.kotlinytmusicscraper.YouTube
import com.maxrave.logger.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

internal class UpdateRepositoryImpl(
    private val youTube: YouTube,
    private val dataStoreManager: DataStoreManager,
    // Test seams; production uses the platform defaults. No new trust source is introduced:
    // the default provider below delegates to getTrustedSigningFingerprints().
    private val downloader: UpdateDownloader = UpdateDownloader(),
    private val fileStore: UpdateFileStore = UpdateFileStore(),
    private val apkInspector: ApkInspector = platformApkInspector(),
    private val cacheDirectory: String = updateCacheDirectory(),
    private val trustedFingerprintsProvider: (suspend (String) -> List<String>)? = null,
    // Test seam for the manifest request; production delegates to the scraper client. A null
    // result (or a thrown exception, rethrown only for cancellation) means the fetch failed.
    private val manifestFetcher: suspend () -> String? = { youTube.getMeloraUpdatesManifest().getOrNull() },
) : UpdateRepository {
    companion object {
        private const val TRUST_CACHE_KEY = "melora_trust_manifest_cache"
        private const val UPDATE_CACHE_KEY = "melora_update_manifest_cache"
        private const val UPDATE_CACHE_AT_KEY = "melora_update_manifest_cache_at"
        private const val TAG = "UpdateManifest"
    }
    override fun checkForGithubReleaseUpdate(): Flow<Resource<UpdateData>> =
        flow {
            youTube
                .checkForGithubReleaseUpdate()
                .onSuccess { response ->
                    emit(
                        Resource.Success(
                            UpdateData(
                                tagName = response.tagName ?: "",
                                releaseTime = response.publishedAt ?: "",
                                body = response.body ?: "",
                            ),
                        ),
                    )
                }.onFailure {
                    emit(Resource.Error<UpdateData>(it.localizedMessage ?: "Unknown error"))
                }
        }.flowOn(Dispatchers.IO)

    override fun checkForFdroidUpdate(): Flow<Resource<UpdateData>> =
        flow {
            youTube
                .checkForFdroidUpdate()
                .onSuccess { response ->
                    val latestVersion = response.packages.maxBy { it.versionCode }
                    emit(
                        Resource.Success(
                            UpdateData(
                                tagName = latestVersion.versionName,
                                releaseTime = null,
                                body =
                                    $$"""
                                    ### Update via MELORA, releases: 
                                    - $${Config.MELORA_RELEASES_URL}
                                    """.trimIndent(),
                            ),
                        ),
                    )
                }.onFailure {
                    emit(Resource.Error<UpdateData>(it.localizedMessage ?: "Unknown error"))
                }
        }.flowOn(Dispatchers.IO)

    override fun getTrustedSigningFingerprints(expectedVersion: String): Flow<Resource<List<String>>> =
        flow {
            val raw = youTube.getMeloraTrustManifest().getOrNull()
            val fetched = raw?.let { MeloraTrustManifest.parse(it, Config.MELORA_APPLICATION_ID, expectedVersion) }
            if (fetched != null && raw != null) {
                // Only a fully validated manifest is allowed into the cache.
                dataStoreManager.putString(TRUST_CACHE_KEY, raw)
                emit(Resource.Success(fetched.fingerprints))
                return@flow
            }

            // Network failure or an invalid remote manifest: a previously validated copy is fine.
            val cachedRaw = dataStoreManager.getString(TRUST_CACHE_KEY).first()
            // A valid cache covers network failure; the pinned MELORA certificate is the final
            // fallback. Neither path can turn an unknown key into a trusted one.
            emit(
                Resource.Success(
                    MeloraTrust.resolve(
                        raw,
                        cachedRaw,
                        Config.MELORA_APPLICATION_ID,
                        expectedVersion,
                        Config.MELORA_PINNED_FINGERPRINT,
                    ),
                ),
            )
        }.flowOn(Dispatchers.IO)

    override fun getUpdateManifest(): Flow<ManifestFetchOutcome> =
        flow {
            val remoteRaw =
                try {
                    manifestFetcher()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.w(TAG, "manifest fetch failed: ${e::class.simpleName}")
                    null
                }
            val cachedRaw = dataStoreManager.getString(UPDATE_CACHE_KEY).first()
            val cachedAtMillis = dataStoreManager.getString(UPDATE_CACHE_AT_KEY).first()?.toLongOrNull()
            val nowMillis = System.currentTimeMillis()
            val outcome =
                UpdateManifestFetchPolicy.resolve(
                    remoteRaw = remoteRaw,
                    cachedRaw = cachedRaw,
                    cachedAtMillis = cachedAtMillis,
                    nowMillis = nowMillis,
                    expectedPackageId = Config.MELORA_APPLICATION_ID,
                )
            when (outcome) {
                is ManifestFetchOutcome.Success -> {
                    // Only a fully validated remote manifest may replace the cache.
                    if (!outcome.fromCache && remoteRaw != null) {
                        dataStoreManager.putString(UPDATE_CACHE_KEY, remoteRaw)
                        dataStoreManager.putString(UPDATE_CACHE_AT_KEY, nowMillis.toString())
                    }
                }

                is ManifestFetchOutcome.Failure ->
                    Logger.w(TAG, "manifest unavailable kind=${outcome.kind} fromCache=false")
            }
            emit(outcome)
        }.flowOn(Dispatchers.IO)

    override suspend fun selectCompatibleUpdate(
        manifest: UpdateManifest,
        currentVersionCode: Int,
        currentVersionName: String,
        variant: UpdateVariant,
        supportedAbis: List<String>,
    ): CompatibleUpdate? =
        UpdateSelection.select(
            manifest = manifest,
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName,
            variant = variant,
            supportedAbis = supportedAbis.mapNotNull { UpdateAbi.from(it) },
        )

    override suspend fun downloadAndVerify(
        update: CompatibleUpdate,
        currentVersionCode: Int,
        expectedVersion: String,
        compiledVariant: UpdateVariant,
        onProgress: suspend (DownloadProgress) -> Unit,
        onVerifying: suspend () -> Unit,
    ): Result<VerifiedUpdate> {
        val marker = compiledVariant.value
        val trusted =
            trustedFingerprintsProvider?.invoke(expectedVersion)
                ?: (getTrustedSigningFingerprints(expectedVersion).first() as? Resource.Success)?.data.orEmpty()
        return UpdateDownloadCoordinator(
            downloader = downloader,
            fileStore = fileStore,
            apkInspector = apkInspector,
            cacheDirectory = cacheDirectory,
            storedVariant = marker,
            trustedFingerprints = trusted,
            expectedPackageId = Config.MELORA_APPLICATION_ID,
        ).run(update, currentVersionCode, onProgress, onVerifying)
    }

    override fun getReleaseNotes(url: String): Flow<Resource<String>> =
        flow {
            if (!UpdateManifestParser.isAllowedNotesUrl(url)) {
                emit(Resource.Error<String>("release notes URL is not approved"))
                return@flow
            }
            youTube
                .getMeloraReleaseNotes(url)
                .onSuccess { emit(Resource.Success(it)) }
                .onFailure { emit(Resource.Error<String>(it.message ?: "could not load release notes")) }
        }.flowOn(Dispatchers.IO)
}