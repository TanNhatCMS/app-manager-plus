package com.app.manager.data.manager

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ApkDownloadIdentityTest {
    @Test fun cachedApkRequiresMatchingUrl() {
        val apk = File.createTempFile("apk-identity", ".apk")
        val source = ApkDownloadIdentity.sourceFile(apk)
        try {
            assertFalse(ApkDownloadIdentity.matches(apk, "arm64-icon"))
            source.writeText("arm64-icon")
            assertTrue(ApkDownloadIdentity.matches(apk, "arm64-icon"))
            assertFalse(ApkDownloadIdentity.matches(apk, "arm64-noicon"))
            assertFalse(ApkDownloadIdentity.matches(apk, "armv7-icon"))
        } finally { apk.delete(); source.delete() }
    }

    @Test fun partialDownloadCannotResumeFromDifferentAssetOrLength() {
        val part = File.createTempFile("apk-identity", ".part")
        val meta = File.createTempFile("apk-identity", ".meta")
        try {
            part.writeBytes(byteArrayOf(1, 2, 3))
            ApkDownloadIdentity.saveResume(meta, "arm64", 3L)
            assertEquals(3L, ApkDownloadIdentity.readResumeBytes(part, meta, "arm64"))
            assertEquals(0L, ApkDownloadIdentity.readResumeBytes(part, meta, "armv7"))
            part.appendBytes(byteArrayOf(4))
            assertEquals(0L, ApkDownloadIdentity.readResumeBytes(part, meta, "arm64"))
        } finally { part.delete(); meta.delete() }
    }

    @Test fun buildPathsChangeForVersionPatchAndPublicationEvenWithSameUrl() {
        val root = kotlin.io.path.createTempDirectory("version-cache").toFile()
        try {
            val old = ApkBuildKey("app#stable#1", "https://example.test/stable.apk", "3.6.35", "2.8.0", 100)
            val next = old.copy(version = "3.6.36")
            assertNotEquals(old.apk(root), next.apk(root))
            assertNotEquals(old.apk(root), old.copy(patches = "2.9.0").apk(root))
            assertNotEquals(old.apk(root), old.copy(publishedAt = 200).apk(root))
            assertNotEquals(old.apk(root), old.copy(url = "https://example.test/noicon.apk").apk(root))
            assertNotEquals(old.apk(root), old.copy(entryKey = "app#beta#2").apk(root))
        } finally { root.deleteRecursively() }
    }

    @Test fun cleanupRemovesOldBuildAndLegacyCacheButKeepsOtherChannel() {
        val root = kotlin.io.path.createTempDirectory("version-cache").toFile()
        try {
            val old = ApkBuildKey("app#stable#1", "https://example.test/stable.apk", "3.6.35")
            val next = old.copy(version = "3.6.36")
            val beta = old.copy(entryKey = "app#beta#2")
            listOf(old, next, beta).forEach {
                val apk = it.apk(root)
                apk.parentFile.mkdirs()
                apk.writeBytes(byteArrayOf(1))
                ApkDownloadIdentity.sourceFile(apk).writeText(it.url)
            }
            val legacy = File(root, "app_stable_1.apk").apply { writeText("old") }
            next.clearObsolete(root)
            assertFalse(old.apk(root).exists())
            assertFalse(ApkDownloadIdentity.sourceFile(old.apk(root)).exists())
            assertFalse(legacy.exists())
            assertTrue(next.matches(next.apk(root), root))
            assertTrue(beta.matches(beta.apk(root), root))
            next.clearObsolete(root, keepCurrent = false)
            assertFalse(next.apk(root).exists())
            assertTrue(beta.apk(root).exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun manifestVersionMustMatchIncludingPrereleaseSuffix() {
        assertTrue(ApkBuildKey.versionMatches("3.6.36", "3.6.36"))
        assertFalse(ApkBuildKey.versionMatches("3.6.35", "3.6.36"))
        assertFalse(ApkBuildKey.versionMatches("8.0.2-dev.10", "8.0.2-dev.11"))
        assertFalse(ApkBuildKey.versionMatches("8.0.2-beta.11", "8.0.2-dev.11"))
        assertTrue(ApkBuildKey.versionMatches("2.0.3 (41-d04e542)", "2.0.3.41-d04e542"))
        assertFalse(ApkBuildKey.versionMatches(null, "3.6.36"))
    }

    @Test fun consumedApkCannotBeRecoveredEvenIfSourceMarkerRemains() {
        val root = kotlin.io.path.createTempDirectory("version-cache").toFile()
        try {
            val build = ApkBuildKey("app#beta#2", "https://example.test/beta.apk", "8.0.2-dev.11")
            val file = build.apk(root)
            file.parentFile.mkdirs()
            file.writeBytes(byteArrayOf(1))
            ApkDownloadIdentity.sourceFile(file).writeText(build.url)
            assertTrue(build.matches(file, root))
            file.delete()
            assertFalse(build.matches(file, root))
        } finally { root.deleteRecursively() }
    }
}
