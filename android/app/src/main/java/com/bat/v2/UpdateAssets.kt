package com.bat.v2

/** Chooses the exact release APK label for the build that is actually installed. */
object UpdateAssets {

    const val UNIVERSAL = "universal"
    const val UNIVERSAL_64 = "universal-64"
    const val UNIVERSAL_32 = "universal-32"

    private const val PREFIX = "AENET-Android-"
    private const val SUFFIX = ".apk"

    /**
     * The release label for the installed APK's ABI set. A universal install carries both supported
     * ABIs; an architecture-specific install carries one. If the APK has no native library, use the
     * device's primary ABI as the best answer left.
     */
    fun releaseLabel(libsInApk: Collection<String>, supportedAbis: List<String>): String {
        val inApk = libsInApk.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        val abi = when {
            inApk.size > 1 -> return UNIVERSAL
            inApk.size == 1 -> inApk[0]
            else -> supportedAbis.firstOrNull()?.trim().orEmpty()
        }
        return when (abi) {
            "arm64-v8a" -> UNIVERSAL_64
            "armeabi-v7a" -> UNIVERSAL_32
            else -> abi
        }
    }

    /** The exact release asset for [label] and [releaseTag], or null if it is absent. */
    fun assetName(assetNames: Collection<String>, label: String, releaseTag: String): String? {
        if (label.isBlank() || releaseTag.isBlank()) return null
        val expected = "$PREFIX$label-$releaseTag$SUFFIX"
        return expected.takeIf { it in assetNames }
    }
}
