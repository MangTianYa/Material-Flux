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

/**
 * Semantic version value used to compare the installed app version against
 * GitHub release tags (e.g. "v1.2.0", "1.3.0-beta.1").
 */
data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val a = preRelease
        val b = other.preRelease
        return when {
            a == null && b == null -> 0
            a == null -> 1 // Stable release outranks pre-release of same version
            b == null -> -1
            else -> comparePreRelease(a, b)
        }
    }

    fun isNewerThan(other: AppVersion): Boolean = this > other

    companion object {
        fun parse(raw: String): AppVersion? {
            val cleaned = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('+')
            if (cleaned.isEmpty()) return null

            val dashIndex = cleaned.indexOf('-')
            val core = if (dashIndex >= 0) cleaned.substring(0, dashIndex) else cleaned
            val pre = if (dashIndex >= 0) {
                cleaned.substring(dashIndex + 1).takeIf { it.isNotBlank() }
            } else {
                null
            }

            val parts = core.split('.')
            if (parts.isEmpty() || parts.size > 4) return null
            val numbers = parts.map { it.toIntOrNull() ?: return null }
            if (numbers.any { it < 0 }) return null

            return AppVersion(
                major = numbers.getOrElse(0) { 0 },
                minor = numbers.getOrElse(1) { 0 },
                patch = numbers.getOrElse(2) { 0 },
                preRelease = pre,
            )
        }

        private fun comparePreRelease(a: String, b: String): Int {
            val aParts = a.split('.')
            val bParts = b.split('.')
            val limit = minOf(aParts.size, bParts.size)
            for (i in 0 until limit) {
                val ap = aParts[i]
                val bp = bParts[i]
                if (ap == bp) continue
                val an = ap.toIntOrNull()
                val bn = bp.toIntOrNull()
                return when {
                    an != null && bn != null -> an.compareTo(bn)
                    an != null -> -1 // Numeric identifiers have lower precedence than non-numeric
                    bn != null -> 1
                    else -> ap.compareTo(bp)
                }
            }
            return aParts.size.compareTo(bParts.size)
        }
    }
}
