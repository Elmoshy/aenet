package com.bat.v2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The updater has to hand every build the APK of its own architecture. Each case here is one
 * installed APK and the asset the updater must choose for it.
 */
class UpdateAssetsTest {

    private val release = listOf(
        "AENET-Android-arm64-v8a-v2.0.1.apk",
        "AENET-Android-armeabi-v7a-v2.0.1.apk",
        "AENET-Android-universal-v2.0.1.apk",
        "AENET-Windows-v2.0.1-Setup.exe",
        "SHA256SUMS.txt"
    )

    private fun tagFor(vararg libs: String, deviceAbis: List<String> = listOf("arm64-v8a", "armeabi-v7a")) =
        UpdateAssets.buildTag(libs.toList(), deviceAbis)

    @Test
    fun universalBuildUpdatesFromUniversalApk() {
        val tag = tagFor("arm64-v8a", "armeabi-v7a")
        assertEquals(UpdateAssets.UNIVERSAL, tag)
        assertEquals(
            "AENET-Android-universal-v2.0.1.apk",
            UpdateAssets.assetName(release, tag)
        )
    }

    @Test
    fun arm64BuildUpdatesFromArm64Apk() {
        val tag = tagFor("arm64-v8a")
        assertEquals(UpdateAssets.ARM64, tag)
        assertEquals(
            "AENET-Android-arm64-v8a-v2.0.1.apk",
            UpdateAssets.assetName(release, tag)
        )
    }

    @Test
    fun armeabiBuildUpdatesFromArmeabiApk() {
        val tag = tagFor("armeabi-v7a")
        assertEquals(UpdateAssets.ARMV7, tag)
        assertEquals(
            "AENET-Android-armeabi-v7a-v2.0.1.apk",
            UpdateAssets.assetName(release, tag)
        )
    }

    @Test
    fun a32BitApkOnA64BitChipStillPicksThe32BitAsset() {
        // Galaxy A10: a 64-bit chip whose ROM only accepts armeabi-v7a, so the installed APK is 32-bit
        val tag = tagFor("armeabi-v7a", deviceAbis = listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(UpdateAssets.ARMV7, tag)
        assertEquals(
            "AENET-Android-armeabi-v7a-v2.0.1.apk",
            UpdateAssets.assetName(release, tag)
        )
    }

    @Test
    fun noApkLibraryFallsBackToTheDeviceAbi() {
        assertEquals(UpdateAssets.ARM64, tagFor(deviceAbis = listOf("arm64-v8a")))
        assertEquals(UpdateAssets.ARMV7, tagFor(deviceAbis = listOf("armeabi-v7a")))
    }

    @Test
    fun aBuildWithoutItsOwnAssetNeverTakesAnotherArchitecture() {
        val universalOnly = listOf("AENET-Android-universal-v2.0.1.apk")
        assertNull(UpdateAssets.assetName(universalOnly, UpdateAssets.ARM64))
        assertNull(UpdateAssets.assetName(universalOnly, UpdateAssets.ARMV7))
        assertNull(UpdateAssets.assetName(release, "x86"))
        assertNull(UpdateAssets.assetName(release, ""))
    }

    @Test
    fun theArm64TagDoesNotMatchTheArmeabiAsset() {
        // "arm64-v8a" and "armeabi-v7a" share a prefix; the separator has to decide
        assertEquals(
            "AENET-Android-arm64-v8a-v2.0.1.apk",
            UpdateAssets.assetName(release.reversed(), UpdateAssets.ARM64)
        )
        assertEquals(
            "AENET-Android-armeabi-v7a-v2.0.1.apk",
            UpdateAssets.assetName(release, UpdateAssets.ARMV7)
        )
    }
}
