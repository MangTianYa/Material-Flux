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
package com.anomaly.currency.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.anomaly.currency.data.ReleaseInfo
import com.anomaly.currency.ui.components.AppIcons
import java.util.Locale

/**
 * Dialog displaying an available GitHub release with version comparison,
 * release notes, and browser download / release-page actions.
 */
@Composable
fun UpdateDialog(
    currentVersion: String,
    release: ReleaseInfo,
    onDownload: () -> Unit,
    onOpenReleasePage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sizeText = formatApkSize(release.apkSizeBytes)
    val metaLine = buildString {
        append("v${currentVersion.ifBlank { "—" }} → v${release.version}")
        if (sizeText.isNotEmpty()) {
            append(" · ")
            append(sizeText)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(AppIcons.SystemUpdate, contentDescription = null) },
        title = { Text("发现新版本") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = scheme.secondaryContainer,
                    contentColor = scheme.onSecondaryContainer,
                ) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = release.notes.ifBlank { "包含功能改进与问题修复，建议更新。" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDownload) {
                Text(if (release.apkDownloadUrl != null) "下载更新" else "前往下载")
            }
        },
        dismissButton = {
            Row {
                if (release.apkDownloadUrl != null) {
                    TextButton(onClick = onOpenReleasePage) {
                        Text("发布页")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("稍后")
                }
            }
        },
    )
}

private fun formatApkSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
