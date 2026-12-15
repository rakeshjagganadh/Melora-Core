package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateManifest
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.data.model.update.UpdateVariant

/**
 * Distribution-specific gate. FOSS builds must not offer APKs downloaded outside the FOSS
 * distribution channel until that policy decision is made; the architecture still carries both
 * variants so a later decision is a one-line change here, not a new update system.
 */
object UpdateDistributionPolicy {
    fun selfUpdateAllowed(variant: UpdateVariant): Boolean = variant == UpdateVariant.FULL
}

/** Pure "which artifact, if any, may be offered" policy. No network, no Android APIs. */
object UpdateSelection {
    /**
     * [variant] comes from the persisted marker; null (missing or invalid) selects nothing.
     * [currentVersionCode] is authoritative — versionName is display-only.
     * [supportedAbis] is in device preference order, as reported by the platform.
     */
    fun select(
        manifest: UpdateManifest,
        currentVersionCode: Int,
        variant: UpdateVariant?,
        supportedAbis: List<UpdateAbi>,
    ): CompatibleUpdate? {
        if (currentVersionCode <= 0) return null
        if (variant == null || !UpdateDistributionPolicy.selfUpdateAllowed(variant)) return null

        val release =
            manifest.releases
                .filter { it.versionCode > currentVersionCode }
                .maxByOrNull { it.versionCode }
                ?: return null
        val artifact = artifactFor(release, variant, supportedAbis) ?: return null
        return CompatibleUpdate(release, artifact)
    }

    /**
     * The persisted marker and the candidate artifact must name the same distribution, and that
     * distribution must currently allow self-updating. A missing/invalid marker always blocks.
     */
    fun isVariantCompatible(
        storedMarker: String?,
        artifactVariant: String,
    ): Boolean {
        val installed = UpdateVariant.from(storedMarker) ?: return false
        val artifact = UpdateVariant.from(artifactVariant) ?: return false
        return installed == artifact && UpdateDistributionPolicy.selfUpdateAllowed(installed)
    }

    /** Universal first; otherwise the first artifact whose ABI this device prefers. */
    fun artifactFor(
        release: UpdateRelease,
        variant: UpdateVariant,
        supportedAbis: List<UpdateAbi>,
    ): UpdateArtifact? {
        val candidates =
            release.artifacts.filter { UpdateVariant.from(it.variant) == variant }
        return candidates.firstOrNull { UpdateAbi.from(it.abi) == UpdateAbi.UNIVERSAL }
            ?: supportedAbis.firstNotNullOfOrNull { abi ->
                candidates.firstOrNull { UpdateAbi.from(it.abi) == abi }
            }
    }
}
