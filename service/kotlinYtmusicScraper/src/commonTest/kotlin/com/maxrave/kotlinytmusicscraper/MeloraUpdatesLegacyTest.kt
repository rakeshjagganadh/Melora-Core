package com.maxrave.kotlinytmusicscraper

import com.maxrave.kotlinytmusicscraper.models.simpmusic.FdroidResponse
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * A 2.5.1 client reads updates.json with [FdroidResponse], which ignores unknown keys. Extending
 * the manifest must therefore leave that path working unchanged.
 */
class MeloraUpdatesLegacyTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val extended =
        """{"schemaVersion":2,"packageId":"org.melora.music","packageName":"org.melora.music","channel":"stable","suggestedVersionCode":63,"packages":[{"versionName":"2.5.1","versionCode":63}],"releases":[]}"""

    private val legacy =
        """{"packageName":"org.melora.music","suggestedVersionCode":63,"packages":[{"versionName":"2.5.1","versionCode":63}]}"""

    @Test
    fun legacy_client_reads_the_extended_manifest() {
        val parsed = json.decodeFromString<FdroidResponse>(extended)
        assertEquals("org.melora.music", parsed.packageName)
        assertEquals(63, parsed.suggestedVersionCode)
        val latest = parsed.packages.maxBy { it.versionCode }
        assertEquals("2.5.1", latest.versionName)
        assertEquals(63, latest.versionCode)
    }

    @Test
    fun legacy_manifest_shape_still_parses() {
        val parsed = json.decodeFromString<FdroidResponse>(legacy)
        assertNotNull(parsed.packages.singleOrNull())
        assertEquals(63, parsed.suggestedVersionCode)
    }
}
