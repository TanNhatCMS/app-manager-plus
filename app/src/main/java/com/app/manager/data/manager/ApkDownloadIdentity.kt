package com.app.manager.data.manager

import java.io.File
import java.security.MessageDigest
import com.app.manager.domain.model.RevancedApp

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

/** Logical catalog entry and immutable release identity kept separate: stable/dev never share
 * a directory, and re-patching the same app version or reusing a release URL makes a new file. */
data class ApkBuildKey(
    val entryKey: String,
    val url: String,
    val version: String? = null,
    val patches: String? = null,
    val publishedAt: Long? = null,
    val versionCode: Long? = null
) {
    val token: String get() = hash(listOf(url, version, patches, publishedAt?.toString(), versionCode?.toString()))
    fun directory(root: File): File = File(File(root, "builds"), hash(listOf(entryKey)))
    fun apk(root: File): File = File(directory(root), "$token.apk")

    fun matches(file: File, root: File): Boolean =
        file.absoluteFile == apk(root).absoluteFile && ApkDownloadIdentity.matches(file, url)

    /** Remove only our internal per-entry files, never exported APKs or other entries. */
    fun clearObsolete(root: File, keepCurrent: Boolean = true) {
        val dir = directory(root)
        dir.listFiles()?.forEach { candidate ->
            if (candidate.isFile && cachedName.matches(candidate.name) &&
                (!keepCurrent || !candidate.name.startsWith("$token."))) {
                candidate.delete()
            }
        }
        // Migrate away from pre-build-key flat files, which cannot prove their version.
        val legacyKey = entryKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
        listOf(".apk", ".apk.source", ".apk.part", ".apk.part.meta").forEach {
            File(root, legacyKey + it).takeIf(File::isFile)?.delete()
        }
    }

    companion object {
        private val cachedName = Regex("[0-9a-f]{64}\\.apk(?:\\.source|\\.part(?:\\.meta)?)?")
        /** Match version labels without losing prerelease identifiers. */
        fun versionMatches(actual: String?, expected: String?): Boolean {
            if (actual.isNullOrBlank() || expected.isNullOrBlank()) return false
            fun normalize(value: String) = value.trim().removePrefix("v")
                .replace(Regex("""[\s()\[\]]+"""), ".").trim('.')
            val a = normalize(actual)
            val e = normalize(expected)
            val numeric = Regex("""\d+(?:\.\d+)*""")
            return a == e || (numeric.matches(a) && numeric.matches(e) &&
                com.app.manager.core.common.VersionComparator.compare(a, e) == 0)
        }

        fun from(app: RevancedApp) = ApkBuildKey(app.entryKey, app.downloadUrl,
            app.latestVersionName, app.patchVersion, app.updatedAt, app.latestVersionCode)
        private fun hash(fields: List<String?>): String {
            val encoded = fields.joinToString("") { if (it == null) "-1:" else "${it.length}:$it" }
            return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
