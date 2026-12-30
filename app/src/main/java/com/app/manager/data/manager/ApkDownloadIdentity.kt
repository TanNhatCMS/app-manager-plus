package com.app.manager.data.manager

import java.io.File

/** A cached or partial APK is reusable only for its original exact release asset URL. */
object ApkDownloadIdentity {
    fun sourceFile(apk: File) = File(apk.path + ".source")

    fun matches(apk: File, url: String): Boolean =
        apk.isFile && runCatching { sourceFile(apk).readText() == url }.getOrDefault(false)

    fun readResumeBytes(part: File, meta: File, url: String): Long {
        if (!part.isFile || !meta.isFile) return 0L
        val lines = runCatching { meta.readLines() }.getOrNull() ?: return 0L
        if (lines.size != 2 || lines[0] != url) return 0L
        val recorded = lines[1].toLongOrNull() ?: return 0L
        // A crash after writing bytes but before persisting metadata must not append at the
        // wrong offset. Restart when the recorded size and actual size disagree.
        return recorded.takeIf { it > 0L && it == part.length() } ?: 0L
    }

    fun saveResume(meta: File, url: String, bytes: Long) {
        meta.writeText("$url\n$bytes")
    }
}
