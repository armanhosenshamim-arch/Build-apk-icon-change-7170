package com.example.ui.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

object ApkSystemActions {

    fun getShareUri(context: Context, apkFilePath: String): Uri? {
        val file = File(apkFilePath)
        if (!file.exists() || !file.canRead() || file.length() == 0L) return null
        return runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        }.getOrNull()
    }

    fun launchShareApkChooser(
        context: Context,
        apkFilePath: String,
        appName: String,
        onError: (String) -> Unit
    ) {
        val uri = getShareUri(context, apkFilePath)
        if (uri == null) {
            onError("Unable to share APK")
            return
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$appName APK")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        runCatching {
            val chooser = Intent.createChooser(shareIntent, "Share $appName APK")
            context.startActivity(chooser)
        }.onFailure {
            onError("Unable to share APK")
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun buildPackageInstallIntent(context: Context, apkFilePath: String): Intent? {
        val uri = getShareUri(context, apkFilePath) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
