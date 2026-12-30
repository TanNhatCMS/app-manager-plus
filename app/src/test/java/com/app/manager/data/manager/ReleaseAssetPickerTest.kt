package com.app.manager.data.manager

import com.app.manager.domain.model.MicrogPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseAssetPickerTest {

    private fun assets(tag: String) = listOf(
        ReleaseAsset("microg-$tag.apk", "u/$tag.apk"),
        ReleaseAsset("microg-$tag-noicon.apk", "u/$tag-noicon.apk"),
        ReleaseAsset("microg-$tag-icon-arm64-v8a.apk", "a64/$tag.apk"),
        ReleaseAsset("microg-$tag-icon-armeabi-v7a.apk", "a7/$tag.apk"),
        ReleaseAsset("microg-$tag-noicon-arm64-v8a.apk", "a64n/$tag.apk"),
        ReleaseAsset("microg-$tag-noicon-armeabi-v7a.apk", "a7n/$tag.apk")
    )

    private val releases = listOf(
        GitHubRelease("7.3.1-dev.2", prerelease = true, publishedAtMs = 200L, assets = assets("7.3.1-dev.2")),
        GitHubRelease("7.3.1", prerelease = false, publishedAtMs = 100L, assets = assets("7.3.1")),
        GitHubRelease("7.3.0", prerelease = false, publishedAtMs = 50L, assets = assets("7.3.0"))
    )

    @Test
    fun `stable channel picks the newest non-prerelease release`() {
        val (release, asset) = ReleaseAssetPicker.pick(releases, wantPrerelease = false, abiTag = "arm64-v8a", noicon = false)!!
        assertEquals("7.3.1", release.tag)
        assertEquals("a64/7.3.1.apk", asset.url)
    }

    @Test
    fun `beta channel picks the newest prerelease`() {
        val (release, asset) = ReleaseAssetPicker.pick(releases, wantPrerelease = true, abiTag = "arm64-v8a", noicon = false)!!
        assertEquals("7.3.1-dev.2", release.tag)
        assertEquals("a64/7.3.1-dev.2.apk", asset.url)
    }

    @Test
    fun `arm64 device gets the arm64 variant`() {
        val (_, asset) = ReleaseAssetPicker.pick(releases, wantPrerelease = false, abiTag = "arm64-v8a", noicon = false)!!
        assertEquals("a64/7.3.1.apk", asset.url)
    }

    @Test
    fun `32-bit device gets the armeabi-v7a variant`() {
        val (_, asset) = ReleaseAssetPicker.pick(releases, wantPrerelease = false, abiTag = "armeabi-v7a", noicon = false)!!
        assertEquals("a7/7.3.1.apk", asset.url)
    }

    @Test
    fun `unknown ABI falls back to the universal APK`() {
        val (_, asset) = ReleaseAssetPicker.pick(releases, wantPrerelease = false, abiTag = null, noicon = false)!!
        assertEquals("u/7.3.1.apk", asset.url)
    }

    @Test
    fun `noicon flag picks the icon-hidden variant`() {
        val (_, asset) = ReleaseAssetPicker.pick(releases, wantPrerelease = false, abiTag = "arm64-v8a", noicon = true)!!
        assertEquals("a64n/7.3.1.apk", asset.url)
        val (_, universal) = ReleaseAssetPicker.pick(releases, wantPrerelease = false, abiTag = null, noicon = true)!!
        assertEquals("u/7.3.1-noicon.apk", universal.url)
    }

    @Test
    fun `missing prerelease falls back to nothing rather than a stable build`() {
        val stableOnly = releases.filter { !it.prerelease }
        assertNull(ReleaseAssetPicker.pick(stableOnly, wantPrerelease = true, abiTag = "arm64-v8a", noicon = false))
    }

    @Test
    fun `legacy and modern MicroG resolve their own package family`() {
        val mixed = listOf(
            GitHubRelease("8.0.2-dev.11", true, 400L, assets("8.0.2-dev.11")),
            GitHubRelease("8.0.1", false, 300L, assets("8.0.1")),
            GitHubRelease("7.6.3-dev.6", true, 200L, assets("7.6.3-dev.6")),
            GitHubRelease("7.6.2", false, 100L, assets("7.6.2"))
        )
        assertEquals("8.0.1", ReleaseAssetPicker.pick(mixed, false, "arm64-v8a", false, MicrogPackages.MORPHE)?.first?.tag)
        assertEquals("7.6.2", ReleaseAssetPicker.pick(mixed, false, "arm64-v8a", false, MicrogPackages.LEGACY)?.first?.tag)
        assertEquals("8.0.2-dev.11", ReleaseAssetPicker.pick(mixed, true, null, true, MicrogPackages.MORPHE)?.first?.tag)
        // If older releases have paged out, the caller keeps the 7.x fallback; never selects 8.x.
        assertNull(ReleaseAssetPicker.pick(mixed.take(2), false, null, false, MicrogPackages.LEGACY))
    }

    @Test
    fun `arm64 device with 32 bit support can use armv7 when arm64 missing`() {
        val release = GitHubRelease("8.0.1", false, 1L, assets("8.0.1").filterNot { it.name.endsWith("arm64-v8a.apk") })
        assertEquals("armeabi-v7a", ReleaseAssetPicker.pickAsset(release, listOf("arm64-v8a", "armeabi-v7a"), false)?.abi)
        assertEquals("universal", ReleaseAssetPicker.pickAsset(release, listOf("arm64-v8a"), false)?.abi)
    }

    @Test
    fun `never switch icon preference and never use incompatible ABI`() {
        val release = GitHubRelease("8.0.1", false, 1L, assets("8.0.1").filterNot { it.name.contains("-noicon") })
        assertNull(ReleaseAssetPicker.pickAsset(release, listOf("arm64-v8a"), true))
        assertEquals("universal", ReleaseAssetPicker.pickAsset(release, listOf("x86_64", "arm64-v8a"), false)?.abi)
        assertEquals("armeabi-v7a", ReleaseAssetPicker.pickAsset(release, listOf("armeabi-v7a"), false)?.abi)
    }

    @Test
    fun `verified offline fallbacks use compatible split and preserve noicon`() {
        val tag = "8.0.1"
        val url = "https://github.com/MorpheApp/morphe-microg/releases/download/$tag/microg-$tag.apk"
        val arm64 = ReleaseAssetPicker.knownFallback(tag, url, listOf("arm64-v8a"), true)!!
        assertEquals("microg-8.0.1-noicon-arm64-v8a.apk", arm64.name)
        assertEquals(47358705L, arm64.sizeBytes)
        assertEquals("microg-8.0.1-icon-armeabi-v7a.apk", ReleaseAssetPicker.knownFallback(tag, url, listOf("armeabi-v7a"), false)?.name)
        assertEquals("microg-8.0.1-noicon.apk", ReleaseAssetPicker.knownFallback(tag, url, listOf("x86_64"), true)?.name)
        assertNull(ReleaseAssetPicker.knownFallback("99.0.0", url, listOf("arm64-v8a"), true))
    }
}
