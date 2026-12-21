package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.data.model.update.UpdateVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UpdateSelectionTest {
    @Test
    fun selects_newer_release_with_universal_artifact() {
        val selected =
            UpdateSelection.select(
                manifest = UpdateFixtures.validManifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            )
        assertNotNull(selected)
        assertEquals(64, selected.release.versionCode)
        assertEquals(UpdateAbi.UNIVERSAL, UpdateAbi.from(selected.artifact.abi))
    }

    @Test
    fun downgrade_and_same_version_are_rejected() {
        listOf(64, 65).forEach { current ->
            assertNull(
                UpdateSelection.select(
                    manifest = UpdateFixtures.validManifest,
                    currentVersionCode = current,
                    currentVersionName = "2.6.0",
                    variant = UpdateVariant.FULL,
                    supportedAbis = listOf(UpdateAbi.ARM64_V8A),
                ),
                "versionCode $current must not be offered an update",
            )
        }
    }

    @Test
    fun version_code_is_authoritative_over_version_name() {
        val manifest =
            checkNotNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(
                        releases = UpdateFixtures.release(versionName = "9.9.9", versionCode = 62, tag = "v9.9.9"),
                    ),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        assertNull(
            UpdateSelection.select(
                manifest = manifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            ),
        )
    }

    @Test
    fun missing_or_invalid_variant_marker_selects_nothing() {
        listOf(null, UpdateVariant.from("bogus")).forEach { variant ->
            assertNull(
                UpdateSelection.select(
                    manifest = UpdateFixtures.validManifest,
                    currentVersionCode = 63,
                currentVersionName = "2.5.1",
                    variant = variant,
                    supportedAbis = listOf(UpdateAbi.ARM64_V8A),
                ),
            )
        }
        assertEquals(UpdateVariant.FULL, UpdateVariant.from("full"))
        assertEquals(UpdateVariant.FOSS, UpdateVariant.from("foss"))
    }

    @Test
    fun foss_self_update_is_blocked_until_policy_allows_it() {
        val manifest =
            checkNotNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(
                        releases =
                            UpdateFixtures.release(
                                artifacts =
                                    "${UpdateFixtures.artifact()},${UpdateFixtures.artifact(variant = "foss")}",
                            ),
                    ),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        assertNull(
            UpdateSelection.select(
                manifest = manifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FOSS,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            ),
        )
    }

    @Test
    fun full_installation_never_matches_a_foss_only_release() {
        val manifest =
            checkNotNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(
                        releases = UpdateFixtures.release(artifacts = UpdateFixtures.artifact(variant = "foss")),
                    ),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        assertNull(
            UpdateSelection.select(
                manifest = manifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            ),
        )
    }

    @Test
    fun device_abi_is_used_when_there_is_no_universal_artifact() {
        val manifest =
            checkNotNull(
                UpdateManifestParser.parse(
                    UpdateFixtures.manifestJson(
                        releases =
                            UpdateFixtures.release(
                                artifacts =
                                    listOf(
                                        UpdateFixtures.artifact(abi = "arm64-v8a"),
                                        UpdateFixtures.artifact(abi = "x86_64"),
                                    ).joinToString(","),
                            ),
                    ),
                    UpdateFixtures.PACKAGE_ID,
                ),
            )
        val selected =
            UpdateSelection.select(
                manifest = manifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.X86_64, UpdateAbi.ARM64_V8A),
            )
        assertNotNull(selected)
        // Device preference order wins when there is no universal artifact.
        assertEquals(UpdateAbi.X86_64, UpdateAbi.from(selected.artifact.abi))
    }

    @Test
    fun empty_release_list_offers_nothing() {
        val manifest =
            checkNotNull(UpdateManifestParser.parse(UpdateFixtures.productionJson, UpdateFixtures.PACKAGE_ID))
        assertNull(
            UpdateSelection.select(
                manifest = manifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            ),
        )
    }

    @Test
    fun below_minimum_supported_version_is_not_offered() {
        // Fixture release (64) declares minAppVersion 2.5.1; a 2.5.0 install must not be offered it.
        assertNull(
            UpdateSelection.select(
                manifest = UpdateFixtures.validManifest,
                currentVersionCode = 62,
                currentVersionName = "2.5.0",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            ),
        )
    }

    @Test
    fun exactly_minimum_supported_version_is_offered() {
        val selected =
            UpdateSelection.select(
                manifest = UpdateFixtures.validManifest,
                currentVersionCode = 63,
                currentVersionName = "2.5.1",
                variant = UpdateVariant.FULL,
                supportedAbis = listOf(UpdateAbi.ARM64_V8A),
            )
        assertNotNull(selected)
        assertEquals(64, selected.release.versionCode)
    }

    @Test
    fun eligibility_requires_full_variant_and_production_package() {
        assertEquals(true, UpdateEligibility.isEligible(UpdateVariant.FULL, "org.melora.music", "org.melora.music"))
        assertEquals(false, UpdateEligibility.isEligible(UpdateVariant.FOSS, "org.melora.music", "org.melora.music"))
        // Vivo carries the Full feature set under a different package: never eligible.
        assertEquals(false, UpdateEligibility.isEligible(UpdateVariant.FULL, "com.spotify.music", "org.melora.music"))
        // Debug builds carry the .dev applicationId suffix: never eligible for production offers.
        assertEquals(false, UpdateEligibility.isEligible(UpdateVariant.FULL, "org.melora.music.dev", "org.melora.music"))
        assertEquals(false, UpdateEligibility.isEligible(UpdateVariant.FULL, "org.example.other", "org.melora.music"))
    }
}
