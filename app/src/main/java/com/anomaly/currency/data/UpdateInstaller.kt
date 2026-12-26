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

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed interface InstallState {
    data object Idle : InstallState

    /** Downloading APK stream into the current-user PackageInstaller session. */
    data class Downloading(val progress: Float?) : InstallState

    /** Session committed; awaiting user confirmation in the system prompt. */
    data object Installing : InstallState

    /** User needs to allow "Install unknown apps" for this app first. */
    data object NeedsPermission : InstallState

    data class Failed(val message: String) : InstallState
}

/** Shared state bridge between [UpdateInstaller] and [UpdateInstallReceiver]. */
internal object UpdateInstallBus {
    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()

    fun update(next: InstallState) {
        _state.value = next
    }
}

/**
 * Streams an update APK directly into Android's [PackageInstaller] session.
 *
 * Using the public [PackageInstaller] API binds the session strictly to the
 * calling user context (`UserHandle.myUserId()`), so on multi-user devices the
 * update is installed for the current user only rather than all users.
 */
internal class UpdateInstaller(
    private val context: Context,
    private val client: OkHttpClient,
) {

    fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Downloads [apkUrl] and commits it to a current-user [PackageInstaller]
     * session. Never throws; progress and errors are reported via [UpdateInstallBus].
     */
    suspend fun downloadAndInstall(
        apkUrl: String,
        currentVersion: String,
    ) {
        if (!canRequestPackageInstalls()) {
            UpdateInstallBus.update(InstallState.NeedsPermission)
            openInstallPermissionSettings()
            return
        }

        UpdateInstallBus.update(InstallState.Downloading(progress = null))

        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        var session: PackageInstaller.Session? = null

        try {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(apkUrl)
                    .header("User-Agent", "MaterialFlux/${currentVersion.ifBlank { "1.0" }} (Android)")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("下载失败（HTTP ${response.code}）")
                    }
                    val body = response.body ?: throw IOException("下载响应为空")
                    val totalBytes = body.contentLength()

                    val params = PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL,
                    ).apply {
                        if (totalBytes > 0L) setSize(totalBytes)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            setInstallReason(PackageManager.INSTALL_REASON_USER)
                        }
                    }

                    sessionId = installer.createSession(params)
                    session = installer.openSession(sessionId)

                    val activeSession = session!!
                    activeSession.openWrite("base.apk", 0L, totalBytes).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var copied = 0L
                            var lastReportedPercent = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                copied += read
                                if (totalBytes > 0L) {
                                    val percent = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    if (percent != lastReportedPercent) {
                                        lastReportedPercent = percent
                                        UpdateInstallBus.update(
                                            InstallState.Downloading(progress = percent / 100f),
                                        )
                                    }
                                }
                            }
                        }
                        activeSession.fsync(output)
                    }

                    val callbackIntent = Intent(context, UpdateInstallReceiver::class.java)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            PendingIntent.FLAG_MUTABLE
                        } else {
                            0
                        }
                    val statusIntent = PendingIntent.getBroadcast(
                        context,
                        sessionId,
                        callbackIntent,
                        flags,
                    )

                    UpdateInstallBus.update(InstallState.Installing)
                    activeSession.commit(statusIntent.intentSender)
                }
            }
        } catch (e: Exception) {
            runCatching { session?.abandon() }
            if (sessionId != -1) {
                runCatching { installer.abandonSession(sessionId) }
            }
            UpdateInstallBus.update(
                InstallState.Failed(e.message ?: "下载或安装失败，请重试"),
            )
        } finally {
            runCatching { session?.close() }
        }
    }
}

/** Receives [PackageInstaller] session commit callbacks for current-user installs. */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                        .onFailure {
                            UpdateInstallBus.update(InstallState.Failed("无法打开系统安装确认界面"))
                        }
                } else {
                    UpdateInstallBus.update(InstallState.Failed("系统未返回安装确认界面"))
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                UpdateInstallBus.update(InstallState.Idle)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                UpdateInstallBus.update(InstallState.Idle)
            }

            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                UpdateInstallBus.update(
                    InstallState.Failed("签名冲突：若其他用户安装了不同签名的旧版，请先卸载后再安装"),
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                UpdateInstallBus.update(InstallState.Failed("存储空间不足，无法安装更新"))
            }

            else -> {
                val raw = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                UpdateInstallBus.update(
                    InstallState.Failed(
                        if (raw.isNullOrBlank()) "安装失败，可点击“发布页”手动下载" else "安装失败：$raw",
                    ),
                )
            }
        }
    }
}
