package com.maxrave.domain.trust

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Schema version this build understands. A future incompatible layout must bump this. */
const val MELORA_TRUST_SCHEMA_VERSION = 1

/**
 * The trust manifest is public, versioned data hosted by MELORA. It is verified before any
 * fingerprint in it is used to decide whether a build is official.
 */
@Serializable
data class MeloraTrustManifest(
    @SerialName("schemaVersion") val schemaVersion: Int,
    @SerialName("packageId") val packageId: String,
    @SerialName("minAppVersion") val minAppVersion: String? = null,
    @SerialName("fingerprints") val fingerprints: List<String>,
    @SerialName("description") val description: String? = null,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val fingerprintFormat = Regex("^[0-9a-f]{64}$")

        /**
         * Parse and validate a manifest. Returns null for malformed JSON, an unsupported schema,
         * a foreign package, a version that predates this build, or a bad fingerprint list.
         * [expectedPackageId] may be the debug variant (`<base>.dev`) of [packageId].
         */
        fun parse(
            raw: String,
            expectedPackageId: String,
            expectedVersion: String?,
        ): MeloraTrustManifest? {
            val manifest =
                try {
                    json.decodeFromString<MeloraTrustManifest>(raw)
                } catch (_: SerializationException) {
                    return null
                } catch (_: IllegalArgumentException) {
                    return null
                }
            if (manifest.schemaVersion != MELORA_TRUST_SCHEMA_VERSION) return null
            val expectedBase = expectedPackageId.removeSuffix(".dev")
            if (!expectedBase.equals(manifest.packageId, ignoreCase = true)) return null
            if (manifest.fingerprints.isEmpty() || manifest.fingerprints.any { !fingerprintFormat.matches(it) }) return null
            val minimum = manifest.minAppVersion
            if (minimum != null && expectedVersion != null && MeloraTrust.compareVersions(minimum, expectedVersion) > 0) return null
            return manifest
        }
    }
}

/** Certificate comparison. Fingerprints are lowercase SHA-256 hex, as emitted by the platform. */
object MeloraTrust {
    /**
     * Resolve the fingerprints to trust, in order: a valid remote manifest, a previously cached
     * valid manifest, then the pinned build-time certificate. An unverifiable remote response
     * never becomes trusted, and a network failure with a valid cache does not lock the user out.
     */
    fun resolve(
        remoteRaw: String?,
        cachedRaw: String?,
        expectedPackageId: String,
        expectedVersion: String,
        pinnedFingerprint: String,
    ): List<String> {
        remoteRaw
            ?.let { MeloraTrustManifest.parse(it, expectedPackageId, expectedVersion) }
            ?.let { return it.fingerprints }
        cachedRaw
            ?.let { MeloraTrustManifest.parse(it, expectedPackageId, expectedVersion) }
            ?.let { return it.fingerprints }
        return listOf(pinnedFingerprint)
    }

    fun matches(
        certs: List<String>,
        trusted: Collection<String>,
    ): Boolean {
        val expected = trusted.map { it.trim().lowercase() }.toSet()
        return certs.any { it.trim().lowercase() in expected }
    }

    /** Dotted numeric versions, ignoring a suffix such as `-dev` or `-hf`. */
    internal fun compareVersions(
        a: String,
        b: String,
    ): Int {
        val left = a.substringBefore('-').split('.').map { it.trim().toIntOrNull() ?: 0 }
        val right = b.substringBefore('-').split('.').map { it.trim().toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(left.size, right.size)) {
            val diff = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }
}
