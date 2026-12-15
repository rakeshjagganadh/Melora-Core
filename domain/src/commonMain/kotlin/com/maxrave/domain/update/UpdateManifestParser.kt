package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.data.model.update.UpdateManifest
import com.maxrave.domain.data.model.update.UpdateVariant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Strict parser/validator for the MELORA update manifest.
 *
 * This is the only place that decides whether a manifest is usable. A manifest that fails any
 * check is discarded as a whole; individual bad artifacts are never offered. The URL rules are
 * also exposed so Phase 2 can re-check the final URL after redirects before downloading.
 */
object UpdateManifestParser {
    const val SUPPORTED_SCHEMA_VERSION = 2
    const val STABLE_CHANNEL = "stable"

    /** Only MELORA's own GitHub release downloads are approved. */
    const val ALLOWED_ARTIFACT_URL_PREFIX =
        "https://github.com/rakeshjagganadh/Melora/releases/download/"

    /** Release notes are read from the same repository, so the website and app show one text. */
    const val ALLOWED_NOTES_URL_PREFIX = "https://raw.githubusercontent.com/rakeshjagganadh/Melora/"

    private val sha256Pattern = Regex("^[0-9a-f]{64}$")
    private val json = Json { ignoreUnknownKeys = true }

    /** Returns null for malformed JSON, an unsupported schema, or any validation failure. */
    fun parse(
        raw: String,
        expectedPackageId: String,
    ): UpdateManifest? =
        try {
            val manifest = json.decodeFromString<UpdateManifest>(raw)
            manifest.takeIf { isValid(it, expectedPackageId) }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    fun isValid(
        manifest: UpdateManifest,
        expectedPackageId: String,
    ): Boolean {
        if (manifest.schemaVersion != SUPPORTED_SCHEMA_VERSION) return false
        // Debug builds run as <base>.dev but consume the same release manifest.
        val expectedBase = expectedPackageId.removeSuffix(".dev")
        if (manifest.packageId != expectedBase) return false
        // 2.5.1 clients still read the F-Droid-shaped packageName from the same file.
        if (manifest.legacyPackageName != expectedBase) return false
        if (manifest.channel != STABLE_CHANNEL) return false
        if (manifest.suggestedVersionCode <= 0) return false

        // Legacy fields must stay coherent: 2.5.1 clients still read them on every launch.
        if (manifest.packages.isEmpty()) return false
        if (manifest.packages.any { it.versionCode <= 0 || it.versionName.isBlank() }) return false
        if (manifest.packages.distinctBy { it.versionCode }.size != manifest.packages.size) return false
        if (manifest.suggestedVersionCode != manifest.packages.maxOf { it.versionCode }) return false

        // An empty release list is valid: nothing has been published yet. It must never become an
        // install candidate, which the selection policy guarantees separately.
        var previousVersionCode = Int.MAX_VALUE
        for (release in manifest.releases) {
            if (release.versionCode <= 0 || release.versionCode >= previousVersionCode) return false
            previousVersionCode = release.versionCode
            if (release.versionName.isBlank() || release.tag.isBlank()) return false
            if (release.minAppVersion?.isBlank() == true) return false
            if (release.releaseNotes.isEmpty()) return false
            if (release.releaseNotes.values.any { !isAllowedNotesUrl(it) }) return false
            if (release.artifacts.isEmpty()) return false

            val seen = HashSet<Pair<String, String>>()
            for (artifact in release.artifacts) {
                if (UpdateVariant.from(artifact.variant) == null) return false
                if (UpdateAbi.from(artifact.abi) == null) return false
                if (artifact.fileName.isBlank() || !artifact.fileName.endsWith(".apk")) return false
                if (!isAllowedArtifactUrl(artifact.url)) return false
                if (artifact.sizeBytes <= 0) return false
                if (!sha256Pattern.matches(artifact.sha256)) return false
                if (!seen.add(artifact.variant to artifact.abi)) return false
            }
        }
        return true
    }

    /**
     * Manifest-only rule. The declared URL must be an exact MELORA GitHub release asset: a CDN
     * host can never appear here. Redirect hops are validated separately by
     * [UpdateRedirectPolicy], so this check is unchanged and not relaxed.
     */
    fun isAllowedArtifactUrl(url: String): Boolean {
        if (!url.startsWith(ALLOWED_ARTIFACT_URL_PREFIX)) return false
        val asset = url.substring(ALLOWED_ARTIFACT_URL_PREFIX.length)
        // GitHub release assets are <tag>/<file>, e.g. v2.6.0/Melora-full-universal-release.apk.
        val separator = asset.indexOf('/')
        if (separator <= 0 || separator == asset.lastIndex) return false
        val tag = asset.substring(0, separator)
        val file = asset.substring(separator + 1)
        val forbidden = charArrayOf('/', '?', '#', '@', '\\')
        return tag.none { it in forbidden } && !tag.contains("..") &&
            file.endsWith(".apk") && file.none { it in forbidden } && !file.contains("..")
    }

    fun isAllowedNotesUrl(url: String): Boolean {
        if (!url.startsWith(ALLOWED_NOTES_URL_PREFIX)) return false
        return url.substring(ALLOWED_NOTES_URL_PREFIX.length).isNotBlank()
    }
}

/**
 * Remote → cached resolution, mirroring [com.maxrave.domain.trust.MeloraTrust.resolve]: a valid
 * remote manifest wins; a malformed or unreachable remote one may fall back to a previously
 * validated cached copy. An invalid cached copy is never used.
 */
object UpdateManifestResolver {
    data class Resolution(
        val manifest: UpdateManifest?,
        val usedRemote: Boolean,
    )

    fun resolve(
        remoteRaw: String?,
        cachedRaw: String?,
        expectedPackageId: String,
    ): Resolution {
        remoteRaw
            ?.let { UpdateManifestParser.parse(it, expectedPackageId) }
            ?.let { return Resolution(it, true) }
        cachedRaw
            ?.let { UpdateManifestParser.parse(it, expectedPackageId) }
            ?.let { return Resolution(it, false) }
        return Resolution(null, false)
    }
}
