package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateArtifact

/**
 * Redirect policy for a download whose *initial* URL has already passed
 * [UpdateManifestParser.isAllowedArtifactUrl]. That strict manifest check is deliberately not
 * weakened: a CDN host can never be entered directly from `updates.json`.
 *
 * GitHub serves release assets from two asset-delivery hosts. Both are explicitly allowlisted,
 * with the narrow path prefix GitHub uses for production release assets. Signed CDN query
 * parameters are opaque to us and are preserved verbatim when the redirect is followed; they
 * are never logged.
 */
object UpdateRedirectPolicy {
    /** Current GitHub release-asset CDN (a permanent GitHub infrastructure change). */
    const val RELEASE_ASSETS_HOST = "release-assets.githubusercontent.com"

    /** Legacy/alternate GitHub release-asset object host, still used by some assets. */
    const val OBJECTS_HOST = "objects.githubusercontent.com"

    /** Only the origin of the approved manifest URL may redirect within GitHub itself. */
    const val GITHUB_HOST = "github.com"

    /** Both CDN hosts use this path family for release assets, never user content. */
    const val CDN_PATH_PREFIX = "/github-production-release-asset"

    private val ipv4 = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$")
    private val ipLike = Regex("^[0-9a-fA-F:.]+$")

    /**
     * Validates one redirect hop. [original] binds a same-host GitHub redirect to the exact
     * artifact path from the manifest; a CDN hop cannot change artifact identity because the
     * final bytes must still match the manifest checksum, size and APK metadata.
     */
    fun isAllowedRedirect(
        location: String,
        original: UpdateArtifact,
    ): Boolean {
        val parsed = parse(location) ?: return false
        return when (parsed.host) {
            GITHUB_HOST -> {
                val prefixPath =
                    UpdateManifestParser.ALLOWED_ARTIFACT_URL_PREFIX.removePrefix("https://$GITHUB_HOST")
                val suffix = original.url.removePrefix(UpdateManifestParser.ALLOWED_ARTIFACT_URL_PREFIX)
                parsed.path == prefixPath + suffix
            }

            RELEASE_ASSETS_HOST, OBJECTS_HOST -> parsed.path.startsWith(CDN_PATH_PREFIX)

            else -> false
        }
    }

    /** Minimal HTTPS URL parser: no java.net in commonMain, so every unsafe shape is rejected. */
    private fun parse(url: String): Parsed? {
        if (url.isEmpty() || url.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return null
        if (!url.startsWith("https://")) return null
        val remainder = url.removePrefix("https://")
        val authority = remainder.substringBefore('/')
        val tail = remainder.substring(authority.length)
        if ('@' in authority) return null
        if (authority.isEmpty() || '[' in authority || ']' in authority) return null

        val host = authority.substringBefore(':')
        if (authority.contains(':')) {
            val port = authority.substringAfter(':')
            if (port != "443") return null
        }
        if (!isPublicDnsName(host)) return null
        if ('#' in tail) return null

        val path = tail.substringBefore('?')
        if (!path.startsWith("/")) return null
        val lowerPath = path.lowercase()
        if (lowerPath.contains("..") || lowerPath.contains('\\') ||
            lowerPath.contains("%2e") || lowerPath.contains("%2f") || lowerPath.contains("%5c")
        ) {
            return null
        }
        return Parsed(host.lowercase(), path)
    }

    /** Hosts are compared exactly; IP literals and local/private-style names are never allowed. */
    private fun isPublicDnsName(host: String): Boolean {
        if (host.isEmpty()) return false
        val lower = host.lowercase()
        if (lower == "localhost" || lower.endsWith(".localhost")) return false
        if (listOf(".local", ".internal", ".home.arpa", ".test", ".invalid").any { lower.endsWith(it) }) return false
        if (ipv4.matches(lower) || ipLike.matches(lower)) return false
        return lower.all { it.isLetterOrDigit() || it == '.' || it == '-' }
    }

    private data class Parsed(
        val host: String,
        val path: String,
    )
}
