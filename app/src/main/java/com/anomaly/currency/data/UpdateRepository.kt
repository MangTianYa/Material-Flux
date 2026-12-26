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

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/**
 * Coordinates manual and quiet background update checks against GitHub Releases.
 *
 * Background checks respect a 24-hour cooldown and fail silently so they never
 * interrupt conversion. Manual checks bypass the cooldown and surface full
 * status feedback, automatically opening the update dialog when a newer version
 * is found.
 */
class UpdateRepository(
    private val context: Context,
    private val settings: SettingsStore,
    json: Json,
    client: OkHttpClient = RateApi.defaultClient(),
) {

    private val api = UpdateApi(json, client)
    private val installer = UpdateInstaller(context, client)
    private val checkLock = Mutex()
    private val installLock = Mutex()

    val currentVersion: String = resolveInstalledVersion()

    private val _state = MutableStateFlow(UpdateState(currentVersion = currentVersion))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Checks for a newer release. Never throws. */
    suspend fun check(manual: Boolean = false) {
        if (checkLock.isLocked) return
        checkLock.withLock {
            if (!manual) {
                val lastCheck = runCatching { settings.lastUpdateCheckAt() }.getOrDefault(0L)
                if (System.currentTimeMillis() - lastCheck < AUTO_CHECK_INTERVAL_MS) return
                if (!isOnline()) return
            } else if (!isOnline()) {
                _state.value = _state.value.copy(
                    checking = false,
                    status = UpdateStatus.Offline,
                )
                return
            }

            if (manual) {
                _state.value = _state.value.copy(checking = true)
            }

            val result = runCatching { api.latestRelease(currentVersion) }
            val nextStatus = result.fold(
                onSuccess = { fetched ->
                    runCatching { settings.setLastUpdateCheckAt(System.currentTimeMillis()) }
                    when (fetched) {
                        ReleaseFetchResult.NoRelease ->
                            UpdateStatus.UpToDate(latestVersion = currentVersion)

                        ReleaseFetchResult.RateLimited ->
                            UpdateStatus.RateLimited

                        is ReleaseFetchResult.Found -> {
                            val latest = AppVersion.parse(fetched.release.version)
                            val installed = AppVersion.parse(currentVersion)
                            if (latest != null && installed != null && latest.isNewerThan(installed)) {
                                UpdateStatus.Available(fetched.release)
                            } else {
                                UpdateStatus.UpToDate(latestVersion = fetched.release.version)
                            }
                        }
                    }
                },
                onFailure = { UpdateStatus.Failed },
            )

            // Quiet checks do not overwrite an idle state with transient errors.
            if (!manual && (nextStatus == UpdateStatus.Failed || nextStatus == UpdateStatus.RateLimited)) {
                _state.value = _state.value.copy(checking = false)
                return
            }

            _state.value = _state.value.copy(
                checking = false,
                status = nextStatus,
                dialogVisible = manual && nextStatus is UpdateStatus.Available,
            )
        }
    }

    fun openDialog() {
        if (_state.value.availableRelease != null) {
            _state.value = _state.value.copy(dialogVisible = true)
        }
    }

    fun dismissDialog() {
        if (_state.value.dialogVisible) {
            _state.value = _state.value.copy(dialogVisible = false)
            val currentInstall = UpdateInstallBus.state.value
            if (currentInstall !is InstallState.Downloading &&
                currentInstall !is InstallState.Installing
            ) {
                UpdateInstallBus.update(InstallState.Idle)
            }
        }
    }

    /** Downloads and installs the release APK strictly for the current user. */
    suspend fun downloadAndInstall() {
        val apkUrl = _state.value.availableRelease?.apkDownloadUrl ?: return
        if (installLock.isLocked) return
        installLock.withLock {
            installer.downloadAndInstall(
                apkUrl = apkUrl,
                currentVersion = currentVersion,
            )
        }
    }

    private fun resolveInstalledVersion(): String = runCatching {
        @Suppress("DEPRECATION")
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName.orEmpty().ifBlank { "0.0.0" }
    }.getOrDefault("0.0.0")

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private companion object {
        const val AUTO_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    }
}

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data class UpToDate(val latestVersion: String? = null) : UpdateStatus
    data class Available(val release: ReleaseInfo) : UpdateStatus
    data object Offline : UpdateStatus
    data object RateLimited : UpdateStatus
    data object Failed : UpdateStatus
}

data class UpdateState(
    val currentVersion: String = "",
    val checking: Boolean = false,
    val status: UpdateStatus = UpdateStatus.Idle,
    val dialogVisible: Boolean = false,
    val install: InstallState = InstallState.Idle,
) {
    val availableRelease: ReleaseInfo?
        get() = (status as? UpdateStatus.Available)?.release
}
