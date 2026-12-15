package com.maxrave.domain.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateManifestParserTest {
    @Test
    fun valid_fixture_manifest_parses() {
        val manifest = UpdateManifestParser.parse(UpdateFixtures.manifestJson(), UpdateFixtures.PACKAGE_ID)
        assertNotNull(manifest)
        assertEquals(2, manifest.schemaVersion)
        assertEquals("stable", manifest.channel)
        assertEquals(64, manifest.releases.single().versionCode)
        assertEquals("full", manifest.releases.single().artifacts.single().variant)
    }

    @Test
    fun production_manifest_with_no_releases_is_valid() {
        val manifest = UpdateManifestParser.parse(UpdateFixtures.productionJson, UpdateFixtures.PACKAGE_ID)
        assertNotNull(manifest)
        assertTrue(manifest.releases.isEmpty())
        assertEquals(63, manifest.suggestedVersionCode)
        assertEquals(63, manifest.packages.single().versionCode)
    }

    @Test
    fun wrong_schema_is_rejected() {
        assertNull(UpdateManifestParser.parse(UpdateFixtures.manifestJson(schema = 1), UpdateFixtures.PACKAGE_ID))
        assertNull(UpdateManifestParser.parse(UpdateFixtures.manifestJson(schema = 3), UpdateFixtures.PACKAGE_ID))
    }

    @Test
    fun wrong_package_id_is_rejected() {
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(packageId = "com.maxrave.simpmusic"),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(packageId = "org.melora.music.other"),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(legacyPackageName = "com.maxrave.simpmusic"),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
    }

    @Test
    fun debug_package_id_uses_the_same_manifest() {
        assertNotNull(
            UpdateManifestParser.parse(UpdateFixtures.manifestJson(), "org.melora.music.dev"),
        )
    }

    @Test
    fun invalid_channel_is_rejected() {
        assertNull(UpdateManifestParser.parse(UpdateFixtures.manifestJson(channel = "beta"), UpdateFixtures.PACKAGE_ID))
        assertNull(UpdateManifestParser.parse(UpdateFixtures.manifestJson(channel = ""), UpdateFixtures.PACKAGE_ID))
    }

    @Test
    fun invalid_artifact_urls_are_rejected() {
        val bad =
            listOf(
                "http://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk",
                "https://github.com.evil.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk",
                "https://user@github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk",
                "https://github.com/rakeshjagganadh/Melora/raw/main/a.apk",
                "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/nested/a.apk",
                "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk?token=x",
            )
        bad.forEach { url ->
            assertFalse(UpdateManifestParser.isAllowedArtifactUrl(url), "should reject $url")
            assertNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(releases = UpdateFixtures.release(artifacts = UpdateFixtures.artifact(url = url))),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        }
        assertTrue(
            UpdateManifestParser.isAllowedArtifactUrl(
                "https://github.com/rakeshjagganadh/Melora/releases/download/v2.6.0/a.apk",
            ),
        )
    }

    @Test
    fun invalid_notes_url_is_rejected() {
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(
                    releases =
                        UpdateFixtures.release(
                            notes = """{"en":"https://example.com/changelog"}""",
                        ),
                ),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
    }

    @Test
    fun invalid_checksums_are_rejected() {
        listOf("abc", UpdateFixtures.GOOD_SHA.uppercase(), "g" + "a".repeat(63), "a".repeat(65)).forEach { sha ->
            assertNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(releases = UpdateFixtures.release(artifacts = UpdateFixtures.artifact(sha256 = sha))),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        }
    }

    @Test
    fun invalid_sizes_are_rejected() {
        listOf(0L, -1L).forEach { size ->
            assertNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(releases = UpdateFixtures.release(artifacts = UpdateFixtures.artifact(sizeBytes = size))),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        }
    }

    @Test
    fun duplicate_artifacts_are_rejected() {
        val duplicate = "${UpdateFixtures.artifact()},${UpdateFixtures.artifact(fileName = "other.apk")}"
        // A FOSS/universal + full/universal pair is valid; two full/universal is not.
        assertNotNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(
                    releases = UpdateFixtures.release(artifacts = "${UpdateFixtures.artifact()},${UpdateFixtures.artifact(variant = "foss")}"),
                ),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(releases = UpdateFixtures.release(artifacts = duplicate)),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
    }

    @Test
    fun version_ordering_is_enforced() {
        // Newest first is the required order.
        assertNotNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(
                    suggestedVersionCode = 65,
                    packages =
                        """[{"versionName":"2.5.1","versionCode":63},{"versionName":"2.6.0","versionCode":64},{"versionName":"2.6.1","versionCode":65}]""",
                    releases =
                        "${UpdateFixtures.release(versionName = "2.6.1", versionCode = 65, tag = "v2.6.1")}," +
                            UpdateFixtures.release(),
                ),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
        // Ascending order and duplicate release versionCodes are both invalid.
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(
                    releases = "${UpdateFixtures.release()},${UpdateFixtures.release(versionName = "2.6.1", versionCode = 65, tag = "v2.6.1")}",
                ),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(releases = "${UpdateFixtures.release()},${UpdateFixtures.release()}"),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
    }

    @Test
    fun malformed_remote_falls_back_to_valid_cache() {
        val resolution =
            UpdateManifestResolver.resolve("{not json", UpdateFixtures.manifestJson(), UpdateFixtures.PACKAGE_ID)
        assertNotNull(resolution.manifest)
        assertFalse(resolution.usedRemote)
    }

    @Test
    fun valid_remote_is_preferred_and_invalid_cache_is_never_used() {
        val good = UpdateFixtures.manifestJson()
        val remote = UpdateManifestResolver.resolve(good, "{broken", UpdateFixtures.PACKAGE_ID)
        assertNotNull(remote.manifest)
        assertTrue(remote.usedRemote)

        val none = UpdateManifestResolver.resolve("{broken", "{also broken", UpdateFixtures.PACKAGE_ID)
        assertNull(none.manifest)
        assertFalse(none.usedRemote)
    }

    @Test
    fun legacy_fields_remain_readable() {
        val manifest = UpdateManifestParser.parse(UpdateFixtures.manifestJson(), UpdateFixtures.PACKAGE_ID)
        assertNotNull(manifest)
        assertEquals(64, manifest.suggestedVersionCode)
        assertEquals(listOf(63, 64), manifest.packages.map { it.versionCode })
        // Inconsistent legacy metadata must not be cached or offered.
        assertNull(
            UpdateManifestParser.parse(
                UpdateFixtures.manifestJson(suggestedVersionCode = 70),
                UpdateFixtures.PACKAGE_ID,
            ),
        )
    }
}
