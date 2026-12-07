package com.gamecaption.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppUpdateTest {
    @Test
    fun requiresHttpsAndDigestForBothApks() {
        val sha = "a".repeat(64)
        val entry = """{"versionCode":2,"versionName":"0.2","apkUrl":"https://example.org/app.apk","sha256":"$sha"}"""
        val manifest = """{"tv":$entry,"phone":$entry}"""
        assertEquals(2, UpdateManifest.parse(manifest).select(tv = true, emptyList())?.versionCode)
        assertFailsWith<IllegalArgumentException> { UpdateManifest.parse(manifest.replace("https:", "http:")) }
        assertFailsWith<IllegalArgumentException> { UpdateManifest.parse(manifest.replace(sha, "invalid")) }
    }

    @Test
    fun splitManifestUsesTheTargetDevicesAbiOrder() {
        val sha = "a".repeat(64)
        fun entry(code: Int, apk: String) =
            """{"versionCode":$code,"versionName":"0.2.3","apkUrl":"https://example.org/$apk","sha256":"$sha"}"""
        val arm = """{"tv":${entry(51, "tv-arm.apk")},"phone":${entry(51, "phone-arm.apk")}}"""
        val arm64 = """{"tv":${entry(52, "tv-arm64.apk")},"phone":${entry(52, "phone-arm64.apk")}}"""
        val manifest = UpdateManifest.parse("""{"byAbi":{"armeabi-v7a":$arm,"arm64-v8a":$arm64}}""")
        assertEquals(51, manifest.select(tv = true, listOf("armeabi-v7a"))?.versionCode)
        assertEquals("https://example.org/phone-arm64.apk",
            manifest.select(tv = false, listOf("arm64-v8a", "armeabi-v7a"))?.apkUrl)
        assertNull(manifest.select(tv = true, listOf("x86_64", "x86")))
    }
}
