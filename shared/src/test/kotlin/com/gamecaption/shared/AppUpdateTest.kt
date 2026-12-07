package com.gamecaption.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppUpdateTest {
    @Test
    fun requiresHttpsAndDigestForBothApks() {
        val sha = "a".repeat(64)
        val entry = """{"versionCode":2,"versionName":"0.2","apkUrl":"https://example.org/app.apk","sha256":"$sha"}"""
        val manifest = """{"tv":$entry,"phone":$entry}"""
        assertEquals(2, UpdateManifest.parse(manifest).tv.versionCode)
        assertFailsWith<IllegalArgumentException> { UpdateManifest.parse(manifest.replace("https:", "http:")) }
        assertFailsWith<IllegalArgumentException> { UpdateManifest.parse(manifest.replace(sha, "invalid")) }
    }
}
