package com.bat.v2

/**
 * Chooses the release APK that belongs to the build that is actually installed.
 *
 * A release carries one APK per architecture plus a universal one, and the updater must take the
 * matching file: a universal build updates from the universal APK, an arm64-v8a build from the
 * arm64-v8a APK, and an armeabi-v7a build from the armeabi-v7a APK. Falling back to another
 * architecture would either download a needlessly large file or hand a 32-bit ROM an APK it cannot
 * install, so [assetName] never picks a file for a different architecture.
 */
object UpdateAssets {

    const val UNIVERSAL = "universal"
    const val ARM64 = "arm64-v8a"
    const val ARMV7 = "armeabi-v7a"

    private const val PREFIX = "AENET-Android-"
    private const val SUFFIX = ".apk"

    /**
     * The tag of the installed build, read from the ABIs its own APK carries.
     *
     * An APK with more than one ABI is the universal build. An APK with exactly one ABI is that
     * architecture. When the APK carries no native library at all, the device's own primary ABI is
     * the best answer left.
     */
    fun buildTag(libsInApk: Collection<String>, supportedAbis: List<String>): String {
        val inApk = libsInApk.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        return when {
            inApk.size > 1 -> UNIVERSAL
            inApk.size == 1 -> inApk[0]
            else -> supportedAbis.firstOrNull()?.trim().orEmpty()
        }
    }

    /** The release asset for [tag], or null when the release has no APK for that build. */
    fun assetName(assetNames: Collection<String>, tag: String): String? {
        if (tag.isBlank()) return null
        val wanted = "$PREFIX$tag-"
        return assetNames.firstOrNull { name ->
            name.length > wanted.length + SUFFIX.length &&
                name.startsWith(PREFIX, ignoreCase = true) &&
                name.startsWith(wanted, ignoreCase = true) &&
                name.endsWith(SUFFIX, ignoreCase = true)
        }
    }
}
