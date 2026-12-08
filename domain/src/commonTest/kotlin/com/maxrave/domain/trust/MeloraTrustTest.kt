package com.maxrave.domain.trust

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeloraTrustTest {
    private val good = "9ebc39b0ef24d485128a4e585b002f706ea97fcab91d5b3c33675f70ffdbcd8b"
    private val other = "76c53bd813ae8f1ce2778f7814b515785719bf9a82c6bee03b8b2dfd706055a1"
    private val pkg = "org.melora.music"

    private fun manifest(
        schema: Int = 1,
        packageId: String = pkg,
        min: String? = "2.5.0",
        fingerprints: String = "\"$good\"",
    ) = """{"schemaVersion":$schema,"packageId":"$packageId","minAppVersion":${if (min == null) "null" else "\"$min\""},"fingerprints":[$fingerprints]}"""

    @Test
    fun parses_valid_manifest_and_accepts_debug_variant() {
        val parsed = MeloraTrustManifest.parse(manifest(), "$pkg.dev", "2.5.0")
        assertNotNull(parsed)
        assertEquals(listOf(good), parsed.fingerprints)
        assertTrue(MeloraTrust.matches(listOf(good.uppercase()), parsed.fingerprints))
    }

    @Test
    fun rejects_malformed_schema_package_and_version() {
        assertNull(MeloraTrustManifest.parse("{not json", pkg, "2.5.0"))
        assertNull(MeloraTrustManifest.parse(manifest(schema = 2), pkg, "2.5.0"))
        assertNull(MeloraTrustManifest.parse(manifest(packageId = "com.maxrave.simpmusic"), pkg, "2.5.0"))
        assertNull(MeloraTrustManifest.parse(manifest(min = "3.0.0"), pkg, "2.5.0"))
    }

    @Test
    fun rejects_bad_fingerprints_and_unknown_keys() {
        assertNull(MeloraTrustManifest.parse(manifest(fingerprints = "\"abc\""), pkg, "2.5.0"))
        assertNull(MeloraTrustManifest.parse(manifest(fingerprints = ""), pkg, "2.5.0"))
        val parsed = checkNotNull(MeloraTrustManifest.parse(manifest(), pkg, "2.5.0"))
        assertFalse(MeloraTrust.matches(listOf(other), parsed.fingerprints))
        assertFalse(MeloraTrust.matches(emptyList(), parsed.fingerprints))
    }

    @Test
    fun resolves_trust_with_network_failure_and_unknown_keys() {
        val pinned = "1111111111111111111111111111111111111111111111111111111111111111"
        assertEquals(
            listOf(good),
            MeloraTrust.resolve(manifest(), null, pkg, "2.5.0", pinned),
        )
        assertEquals(
            listOf(good),
            MeloraTrust.resolve(null, manifest(), "$pkg.dev", "2.5.0", pinned),
        )
        assertEquals(
            listOf(good),
            MeloraTrust.resolve("{invalid", manifest(), pkg, "2.5.0", pinned),
        )
        assertEquals(
            listOf(pinned),
            MeloraTrust.resolve(null, null, pkg, "2.5.0", pinned),
        )
        assertFalse(MeloraTrust.matches(listOf(other), MeloraTrust.resolve(null, null, pkg, "2.5.0", pinned)))
    }

    @Test
    fun compares_dotted_versions() {
        assertTrue(MeloraTrust.compareVersions("2.10.0", "2.9.0") > 0)
        assertTrue(MeloraTrust.compareVersions("2.5.0-dev", "2.5.0") == 0)
        assertTrue(MeloraTrust.compareVersions("2.4.9", "2.5.0") < 0)
    }
}
