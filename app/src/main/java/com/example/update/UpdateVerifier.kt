package com.example.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Verifies a downloaded update APK before exposing the "Install Update" action:
 * 1. Non-empty file and exact byte length check when the release asset size is known.
 * 2. SHA-256 integrity check (verified against `SHA256SUMS.txt` when published alongside the release).
 * 3. Package ID, minimum versionCode, and signing-certificate SHA-256 match against the installed app.
 */
object UpdateVerifier {

    data class ArchiveSummary(
        val packageName: String,
        val versionCode: Long,
        val signingCertSha256: Set<String>
    )

    sealed interface Result {
        data class Verified(val sha256Hex: String) : Result
        data class Rejected(val reason: String) : Result
    }

    interface Inspector {
        val installedPackageName: String
        val installedVersionCode: Long
        val installedCertSha256: Set<String>
        fun inspectArchive(apkFile: File): ArchiveSummary?
    }

    fun defaultInspector(context: Context): Inspector = AndroidArchiveInspector(context.applicationContext)

    fun verify(
        apkFile: File,
        expectedSizeBytes: Long,
        expectedSha256: String?,
        inspector: Inspector
    ): Result {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return Result.Rejected("Downloaded APK file is missing or empty.")
        }
        if (expectedSizeBytes > 0L && apkFile.length() != expectedSizeBytes) {
            return Result.Rejected("Downloaded APK size (${apkFile.length()} B) does not match expected ($expectedSizeBytes B).")
        }

        val actualSha256 = sha256Hex(apkFile)
        val normalizedExpected = expectedSha256?.trim()?.lowercase()?.takeIf { it.length == 64 }
        if (expectedSha256 != null && normalizedExpected == null) {
            return Result.Rejected("Release checksum format is invalid.")
        }
        if (normalizedExpected != null && actualSha256 != normalizedExpected) {
            return Result.Rejected("APK SHA-256 checksum mismatch.")
        }

        val archive = inspector.inspectArchive(apkFile)
            ?: return Result.Rejected("Could not parse downloaded APK package metadata.")
        if (archive.packageName != inspector.installedPackageName) {
            return Result.Rejected("APK package ID (${archive.packageName}) does not match Mixtape.")
        }
        if (archive.versionCode < inspector.installedVersionCode) {
            return Result.Rejected("APK version code (${archive.versionCode}) is older than installed (${inspector.installedVersionCode}).")
        }
        if (archive.signingCertSha256.isEmpty() || inspector.installedCertSha256.isEmpty()) {
            return Result.Rejected("APK signing certificate could not be verified.")
        }
        if (archive.signingCertSha256.intersect(inspector.installedCertSha256).isEmpty()) {
            return Result.Rejected("APK signing certificate does not match the installed Mixtape build.")
        }
        return Result.Verified(actualSha256)
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Parses standard `sha256sum` output lines (`<64-hex>  <filename>`), matching [apkName] if present. */
    fun parseSha256Sums(text: String, apkName: String): String? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        var fallback: String? = null
        for (line in lines) {
            val parts = line.split(Regex("""\s+"""), limit = 2)
            val hash = parts.getOrNull(0)?.lowercase()?.takeIf { it.matches(Regex("^[0-9a-f]{64}$")) } ?: continue
            val name = parts.getOrNull(1)?.removePrefix("*")?.substringAfterLast('/')
            if (name == null) {
                if (lines.size == 1) fallback = hash
            } else if (name == apkName) {
                return hash
            } else if (fallback == null && name.endsWith(".apk", ignoreCase = true)) {
                fallback = hash
            }
        }
        return fallback
    }

    private class AndroidArchiveInspector(private val context: Context) : Inspector {
        private val pm: PackageManager = context.packageManager

        override val installedPackageName: String get() = context.packageName

        override val installedVersionCode: Long
            get() {
                val info = getPackageInfoCompat(context.packageName) ?: return 0L
                return versionCodeCompat(info)
            }

        override val installedCertSha256: Set<String>
            get() {
                val info = getPackageInfoCompat(context.packageName) ?: return emptySet()
                return certDigests(info)
            }

        override fun inspectArchive(apkFile: File): ArchiveSummary? {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } ?: return null
            val pkg = info.packageName ?: return null
            return ArchiveSummary(pkg, versionCodeCompat(info), certDigests(info))
        }

        private fun getPackageInfoCompat(pkg: String): PackageInfo? = runCatching {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, flags)
            }
        }.getOrNull()

        private fun versionCodeCompat(info: PackageInfo): Long =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()

        private fun certDigests(info: PackageInfo): Set<String> {
            val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val si = info.signingInfo
                when {
                    si == null -> null
                    si.hasMultipleSigners() -> si.apkContentsSigners
                    else -> si.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                info.signatures
            }
            return sigs.orEmpty().map { sig ->
                MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.toSet()
        }
    }
}
