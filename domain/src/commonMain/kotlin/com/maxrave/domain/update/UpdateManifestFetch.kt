package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateManifest

/**
 * Outcome of resolving the update manifest for one check.
 *
 * A failure is a distinct outcome, never an empty manifest: an empty cached manifest must not
 * masquerade as "no update available" when the network fetch actually failed.
 */
sealed interface ManifestFetchOutcome {
    data class Success(
        val manifest: UpdateManifest,
        /** True when the manifest came from the local cache instead of the network. */
        val fromCache: Boolean,
    ) : ManifestFetchOutcome

    /** [kind] is [UpdateFailureKind.NETWORK] for a failed request, [UpdateFailureKind.MANIFEST] for an invalid remote document. */
    data class Failure(
        val kind: UpdateFailureKind,
    ) : ManifestFetchOutcome
}

/**
 * Decides which manifest a check may use. Pure and deterministic so the fetch/cache policy is
 * testable without Android or network access.
 *
 * Policy:
 * - A valid remote manifest always wins and is the only source of an empty release list
 *   ("genuinely nothing published"), so a successful fetch with no newer release can still
 *   legitimately report up-to-date.
 * - A failed or invalid remote document may fall back to the cached manifest only when that
 *   cache parses, is non-empty (it actually offers something), and is at most
 *   [CACHE_TTL_MILLIS] old. A cache written by older builds has no timestamp and is stale.
 * - Anything else is an explicit failure so the UI can say "unable to check" instead of
 *   misleadingly reporting "You're up to date".
 */
object UpdateManifestFetchPolicy {
    const val CACHE_TTL_MILLIS: Long = 24L * 60 * 60 * 1000

    /**
     * @param remoteRaw raw remote document, or null when the request itself failed
     * (network error, timeout, non-success HTTP status, offline).
     */
    fun resolve(
        remoteRaw: String?,
        cachedRaw: String?,
        cachedAtMillis: Long?,
        nowMillis: Long,
        expectedPackageId: String,
    ): ManifestFetchOutcome {
        if (remoteRaw != null) {
            val remote = UpdateManifestParser.parse(remoteRaw, expectedPackageId)
            if (remote != null) {
                return ManifestFetchOutcome.Success(remote, fromCache = false)
            }
            return usableCache(cachedRaw, cachedAtMillis, nowMillis, expectedPackageId)
                ?: ManifestFetchOutcome.Failure(UpdateFailureKind.MANIFEST)
        }
        return usableCache(cachedRaw, cachedAtMillis, nowMillis, expectedPackageId)
            ?: ManifestFetchOutcome.Failure(UpdateFailureKind.NETWORK)
    }

    private fun usableCache(
        cachedRaw: String?,
        cachedAtMillis: Long?,
        nowMillis: Long,
        expectedPackageId: String,
    ): ManifestFetchOutcome.Success? {
        if (cachedRaw == null || cachedAtMillis == null) return null
        val ageMillis = nowMillis - cachedAtMillis
        // Negative age is clock skew on a just-written entry; treat it as fresh.
        if (ageMillis > CACHE_TTL_MILLIS) return null
        val cached = UpdateManifestParser.parse(cachedRaw, expectedPackageId) ?: return null
        if (cached.releases.isEmpty()) return null
        return ManifestFetchOutcome.Success(cached, fromCache = true)
    }
}
