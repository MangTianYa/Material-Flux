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

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.anomaly.currency.data.UpdateState
import com.anomaly.currency.data.UpdateStatus
import com.anomaly.currency.ui.components.AppIcons
import com.anomaly.currency.ui.theme.ThemeMode

/**
 * Settings sheet: appearance controls (dark mode + dynamic color) and app
 * update checks.
 *
 * Dark mode is a three-way choice rather than a boolean because "follow system"
 * is the Android-idiomatic default and users still need a hard override.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSheet(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    update: UpdateState,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "外观与版本更新",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ThemeOption(
                    modifier = Modifier.weight(1f),
                    label = "跟随系统",
                    icon = AppIcons.Contrast,
                    selected = themeMode == ThemeMode.System,
                    onClick = { onThemeModeChange(ThemeMode.System) },
                )
                ThemeOption(
                    modifier = Modifier.weight(1f),
                    label = "浅色",
                    icon = AppIcons.LightMode,
                    selected = themeMode == ThemeMode.Light,
                    onClick = { onThemeModeChange(ThemeMode.Light) },
                )
                ThemeOption(
                    modifier = Modifier.weight(1f),
                    label = "深色",
                    icon = AppIcons.DarkMode,
                    selected = themeMode == ThemeMode.Dark,
                    onClick = { onThemeModeChange(ThemeMode.Dark) },
                )
            }

            Spacer(Modifier.height(20.dp))

            DynamicColorRow(
                enabled = dynamicColor,
                supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                onChange = onDynamicColorChange,
            )

            Spacer(Modifier.height(12.dp))

            UpdateCheckRow(
                update = update,
                onCheckUpdate = onCheckUpdate,
                onOpenUpdate = onOpenUpdate,
                onOpenReleasesPage = onOpenReleasesPage,
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ThemeOption(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        border = if (selected) BorderStroke(2.dp, scheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun DynamicColorRow(
    enabled: Boolean,
    supported: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = scheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                AppIcons.Palette,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "动态取色",
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Text(
                    text = if (supported) {
                        "使用壁纸配色（Material You）"
                    } else {
                        "需要 Android 12 及以上"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled && supported,
                onCheckedChange = onChange,
                enabled = supported,
            )
        }
    }
}

@Composable
private fun UpdateCheckRow(
    update: UpdateState,
    onCheckUpdate: () -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenReleasesPage: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val available = update.availableRelease
    val isAvailable = available != null
    val versionLabel = update.currentVersion.ifBlank { "—" }

    val title = if (available != null) {
        "发现新版本 v${available.version}"
    } else {
        "检查更新"
    }

    val subtitle = when {
        update.checking -> "正在检查新版本…"
        isAvailable -> "当前 v$versionLabel · 点击查看详情并下载"
        update.status is UpdateStatus.UpToDate -> "已是最新版本 · v$versionLabel"
        update.status is UpdateStatus.Offline -> "当前无网络连接 · 当前 v$versionLabel"
        update.status is UpdateStatus.RateLimited -> "请求过于频繁 · 点击前往 GitHub 发布页"
        update.status is UpdateStatus.Failed -> "检查失败，点击重试 · 当前 v$versionLabel"
        else -> "当前版本 v$versionLabel"
    }

    val container = if (isAvailable) scheme.primaryContainer else scheme.surfaceContainerHighest
    val content = if (isAvailable) scheme.onPrimaryContainer else scheme.onSurface
    val subContent = if (isAvailable) {
        scheme.onPrimaryContainer.copy(alpha = 0.8f)
    } else {
        scheme.onSurfaceVariant
    }

    Surface(
        onClick = {
            when {
                update.checking -> Unit
                isAvailable -> onOpenUpdate()
                update.status is UpdateStatus.RateLimited -> onOpenReleasesPage()
                else -> onCheckUpdate()
            }
        },
        enabled = !update.checking,
        shape = RoundedCornerShape(20.dp),
        color = container,
        contentColor = content,
        border = if (isAvailable) BorderStroke(1.5.dp, scheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = AppIcons.SystemUpdate,
                contentDescription = null,
                tint = if (isAvailable) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = content,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subContent,
                )
            }
            Spacer(Modifier.width(12.dp))
            when {
                update.checking -> CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                isAvailable -> Icon(
                    imageVector = AppIcons.Download,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                update.status is UpdateStatus.RateLimited -> Icon(
                    imageVector = AppIcons.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant,
                )
                else -> Icon(
                    imageVector = AppIcons.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}
