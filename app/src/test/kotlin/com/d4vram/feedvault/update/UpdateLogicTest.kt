package com.d4vram.feedvault.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** org.json es de Android: Robolectric pone la implementación real en la JVM. */
@RunWith(RobolectricTestRunner::class)
class UpdateLogicTest {
    private val json = javaClass.getResource("/fixtures/update/release.json")!!.readText()
    private val arm64 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")

    @Test fun newer_minor_is_newer() = assertTrue(UpdateLogic.isNewer("v1.5.0", "1.4.1"))
    @Test fun versions_compare_by_number_not_text() = assertTrue(UpdateLogic.isNewer("1.10.0", "1.9.2"))
    @Test fun same_version_is_not_newer() = assertFalse(UpdateLogic.isNewer("1.4.1", "1.4.1"))
    @Test fun older_version_is_not_newer() = assertFalse(UpdateLogic.isNewer("1.4.0", "1.4.1"))
    @Test fun missing_patch_counts_as_zero() = assertFalse(UpdateLogic.isNewer("1.4", "1.4.0"))
    @Test fun prerelease_tag_is_ignored() = assertFalse(UpdateLogic.isNewer("1.5.0-rc1", "1.4.1"))
    @Test fun odd_tag_is_ignored() = assertFalse(UpdateLogic.isNewer("nightly", "1.4.1"))

    private val both = listOf("FeedVault-1.5.0-universal.apk", "FeedVault-1.5.0.apk")

    @Test fun arm64_phone_gets_small_apk() = assertEquals("FeedVault-1.5.0.apk", UpdateLogic.pickApk(both, "1.5.0", arm64))
    @Test fun x86_phone_gets_universal() = assertEquals("FeedVault-1.5.0-universal.apk", UpdateLogic.pickApk(both, "1.5.0", listOf("x86_64", "x86")))
    @Test fun arm64_falls_back_to_universal() =
        assertEquals("FeedVault-1.5.0-universal.apk", UpdateLogic.pickApk(listOf("FeedVault-1.5.0-universal.apk"), "1.5.0", arm64))
    @Test fun no_apk_means_no_update() = assertNull(UpdateLogic.pickApk(listOf("notes.txt"), "1.5.0", arm64))

    private val body = org.json.JSONObject(json).getString("body")

    @Test fun spanish_section_only() {
        val es = UpdateLogic.changelogSection(body, spanish = true)
        assertTrue(es, es.startsWith("Arreglos de la compresión"))
        assertFalse(es.contains("### English"))
        assertFalse(es.contains("## FeedVault"))
    }

    @Test fun english_section_only() {
        val en = UpdateLogic.changelogSection(body, spanish = false)
        assertTrue(en, en.startsWith("Fixes for video compression"))
        assertFalse(en.contains("Español"))
    }

    @Test fun body_without_sections_is_shown_whole() = assertEquals("Just fixes.", UpdateLogic.changelogSection("Just fixes.", spanish = true))

    @Test fun parses_real_release() {
        val r = UpdateLogic.parseRelease(json, arm64, spanish = true)!!
        assertEquals("1.4.1", r.version)
        assertEquals("FeedVault-1.4.1.apk", r.apkName)
        assertEquals(22515094L, r.size)
        assertEquals("5dfb2265459f59a303e03577d35d45a527859eb5eeeaa5857fd7a4e37afbaffc", r.sha256)
        assertEquals("https://github.com/D4vRAM369/FeedVault/releases/download/v1.4.1/FeedVault-1.4.1.apk", r.url)
        assertTrue(r.changelog.startsWith("Arreglos"))
    }

    @Test fun draft_is_ignored() = assertNull(UpdateLogic.parseRelease(json.replace("\"draft\": false", "\"draft\": true"), arm64, true))

    @Test fun asset_without_digest_is_ignored() =
        assertNull(UpdateLogic.parseRelease(json.replace(Regex("\"digest\": \"[^\"]+\""), "\"digest\": null"), arm64, true))
}
