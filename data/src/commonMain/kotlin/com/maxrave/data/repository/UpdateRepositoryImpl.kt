package com.maxrave.data.repository

import com.maxrave.common.Config
import com.maxrave.domain.data.model.update.UpdateData
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.UpdateRepository
import com.maxrave.domain.trust.MeloraTrust
import com.maxrave.domain.trust.MeloraTrustManifest
import com.maxrave.domain.utils.Resource
import com.maxrave.kotlinytmusicscraper.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

internal class UpdateRepositoryImpl(
    private val youTube: YouTube,
    private val dataStoreManager: DataStoreManager,
) : UpdateRepository {
    companion object {
        private const val TRUST_CACHE_KEY = "melora_trust_manifest_cache"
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
}