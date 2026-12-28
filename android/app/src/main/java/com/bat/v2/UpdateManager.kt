package com.bat.v2

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest

/**
 * Stable GitHub Releases updater. When ÆNET is connected, updater traffic is
 * sent through the local Xray SOCKS inbound instead of bypassing the tunnel.
 * Downloads are accepted only after SHA-256 verification.
 */
object UpdateManager {
    private const val RELEASE_API =
        "https://api.github.com/repos/Elmoshy/aenet/releases/latest"
    private val LOCAL_SOCKS_PROXY =
        Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 10808))

    /**
     * The latest stable release. The APK fields are null when the release has no Android asset yet
     * (a release created before its build finished), which is not an error: the version alone decides
     * whether there is anything to install.
     */
    data class Release(
        val version: String,
        val code: Int,
        val notes: String,
        val apkName: String?,
        val apkUrl: String?,
        val checksumsUrl: String?
    )

    /** v2.3.0 -> 230, the same build number the CI writes into versionCode */
    fun releaseCode(version: String): Int {
        val p = version.trim().removePrefix("v").substringBefore('-').split('.')
        val major = p.getOrNull(0)?.toIntOrNull() ?: 0
        val minor = p.getOrNull(1)?.toIntOrNull() ?: 0
        val patch = p.getOrNull(2)?.toIntOrNull() ?: 0
        return major * 100 + minor * 10 + patch
    }

    fun check(context: Context, tryLocalProxy: Boolean = false): Release {
        val json = JSONObject(readUrl(RELEASE_API, tryLocalProxy))
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) {
            throw IllegalStateException("GitHub did not return a stable release")
        }

        val version = json.optString("tag_name").removePrefix("v").trim()
        if (version.isBlank()) throw IllegalStateException("Release version is missing")

        val assets = json.getJSONArray("assets")
        // a release carries one APK per architecture plus a universal one, and this build updates
        // from the APK of its own architecture only (see UpdateAssets)
        val apks = mutableListOf<Pair<String, String>>()
        var checksumsUrl: String? = null

        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.startsWith("AENET-Android-") && name.endsWith(".apk", true)) {
                apks.add(name to url)
            } else if (name == "SHA256SUMS.txt") {
                checksumsUrl = url
            }
        }

        val tag = installedTag(context)
        val pickedName = UpdateAssets.assetName(apks.map { it.first }, tag)
        val picked = apks.firstOrNull { it.first == pickedName }
        val apkName = picked?.first
        val apkUrl = picked?.second

        return Release(
            version = version,
            code = releaseCode(version),
            notes = json.optString("body"),
            apkName = apkName,
            apkUrl = apkUrl,
            checksumsUrl = checksumsUrl
        )
    }

    /**
     * The architecture of the APK that is installed right now: the ABIs its own lib/ entries carry.
     * A universal install carries two, an arm64-v8a install one, an armeabi-v7a install one.
     */
    private fun installedTag(context: Context): String {
        val abis = linkedSetOf<String>()
        try {
            java.util.zip.ZipFile(context.applicationInfo.sourceDir).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val path = entries.nextElement().name
                    if (!path.startsWith("lib/")) continue
                    val rest = path.removePrefix("lib/")
                    val slash = rest.indexOf('/')
                    if (slash > 0) abis.add(rest.substring(0, slash))
                }
            }
        } catch (_: Exception) {
            // an unreadable APK falls back to the ABIs the device reports
        }
        return UpdateAssets.buildTag(abis, Build.SUPPORTED_ABIS?.toList().orEmpty())
    }

    fun compareVersions(left: String, right: String): Int {
        fun parts(value: String): List<Int> =
            value.trim().removePrefix("v").substringBefore('-')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }

        val a = parts(left)
        val b = parts(right)
        for (i in 0 until maxOf(a.size, b.size)) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun downloadAndVerify(
        context: Context,
        release: Release,
        tryLocalProxy: Boolean = false,
        onProgress: (percent: Int, received: Long, total: Long) -> Unit
    ): File {
        val apkName = release.apkName ?: throw IllegalStateException("this release has no APK for this phone")
        val apkUrl = release.apkUrl ?: throw IllegalStateException("this release has no APK for this phone")
        val checksumsUrl = release.checksumsUrl ?: throw IllegalStateException("this release has no checksum file")
        val checksumText = readUrl(checksumsUrl, tryLocalProxy)
        val expected = checksumText.lineSequence()
            .mapNotNull { line ->
                val match = Regex("^([a-fA-F0-9]{64})\\s+\\*?(.+?)\\s*$").find(line)
                match?.let { it.groupValues[2] to it.groupValues[1].lowercase() }
            }
            .firstOrNull { it.first == apkName }?.second
            ?: throw IllegalStateException("APK checksum is missing from SHA256SUMS.txt")

        val output = File(
            context.cacheDir,
            "aenet-update-${release.version}.apk"
        )
        val connection = openConnection(apkUrl, tryLocalProxy).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AENET-Android-Updater")
            connect()
        }

        try {
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(output).use { file ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        file.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        received += count
                        val percent = if (total > 0) ((received * 100) / total).toInt().coerceIn(0, 100) else 0
                        onProgress(percent, received, total)
                    }
                    file.fd.sync()
                }
            }

            val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (!actual.equals(expected, ignoreCase = true)) {
                output.delete()
                throw SecurityException("SHA-256 verification failed. The downloaded APK was rejected")
            }
            onProgress(100, received, total)
            return output
        } catch (e: Exception) {
            output.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    private fun readUrl(address: String, tryLocalProxy: Boolean): String {
        val connection = openConnection(address, tryLocalProxy).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AENET-Android-Updater")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("GitHub returned HTTP $code")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(address: String, tryLocalProxy: Boolean): HttpURLConnection {
        val url = URL(address)
        val raw = if (tryLocalProxy) {
            url.openConnection(LOCAL_SOCKS_PROXY)
        } else {
            url.openConnection()
        }
        return raw as HttpURLConnection
    }
}
