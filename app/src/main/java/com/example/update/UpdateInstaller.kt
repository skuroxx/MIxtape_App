package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/** Handles Android system-installer handoff and unknown-app-sources permission checks (never silent). */
interface UpdateInstaller {
    fun canRequestPackageInstalls(): Boolean
    fun openInstallPermissionSettings(): Boolean
    fun launchSystemInstaller(apkFile: File): Boolean
}

class AndroidUpdateInstaller(private val context: Context) : UpdateInstaller {
    private val appContext = context.applicationContext

    override fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    override fun openInstallPermissionSettings(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } else {
            false
        }
    }.getOrDefault(false)

    override fun launchSystemInstaller(apkFile: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(intent)
        true
    }.getOrDefault(false)
}
