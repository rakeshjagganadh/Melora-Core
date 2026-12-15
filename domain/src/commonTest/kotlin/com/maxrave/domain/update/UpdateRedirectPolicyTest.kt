package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateArtifact
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateRedirectPolicyTest {
    private val sha = "a".repeat(64)
    private val artifact =
        UpdateArtifact(
            variant = "full",
            abi = "universal",
            fileName = "Melora-full-universal-release.apk",
            url = "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/Melora-full-universal-release.apk",
            sizeBytes = 100,
            sha256 = sha,
        )

    private fun allowed(url: String) = UpdateRedirectPolicy.isAllowedRedirect(url, artifact)

    @Test
    fun approved_github_asset_delivery_hosts_are_allowed_with_signed_queries() {
        val signed = "?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=abc%2F20261210&X-Amz-Signature=deadbeef"
        assertTrue(allowed("https://release-assets.githubusercontent.com/github-production-release-asset/93446099/d39d1596$signed"))
        assertTrue(allowed("https://objects.githubusercontent.com/github-production-release-asset-2e65be/633903140/bb3fbe75$signed"))
        assertTrue(
            allowed("https://release-assets.githubusercontent.com:443/github-production-release-asset/1/2$signed"),
        )
    }

    @Test
    fun a_same_host_redirect_must_keep_the_original_artifact_identity() {
        assertTrue(allowed(artifact.url))
        assertFalse(
            allowed("https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/other.apk"),
        )
        assertFalse(
            allowed("https://github.com/other/repo/releases/download/v2.6.0/Melora-full-universal-release.apk"),
        )
        assertFalse(allowed("https://github.com/rakeshjagganadh/Melora/releases/download/v2.7.0/Melora-full-universal-release.apk"))
    }

    @Test
    fun arbitrary_external_and_unrelated_github_hosts_are_rejected() {
        listOf(
            "https://evil.example.com/a.apk",
            "https://github.com.evil.example/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk",
            "https://gist.githubusercontent.com/a/b.apk",
            "https://api.github.com/repos/rakeshjagganadh/Melora/releases/assets/1",
            "https://raw.githubusercontent.com/rakeshjagganadh/Melora/main/a.apk",
        ).forEach { assertFalse(allowed(it), it) }
    }

    @Test
    fun protocol_downgrade_is_rejected() {
        assertFalse(allowed("http://release-assets.githubusercontent.com/github-production-release-asset/1/2"))
        assertFalse(allowed("http://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk"))
    }

    @Test
    fun localhost_private_and_ip_addresses_are_rejected() {
        listOf(
            "https://localhost/github-production-release-asset/1/2",
            "https://127.0.0.1/github-production-release-asset/1/2",
            "https://10.0.0.5/github-production-release-asset/1/2",
            "https://192.168.1.1/github-production-release-asset/1/2",
            "https://[::1]/github-production-release-asset/1/2",
            "https://2130706433/github-production-release-asset/1/2",
            "https://asset.local/github-production-release-asset/1/2",
        ).forEach { assertFalse(allowed(it), it) }
    }

    @Test
    fun userinfo_unsafe_ports_and_traversal_are_rejected() {
        listOf(
            "https://user@release-assets.githubusercontent.com/github-production-release-asset/1/2",
            "https://release-assets.githubusercontent.com:8443/github-production-release-asset/1/2",
            "https://release-assets.githubusercontent.com/github-production-release-asset/../../evil",
            "https://release-assets.githubusercontent.com/github-production-release-asset/%2e%2e/evil",
            "https://release-assets.githubusercontent.com/github-production-release-asset/a\\b",
            "https://release-assets.githubusercontent.com/github-production-release-asset/1/2#frag",
        ).forEach { assertFalse(allowed(it), it) }
    }

    @Test
    fun malformed_redirects_are_rejected() {
        listOf(
            "",
            "not a url",
            "https://",
            "https://release-assets.githubusercontent.com",
            "https:///github-production-release-asset/1/2",
        ).forEach { assertFalse(allowed(it), it) }
    }

    @Test
    fun cdn_path_must_be_a_release_asset_path() {
        assertFalse(allowed("https://release-assets.githubusercontent.com/github-production-upload-asset/1/2"))
        assertFalse(allowed("https://objects.githubusercontent.com/other/path"))
    }

    @Test
    fun manifest_rule_is_not_relaxed_to_accept_cdn_urls() {
        assertFalse(
            UpdateManifestParser.isAllowedArtifactUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/1/2.apk",
            ),
        )
        assertTrue(UpdateManifestParser.isAllowedArtifactUrl(artifact.url))
    }
}
