package com.maxrave.domain.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UpdateManifestFetchPolicyTest {
    private val now = 1_800_000_000_000L
    private val validRemote = UpdateFixtures.manifestJson()
    private val validCache = UpdateFixtures.manifestJson()
    private val emptyCache = UpdateFixtures.productionJson

    private fun resolve(
        remoteRaw: String?,
        cachedRaw: String?,
        cachedAtMillis: Long?,
    ): ManifestFetchOutcome =
        UpdateManifestFetchPolicy.resolve(
            remoteRaw = remoteRaw,
            cachedRaw = cachedRaw,
            cachedAtMillis = cachedAtMillis,
            nowMillis = now,
            expectedPackageId = UpdateFixtures.PACKAGE_ID,
        )

    @Test
    fun valid_remote_with_newer_release_wins() {
        val outcome = resolve(validRemote, null, null)
        val success = assertIs<ManifestFetchOutcome.Success>(outcome)
        assertEquals(false, success.fromCache)
        assertEquals(64, success.manifest.releases.single().versionCode)
    }

    @Test
    fun valid_remote_without_newer_release_is_genuine_up_to_date() {
        val outcome = resolve(emptyCache, null, null)
        val success = assertIs<ManifestFetchOutcome.Success>(outcome)
        assertEquals(false, success.fromCache)
        assertTrue(success.manifest.releases.isEmpty())
    }

    @Test
    fun invalid_json_without_cache_is_manifest_failure() {
        val outcome = resolve("this is not json", null, null)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.MANIFEST), outcome)
    }

    @Test
    fun unsupported_schema_without_cache_is_manifest_failure() {
        val outcome = resolve(UpdateFixtures.manifestJson(schema = 99), null, null)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.MANIFEST), outcome)
    }

    @Test
    fun wrong_package_remote_without_cache_is_manifest_failure() {
        val outcome = resolve(UpdateFixtures.manifestJson(packageId = "org.example.other"), null, null)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.MANIFEST), outcome)
    }

    @Test
    fun failed_fetch_with_fresh_nonempty_cache_uses_cache() {
        val outcome = resolve(null, validCache, now - 1_000L)
        val success = assertIs<ManifestFetchOutcome.Success>(outcome)
        assertEquals(true, success.fromCache)
        assertEquals(64, success.manifest.releases.single().versionCode)
    }

    @Test
    fun failed_fetch_with_empty_cache_is_network_failure_not_up_to_date() {
        val outcome = resolve(null, emptyCache, now - 1_000L)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.NETWORK), outcome)
    }

    @Test
    fun failed_fetch_without_cache_is_network_failure() {
        val outcome = resolve(null, null, null)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.NETWORK), outcome)
    }

    @Test
    fun failed_fetch_with_stale_cache_is_network_failure() {
        val outcome = resolve(null, validCache, now - UpdateManifestFetchPolicy.CACHE_TTL_MILLIS - 1)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.NETWORK), outcome)
    }

    @Test
    fun failed_fetch_with_legacy_timestamp_less_cache_is_network_failure() {
        val outcome = resolve(null, validCache, null)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.NETWORK), outcome)
    }

    @Test
    fun cache_at_exactly_ttl_is_still_fresh() {
        val outcome = resolve(null, validCache, now - UpdateManifestFetchPolicy.CACHE_TTL_MILLIS)
        assertIs<ManifestFetchOutcome.Success>(outcome)
    }

    @Test
    fun invalid_remote_with_fresh_nonempty_cache_uses_cache() {
        val outcome = resolve("this is not json", validCache, now - 1_000L)
        val success = assertIs<ManifestFetchOutcome.Success>(outcome)
        assertEquals(true, success.fromCache)
    }

    @Test
    fun invalid_remote_with_stale_cache_is_manifest_failure() {
        val outcome = resolve("this is not json", validCache, now - UpdateManifestFetchPolicy.CACHE_TTL_MILLIS - 1)
        assertEquals(ManifestFetchOutcome.Failure(UpdateFailureKind.MANIFEST), outcome)
    }
}
