package com.bat.v2

import android.content.Context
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

    data class Release(
        val version: String,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        val checksumsUrl: String
    )

    fun check(tryLocalProxy: Boolean = false): Release {
        val json = JSONObject(readUrl(RELEASE_API, tryLocalProxy))
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) {
            throw IllegalStateException("GitHub did not return a stable release")
        }

        val version = json.optString("tag_name").removePrefix("v").trim()
        if (version.isBlank()) throw IllegalStateException("Release version is missing")

        val assets = json.getJSONArray("assets")
        var apkName: String? = null
        var apkUrl: String? = null
        var checksumsUrl: String? = null

        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.startsWith("AENET-Android-") && name.endsWith(".apk", true)) {
                apkName = name
                apkUrl = url
            } else if (name == "SHA256SUMS.txt") {
                checksumsUrl = url
            }
        }

        return Release(
            version = version,
            notes = json.optString("body"),
            apkName = apkName ?: throw IllegalStateException("Android APK asset was not found"),
            apkUrl = apkUrl ?: throw IllegalStateException("Android APK download URL is missing"),
            checksumsUrl = checksumsUrl ?: throw IllegalStateException("SHA256SUMS.txt was not found")
        )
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
        val checksumText = readUrl(release.checksumsUrl, tryLocalProxy)
        val expected = checksumText.lineSequence()
            .mapNotNull { line ->
                val match = Regex("^([a-fA-F0-9]{64})\\s+\\*?(.+?)\\s*$").find(line)
                match?.let { it.groupValues[2] to it.groupValues[1].lowercase() }
            }
            .firstOrNull { it.first == release.apkName }?.second
            ?: throw IllegalStateException("APK checksum is missing from SHA256SUMS.txt")

        val output = File(
            context.cacheDir,
            "aenet-update-${release.version}.apk"
        )
        val connection = openConnection(release.apkUrl, tryLocalProxy).apply {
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
