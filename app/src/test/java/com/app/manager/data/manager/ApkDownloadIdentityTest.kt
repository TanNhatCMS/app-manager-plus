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
}
