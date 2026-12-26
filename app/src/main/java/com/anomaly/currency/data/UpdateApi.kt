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
package com.anomaly.currency.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
data class GitHubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0L,
)

/** Parsed latest-release metadata surfaced to the UI. */
data class ReleaseInfo(
    val version: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long,
    val publishedAt: String,
)

internal sealed interface ReleaseFetchResult {
    data class Found(val release: ReleaseInfo) : ReleaseFetchResult
    data object NoRelease : ReleaseFetchResult
    data object RateLimited : ReleaseFetchResult
}

/**
 * Checks the repository's latest GitHub Release.
 *
 * Uses the public unauthenticated GitHub REST API — no token required.
 * HTTP 404 is treated as "no release published yet" rather than an error, and
 * 403/429 surfaces a rate-limit state with a direct link to the Releases page.
 */
internal class UpdateApi(
    private val json: Json,
    private val client: OkHttpClient = RateApi.defaultClient(),
) {

    suspend fun latestRelease(currentVersion: String): ReleaseFetchResult =
        withContext(Dispatchers.IO) {
            val agentVersion = currentVersion.ifBlank { "1.0" }
            val request = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "MaterialFlux/$agentVersion (Android)")
                .build()

            client.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext ReleaseFetchResult.NoRelease
                    403, 429 -> return@withContext ReleaseFetchResult.RateLimited
                }
                if (!response.isSuccessful) {
                    throw IOException("GitHub release HTTP ${response.code}")
                }
                val body = response.body?.string()
                    ?: throw IOException("GitHub release empty body")
                val info = parseRelease(body)
                    ?: return@withContext ReleaseFetchResult.NoRelease
                ReleaseFetchResult.Found(info)
            }
        }

    internal fun parseRelease(body: String): ReleaseInfo? {
        val dto = json.decodeFromString<GitHubRelease>(body)
        if (dto.draft || dto.tagName.isBlank()) return null

        val normalizedVersion = dto.tagName
            .trim()
            .removePrefix("v")
            .removePrefix("V")
        if (normalizedVersion.isBlank()) return null

        val apkAssets = dto.assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        val apk = apkAssets.firstOrNull { !it.name.contains("debug", ignoreCase = true) }
            ?: apkAssets.firstOrNull()

        return ReleaseInfo(
            version = normalizedVersion,
            tagName = dto.tagName.trim(),
            title = dto.name.ifBlank { dto.tagName.trim() },
            notes = dto.body.trim(),
            releaseUrl = dto.htmlUrl.ifBlank { RELEASES_PAGE_URL },
            apkDownloadUrl = apk?.downloadUrl,
            apkName = apk?.name,
            apkSizeBytes = apk?.size ?: 0L,
            publishedAt = dto.publishedAt,
        )
    }

    companion object {
        const val RELEASES_PAGE_URL =
            "https://github.com/MangTianYa/Material-Flux/releases/latest"
        private const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/MangTianYa/Material-Flux/releases/latest"
    }
}
