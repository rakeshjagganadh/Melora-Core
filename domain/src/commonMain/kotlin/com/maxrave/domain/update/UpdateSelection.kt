package com.maxrave.domain.update

import com.maxrave.domain.data.model.update.CompatibleUpdate
import com.maxrave.domain.data.model.update.UpdateAbi
import com.maxrave.domain.data.model.update.UpdateArtifact
import com.maxrave.domain.data.model.update.UpdateManifest
import com.maxrave.domain.data.model.update.UpdateRelease
import com.maxrave.domain.data.model.update.UpdateVariant
import com.maxrave.domain.trust.MeloraTrust

/**
 * Distribution-specific gate. FOSS builds must not offer APKs downloaded outside the FOSS
 * distribution channel until that policy decision is made; the architecture still carries both
 * variants so a later decision is a one-line change here, not a new update system.
 */
object UpdateDistributionPolicy {
    fun selfUpdateAllowed(variant: UpdateVariant): Boolean = variant == UpdateVariant.FULL
}

/**
 * Authoritative eligibility for self-updating, from compiled build facts only.
 *
 * Debug builds are excluded by identity: the debug build type applies the `.dev` applicationId
 * suffix, so its package never equals the production package. Vivo builds carry the Full
 * feature set but under the vivo package, so they are likewise excluded here.
 */
object UpdateEligibility {
    fun isEligible(
        variant: UpdateVariant,
        packageId: String,
        expectedPackageId: String,
    ): Boolean = variant == UpdateVariant.FULL && packageId == expectedPackageId
}

/** Pure "which artifact, if any, may be offered" policy. No network, no Android APIs. */
object UpdateSelection {
    /**
     * [variant] is the compiled build variant supplied by the caller; a persisted marker must
     * never override it. [currentVersionCode] decides newness; [currentVersionName] is only
     * compared against the release's minimum supported version.
     */
    fun select(
        manifest: UpdateManifest,
        currentVersionCode: Int,
        currentVersionName: String,
        variant: UpdateVariant?,
        supportedAbis: List<UpdateAbi>,
    ): CompatibleUpdate? {
        if (currentVersionCode <= 0) return null
        if (variant == null || !UpdateDistributionPolicy.selfUpdateAllowed(variant)) return null

        val release =
            manifest.releases
                .filter { it.versionCode > currentVersionCode }
                .filter { release ->
                    val minimum = release.minAppVersion
                    minimum == null || MeloraTrust.compareVersions(currentVersionName, minimum) >= 0
                }.maxByOrNull { it.versionCode }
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
