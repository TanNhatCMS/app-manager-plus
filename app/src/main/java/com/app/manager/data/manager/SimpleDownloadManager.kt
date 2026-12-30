package com.app.manager.data.manager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.app.manager.core.di.NetworkModule.DownloadClient
import com.app.manager.data.local.preferences.PreferencesManager
import com.app.manager.domain.model.AppDownload
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.IOException
import java.io.FileInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SimpleDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @DownloadClient private val okHttpClient: OkHttpClient,
    private val preferencesManager: PreferencesManager
) {
    private val activeDownloads = ConcurrentHashMap<String, AppDownload>()

    /** Live OkHttp calls per package — cancelling one actually stops the transfer. */
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val activeGenerations = mutableMapOf<String, Any>()

    fun getActiveDownloads(): Map<String, AppDownload> = activeDownloads.toMap()

    /** Remove only this consumed completion, never a newer transfer under the same entry key. */
    fun acknowledgeCompleted(downloadKey: String, filePath: String) {
        activeDownloads[downloadKey]?.takeIf { it.isComplete && it.filePath == filePath }?.let {
            activeDownloads.remove(downloadKey, it)
        }
    }

    fun cancelDownload(downloadKey: String) {
        synchronized(activeCalls) {
            activeGenerations.remove(downloadKey)
            activeDownloads.remove(downloadKey)
            activeCalls.remove(downloadKey)?.cancel()
        }
    }

    /**
     * [downloadKey] identifies the catalog entry, not just the package: stable and dev entries
     * of one app share the packageName but download different assets, so their calls, progress
     * and files must never collide (keyed by [RevancedApp.entryKey] by the caller).
     */
    fun downloadApp(
        packageName: String,
        downloadUrl: String,
        downloadKey: String = packageName,
        buildKey: ApkBuildKey = ApkBuildKey(downloadKey, downloadUrl)
    ): Flow<AppDownload> = flow {
        val configuredPath = runCatching { preferencesManager.getAppConfig().downloadPath }.getOrDefault("")
        val internalDir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val outputFile = buildKey.apk(internalDir)
        outputFile.parentFile?.mkdirs()
        val partFile = File(outputFile.path + ".part")
        val metaFile = File(outputFile.path + ".part.meta")

        // A superseded transfer must not retry under the new request's entry key.
        val generation = Any()
        synchronized(activeCalls) {
            activeGenerations[downloadKey] = generation
            activeDownloads.remove(downloadKey)
            activeCalls.remove(downloadKey)?.cancel()
        }
        fun checkCurrent() {
            if (synchronized(activeCalls) { activeGenerations[downloadKey] !== generation }) {
                throw kotlinx.coroutines.CancellationException("Download superseded: $downloadKey")
            }
        }

        try {

        // Bytes already in the .part file, resumed via an HTTP Range request.
        var received = ApkDownloadIdentity.readResumeBytes(partFile, metaFile, downloadUrl)
        if (received == 0L) {
            partFile.delete()
            metaFile.delete()
        }

        var attempt = 0
        var completedDownload: AppDownload? = null

        while (completedDownload == null) {
            val call = buildCall(downloadUrl, received)
            synchronized(activeCalls) {
                checkCurrent()
                activeCalls[downloadKey] = call
            }
            try {
                val response = call.execute()
                if (!response.isSuccessful) {
                    throw IOException("Download failed with code ${response.code}")
                }
                val body = response.body ?: throw IOException("Response body is empty")

                val appending = response.code == 206 && received > 0L
                if (!appending) {
                    // The server ignored the Range (or nothing to resume): start over.
                    received = 0L
                    partFile.delete()
                    metaFile.delete()
                }

                val remaining = body.contentLength().coerceAtLeast(1L)
                val totalBytes = received + remaining

                // A volume that cannot hold the file ends as a truncated download — which the
                // system installer later reports as a misleading "parse error" (seen on
                // Samsung One UI with a full disk). Refuse before writing.
                val freeBytes = runCatching { StatFs(internalDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
                if (freeBytes + partFile.length() < totalBytes + STORAGE_MARGIN_BYTES) {
                    throw IOException(
                        "Insufficient storage: need ~${totalBytes + STORAGE_MARGIN_BYTES} bytes, " +
                            "only $freeBytes free for $packageName"
                    )
                }

                val output = FileOutputStream(partFile, appending)

                // The stall watchdog lives on another thread and only cancels the call — the
                // copy loop below does every emit, so the Flow invariant is never broken.
                val lastProgressAt = AtomicLong(System.currentTimeMillis())
                val watchdog = Thread {
                    while (!call.isCanceled()) {
                        if (System.currentTimeMillis() - lastProgressAt.get() > STALL_TIMEOUT_MS) {
                            call.cancel()
                            return@Thread
                        }
                        try {
                            Thread.sleep(WATCHDOG_POLL_MS)
                        } catch (_: InterruptedException) {
                            return@Thread
                        }
                    }
                }.apply { isDaemon = true; start() }

                try {
                    body.byteStream().use { input ->
                        output.use { out ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                checkCurrent()
                                out.write(buffer, 0, read)
                                received += read
                                lastProgressAt.set(System.currentTimeMillis())
                                ApkDownloadIdentity.saveResume(metaFile, downloadUrl, received)

                                val progress = (received.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val item = AppDownload(
                                    packageName = packageName,
                                    url = downloadUrl,
                                    filePath = outputFile.absolutePath,
                                    progress = progress,
                                    isComplete = false
                                )
                                synchronized(activeCalls) { checkCurrent(); activeDownloads[downloadKey] = item }
                                emit(item)
                            }
                        }
                    }
                } finally {
                    watchdog.interrupt()
                }

                if (received < totalBytes) {
                    // Server closed the connection early — the .part file is valid, so the
                    // retry below resumes instead of restarting from zero.
                    throw IOException("Download truncated: $received of $totalBytes bytes")
                }

                checkCurrent()
                runCatching {
                    ApkDownloadIdentity.sourceFile(outputFile).delete()
                    if (outputFile.exists()) outputFile.delete()
                    if (!partFile.renameTo(outputFile)) {
                        throw IOException("Could not move completed download into place")
                    }
                    metaFile.delete()
                    ApkDownloadIdentity.sourceFile(outputFile).writeText(downloadUrl)
                }.onFailure { throw it }

                val completed = AppDownload(
                    packageName = packageName,
                    url = downloadUrl,
                    filePath = outputFile.absolutePath,
                    progress = 1f,
                    isComplete = true
                )
                // Export before notifying the install queue, which can delete its cache immediately.
                runCatching { exportDownloadedApk(outputFile, configuredPath, packageName) }
                synchronized(activeCalls) { checkCurrent(); activeDownloads[downloadKey] = completed }
                emit(completed)
                completedDownload = completed
            } catch (e: IOException) {
                checkCurrent()
                // Keep the .part file and its metadata — the next attempt resumes from there.
                ApkDownloadIdentity.saveResume(metaFile, downloadUrl, received)
                if (attempt >= MAX_RETRIES) throw e
                attempt++
                delay(RETRY_BACKOFF_MS * attempt)
            } finally {
                activeCalls.remove(downloadKey, call)
            }
        }

        checkCurrent()
        val completedIntent = Intent(DownloadService.ACTION_DOWNLOAD_COMPLETE).apply {
            putExtra(DownloadService.EXTRA_PACKAGE_NAME, packageName)
            putExtra(DownloadService.EXTRA_FILE_PATH, outputFile.absolutePath)
            putExtra("download_key", downloadKey)
        }
        context.sendBroadcast(completedIntent)
        } finally {
            synchronized(activeCalls) {
                if (activeGenerations[downloadKey] === generation) activeGenerations.remove(downloadKey)
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun buildCall(downloadUrl: String, resumeFrom: Long): Call {
        val request = if (resumeFrom > 0L) {
            Request.Builder().url(downloadUrl).header("Cache-Control", "no-cache").header("Range", "bytes=$resumeFrom-").build()
        } else {
            Request.Builder().url(downloadUrl).header("Cache-Control", "no-cache").build()
        }
        return okHttpClient.newCall(request)
    }

    private fun resolveDownloadDirectory(configuredPath: String): File {
        val candidates = mutableListOf<File>()

        if (configuredPath.isNotBlank()) {
            candidates.add(File(configuredPath))
        } else {
            if (canWriteSharedStorage()) {
                candidates.add(File(Environment.getExternalStorageDirectory(), "AppManager"))
            }
            candidates.add(File(context.getExternalFilesDir(null), "AppManager"))
        }
        candidates.add(File(context.cacheDir, "downloads"))

        for (candidate in candidates) {
            if (ensureUsableDirectory(candidate)) {
                return candidate
            }
        }

        return File(context.cacheDir, "downloads").apply { mkdirs() }
    }

    private fun exportDownloadedApk(sourceFile: File, configuredPath: String, packageName: String) {
        if (configuredPath.startsWith("content://")) {
            exportToTreeUri(sourceFile, configuredPath, "$packageName.apk")
            return
        }

        val exportDir = resolveDownloadDirectory(configuredPath)
        val target = File(exportDir, "$packageName.apk")
        sourceFile.copyTo(target, overwrite = true)
    }

    private fun exportToTreeUri(sourceFile: File, treeUriString: String, fileName: String) {
        val treeUri = Uri.parse(treeUriString)
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return
        if (!tree.canWrite()) return

        tree.findFile(fileName)?.delete()
        val target = tree.createFile("application/vnd.android.package-archive", fileName) ?: return

        context.contentResolver.openOutputStream(target.uri)?.use { output ->
            FileInputStream(sourceFile).use { input ->
                input.copyTo(output)
            }
        }
    }

    private fun canWriteSharedStorage(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
    }

    private fun ensureUsableDirectory(directory: File): Boolean {
        return try {
            if (!directory.exists() && !directory.mkdirs()) {
                return false
            }
            if (!directory.isDirectory) {
                return false
            }
            val probe = File(directory, ".probe")
            if (probe.exists()) {
                probe.delete()
            }
            probe.writeText("ok")
            probe.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        /** A transfer that has not received a byte for this long is considered dead. */
        const val STALL_TIMEOUT_MS = 45_000L
        const val WATCHDOG_POLL_MS = 5_000L
        const val MAX_RETRIES = 3
        const val RETRY_BACKOFF_MS = 1_000L

        /** Headroom kept free on the download volume so a full disk never truncates a file. */
        const val STORAGE_MARGIN_BYTES = 64L * 1024 * 1024
    }
}
