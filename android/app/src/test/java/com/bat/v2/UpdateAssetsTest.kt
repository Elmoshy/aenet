package com.bat.v2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The updater must select the APK whose release label matches the installed build. */
class UpdateAssetsTest {

    private val releaseTag = "v2.0.1"
    private val release = listOf(
        "AENET-Android-universal-$releaseTag.apk",
        "AENET-Android-universal-64-$releaseTag.apk",
        "AENET-Android-universal-32-$releaseTag.apk",
        "AENET-Windows-$releaseTag-Setup.exe",
        "SHA256SUMS.txt"
    )

    private fun labelFor(vararg libs: String, deviceAbis: List<String> = listOf("arm64-v8a", "armeabi-v7a")) =
        UpdateAssets.releaseLabel(libs.toList(), deviceAbis)

    @Test
    fun multiAbiInstallMapsToUniversalLabel() {
        assertEquals(UpdateAssets.UNIVERSAL, labelFor("arm64-v8a", "armeabi-v7a"))
    }

    @Test
    fun arm64InstallMapsToUniversal64Label() {
        assertEquals(UpdateAssets.UNIVERSAL_64, labelFor("arm64-v8a"))
    }

    @Test
    fun armeabiInstallMapsToUniversal32Label() {
        assertEquals(UpdateAssets.UNIVERSAL_32, labelFor("armeabi-v7a"))
    }

    @Test
    fun eachBuildPicksItsExactFilenameEvenWhenAssetOrderIsReversed() {
        val reversed = release.reversed()
        assertEquals(
            "AENET-Android-universal-$releaseTag.apk",
            UpdateAssets.assetName(reversed, UpdateAssets.UNIVERSAL, releaseTag)
        )
        assertEquals(
            "AENET-Android-universal-64-$releaseTag.apk",
            UpdateAssets.assetName(reversed, UpdateAssets.UNIVERSAL_64, releaseTag)
        )
        assertEquals(
            "AENET-Android-universal-32-$releaseTag.apk",
            UpdateAssets.assetName(reversed, UpdateAssets.UNIVERSAL_32, releaseTag)
        )
    }

    @Test
    fun a32BitApkOnA64BitChipStillPicksThe32BitLabel() {
        // The installed APK, not the chip's full ABI list, decides which APK updates it.
        assertEquals(
            UpdateAssets.UNIVERSAL_32,
            labelFor("armeabi-v7a", deviceAbis = listOf("arm64-v8a", "armeabi-v7a"))
        )
    }

    @Test
    fun noApkLibraryFallsBackToTheDeviceAbiAndMapsItToReleaseLabel() {
        assertEquals(UpdateAssets.UNIVERSAL_64, labelFor(deviceAbis = listOf("arm64-v8a")))
        assertEquals(UpdateAssets.UNIVERSAL_32, labelFor(deviceAbis = listOf("armeabi-v7a")))
    }

    @Test
    fun aBuildWithoutItsOwnAssetNeverTakesAnotherArchitecture() {
        val universalOnly = listOf("AENET-Android-universal-$releaseTag.apk")
        assertNull(UpdateAssets.assetName(universalOnly, UpdateAssets.UNIVERSAL_64, releaseTag))
        assertNull(UpdateAssets.assetName(universalOnly, UpdateAssets.UNIVERSAL_32, releaseTag))
        assertNull(UpdateAssets.assetName(release, "x86", releaseTag))
        assertNull(UpdateAssets.assetName(release, "", releaseTag))
    }

    @Test
    fun assetNameUsesTheExactReleaseTag() {
        assertNull(UpdateAssets.assetName(release, UpdateAssets.UNIVERSAL, "v2.0.10"))
    }
}
