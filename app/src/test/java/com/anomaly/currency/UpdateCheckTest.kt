/*
 * Material Flux — Material 3 currency converter for Android
 * Copyright (C) 2026 MangTianYa
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.anomaly.currency

import com.anomaly.currency.data.AppVersion
import com.anomaly.currency.data.UpdateApi
import com.anomaly.currency.ui.ActiveField
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val updateApi = UpdateApi(json)

    @Test
    fun `parses semantic versions with or without v prefix`() {
        assertEquals(AppVersion(1, 2, 0), AppVersion.parse("1.2.0"))
        assertEquals(AppVersion(1, 2, 0), AppVersion.parse("v1.2.0"))
        assertEquals(AppVersion(2, 0, 0), AppVersion.parse("V2.0"))
        assertEquals(AppVersion(1, 3, 0, "beta.1"), AppVersion.parse("v1.3.0-beta.1+42"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("release-abc"))
    }

    @Test
    fun `compares major minor patch numerically rather than lexicographically`() {
        val current = AppVersion.parse("1.2.0")!!
        val newerMinor = AppVersion.parse("1.10.0")!!
        val newerPatch = AppVersion.parse("1.2.1")!!
        val same = AppVersion.parse("v1.2.0")!!
        val older = AppVersion.parse("1.1.9")!!

        assertTrue(newerMinor.isNewerThan(current))
        assertTrue(newerPatch.isNewerThan(current))
        assertFalse(same.isNewerThan(current))
        assertFalse(older.isNewerThan(current))
    }

    @Test
    fun `stable release outranks prerelease of the same version`() {
        val beta1 = AppVersion.parse("1.3.0-beta.1")!!
        val beta2 = AppVersion.parse("1.3.0-beta.2")!!
        val stable = AppVersion.parse("1.3.0")!!

        assertTrue(beta2.isNewerThan(beta1))
        assertTrue(stable.isNewerThan(beta2))
        assertFalse(beta1.isNewerThan(stable))
    }

    @Test
    fun `parses GitHub release payload and prefers release apk asset`() {
        val payload = """
            {
              "tag_name": "v1.3.0",
              "name": "1.3.0 (20261226)",
              "body": "新增退出保存状态与检查更新。",
              "html_url": "https://github.com/MangTianYa/Material-Flux/releases/tag/v1.3.0",
              "published_at": "2026-12-26T10:00:00Z",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "MaterialFlux-1.3.0-debug.apk",
                  "browser_download_url": "https://example.com/debug.apk",
                  "size": 2500000
                },
                {
                  "name": "MaterialFlux-1.3.0-20261226.apk",
                  "browser_download_url": "https://example.com/release.apk",
                  "size": 1650000
                }
              ]
            }
        """.trimIndent()

        val release = updateApi.parseRelease(payload)
        assertNotNull(release)
        assertEquals("1.3.0", release!!.version)
        assertEquals("v1.3.0", release.tagName)
        assertEquals("https://example.com/release.apk", release.apkDownloadUrl)
        assertEquals("MaterialFlux-1.3.0-20261226.apk", release.apkName)
        assertEquals(1650000L, release.apkSizeBytes)
    }

    @Test
    fun `ignores draft releases and falls back to releases page url`() {
        val draftPayload = """{"tag_name":"v1.4.0","draft":true}"""
        assertNull(updateApi.parseRelease(draftPayload))

        val noAssetPayload = """{"tag_name":"v1.4.0","body":"Notes","assets":[]}"""
        val parsed = updateApi.parseRelease(noAssetPayload)
        assertNotNull(parsed)
        assertNull(parsed!!.apkDownloadUrl)
        assertEquals(UpdateApi.RELEASES_PAGE_URL, parsed.releaseUrl)
    }

    @Test
    fun `active field restores cleanly from persisted key`() {
        assertEquals(ActiveField.From, ActiveField.fromKey("From"))
        assertEquals(ActiveField.To, ActiveField.fromKey("To"))
        assertEquals(ActiveField.To, ActiveField.fromKey("to"))
        assertEquals(ActiveField.From, ActiveField.fromKey(null))
        assertEquals(ActiveField.From, ActiveField.fromKey("unknown"))
    }
}
