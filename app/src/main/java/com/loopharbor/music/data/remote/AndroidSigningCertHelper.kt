package com.loopharbor.music.data.remote

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

data class AndroidAppIdentity(
    val packageName: String,
    val signingCertSha1: String,
)

object AndroidSigningCertHelper {

    fun getAppIdentity(context: Context): AndroidAppIdentity? {
        val pkgName = context.packageName
        val certSha1 = getSigningCertSha1(context) ?: return null
        return AndroidAppIdentity(packageName = pkgName, signingCertSha1 = certSha1)
    }

    @Suppress("DEPRECATION")
    fun getSigningCertSha1(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val signatureBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                val signingInfo = info.signingInfo
                val sig = signingInfo?.apkContentsSigners?.firstOrNull()
                    ?: signingInfo?.signingCertificateHistory?.firstOrNull()
                sig?.toByteArray()
            } else {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES,
                )
                info.signatures?.firstOrNull()?.toByteArray()
            }
            signatureBytes?.let { sha1Hex(it) }
        }.getOrNull()
    }

    fun sha1Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02X", b))
        }
        return sb.toString()
    }
}
