package com.app.manager.data.manager

import android.os.Build
import android.util.Log
import com.app.manager.domain.model.MicrogPackages
import com.app.manager.core.di.NetworkModule.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** One release asset: the APK file name and its direct download URL. */
data class ReleaseAsset(val name: String, val url: String, val sizeBytes: Long? = null) {
    val abi: String get() = when {
        name.endsWith("-arm64-v8a.apk") -> "arm64-v8a"
        name.endsWith("-armeabi-v7a.apk") -> "armeabi-v7a"
        else -> "universal"
    }
}

/** One GitHub release: tag, prerelease flag, publish time and its APK assets. */
data class GitHubRelease(
    val tag: String,
    val prerelease: Boolean,
    val publishedAtMs: Long,
    val assets: List<ReleaseAsset>
)

/**
 * Pure asset selection for a MicroG-RE-style release. Kept free of Android and network code so it
 * can be unit tested.
 *
 * MorpheApp/MicroG-RE publishes six variants per release (see the release notes):
 *  - `microg-<tag>.apk` — universal
 *  - `microg-<tag>-noicon.apk` — universal, launcher icon hidden
 *  - `microg-<tag>-icon-arm64-v8a.apk` / `microg-<tag>-icon-armeabi-v7a.apk` — single-ABI builds
 *  - `microg-<tag>-noicon-arm64-v8a.apk` / `microg-<tag>-noicon-armeabi-v7a.apk`
 *
 * Single-ABI builds carry only that ABI's native libraries and are less than half the size. The
 * arm64 build requires a 64-bit ARM userspace; the armeabi-v7a build is for 32-bit userspace
 * devices. When neither ABI matches the device's preferred ABI (e.g. x86_64 emulators), fall back
 * to the universal APK.
 */
object ReleaseAssetPicker {

    /**
     * @param releases releases sorted newest-first (GitHub API order).
     * @param wantPrerelease true → newest pre-release (thử nghiệm); false → newest stable ("Latest").
     * @param abiTag the device's preferred ABI ("arm64-v8a" / "armeabi-v7a") or null → universal.
     * @param noicon true → the icon-hidden variant of the chosen build.
     * @return the chosen asset URL and the release it came from, or null when nothing matches.
     */
    fun pick(
        releases: List<GitHubRelease>,
        wantPrerelease: Boolean,
        abiTag: String?,
        noicon: Boolean,
        releasePackage: String? = null
    ): Pair<GitHubRelease, ReleaseAsset>? {
        return pickForDevice(releases, wantPrerelease, listOfNotNull(abiTag), noicon, releasePackage)
    }

    /** Match only exact asset names, preserving the requested icon setting and ABI compatibility. */
    fun pickForDevice(
        releases: List<GitHubRelease>,
        wantPrerelease: Boolean,
        supportedAbis: List<String>,
        noicon: Boolean,
        releasePackage: String? = null
    ): Pair<GitHubRelease, ReleaseAsset>? {
        val release = releases.firstOrNull {
            it.prerelease == wantPrerelease && it.assets.isNotEmpty() &&
                (releasePackage == null || MicrogPackages.forRelease(it.tag) == releasePackage)
        } ?: return null
        val asset = pickAsset(release, supportedAbis, noicon) ?: return null
        return release to asset
    }

    fun pickAsset(release: GitHubRelease, supportedAbis: List<String>, noicon: Boolean): ReleaseAsset? {
        val prefix = "microg-${release.tag}"
        val marker = if (noicon) "-noicon" else "-icon"
        val universal = if (noicon) "$prefix-noicon.apk" else "$prefix.apk"
        val armAbis = setOf("arm64-v8a", "armeabi-v7a")
        // A primary x86/x86_64 ABI should use the universal build, not ARM translation.
        val names = if (supportedAbis.firstOrNull()?.let { it in armAbis } == true) {
            supportedAbis.filter { it in armAbis }.distinct().map { "$prefix$marker-$it.apk" } + universal
        } else listOf(universal)
        return names.firstNotNullOfOrNull { name -> release.assets.firstOrNull { it.name == name } }
    }

    /** Only for the three pinned releases whose six asset names were verified upstream. */
    fun knownFallback(tag: String, universalUrl: String, supportedAbis: List<String>, noicon: Boolean): ReleaseAsset? {
        val sizes = when (tag) {
            "8.0.1" -> listOf(47358705L, 45126401L, 117881389L)
            "8.0.2-dev.11" -> listOf(47477489L, 45245185L, 118000173L)
            "7.6.2" -> listOf(46270451L, 44062721L, 113704551L)
            else -> return null
        }
        val base = universalUrl.substringBeforeLast('/')
        val prefix = "microg-$tag"
        val assets = listOf(
            "$prefix-icon-arm64-v8a.apk" to sizes[0], "$prefix-noicon-arm64-v8a.apk" to sizes[0],
            "$prefix-icon-armeabi-v7a.apk" to sizes[1], "$prefix-noicon-armeabi-v7a.apk" to sizes[1],
            "$prefix.apk" to sizes[2], "$prefix-noicon.apk" to sizes[2]
        ).map { (name, size) -> ReleaseAsset(name, "$base/$name", size) }
        return pickAsset(GitHubRelease(tag, false, 0L, assets), supportedAbis, noicon)
    }

}

/**
 * Resolves a "Latest"/"Pre-release" build of a GitHub repository into a concrete APK download.
 *
 * Used for catalog entries marked `"source": "github-releases"` (currently the Morphe MicroG RE
 * builds) so the manager always offers the newest stable or pre-release build instead of a
 * version pinned in apps-v2.json. Results are cached per repo for [CACHE_TTL_MS]; a failed fetch
 * serves the stale cache, and the caller falls back to the catalog's static values on null — so
 * an offline launch still shows the last known release.
 */
@Singleton
class GitHubReleaseResolver @Inject constructor(
    @ApiClient private val okHttpClient: OkHttpClient,
    private val json: Json
) {

    data class ResolvedRelease(
        val versionName: String,
        val downloadUrl: String,
        val updatedAtMs: Long,
        val asset: ReleaseAsset
    )

    private val cache = ConcurrentHashMap<String, Pair<Long, List<GitHubRelease>>>()

    suspend fun resolve(repo: String, wantPrerelease: Boolean, noicon: Boolean = false, releasePackage: String? = null): ResolvedRelease? {
        val releases = fetchReleases(repo) ?: return null
        val (release, asset) = ReleaseAssetPicker.pickForDevice(releases, wantPrerelease, Build.SUPPORTED_ABIS.toList(), noicon, releasePackage) ?: return null
        return ResolvedRelease(
            versionName = release.tag,
            downloadUrl = asset.url,
            updatedAtMs = release.publishedAtMs,
            asset = asset
        )
    }

    /** Releases newest-first; serves a ≤[CACHE_TTL_MS]-old cache, or the stale one on failure. */
    private suspend fun fetchReleases(repo: String): List<GitHubRelease>? {
        cache[repo]?.let { (fetchedAt, releases) ->
            if (System.currentTimeMillis() - fetchedAt < CACHE_TTL_MS) return releases
        }

        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("https://api.github.com/repos/$repo/releases?per_page=20")
                    .header("Accept", "application/vnd.github+json")
                    .build()
                val response = okHttpClient.newCall(request).execute()
                response.use {
                    if (!it.isSuccessful) throw IllegalStateException("GitHub API returned ${it.code}")
                    val body = it.body?.string() ?: throw IllegalStateException("Empty GitHub API body")
                    parseReleases(json.parseToJsonElement(body).jsonArray)
                }
            }.getOrElse { error ->
                Log.w(TAG, "Failed to fetch releases for $repo", error)
                cache[repo]?.second
            }?.let { releases ->
                cache[repo] = System.currentTimeMillis() to releases
                releases
            }
        }
    }

    internal fun parseReleases(array: JsonArray): List<GitHubRelease> {
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val draft = (obj["draft"] as? JsonPrimitive)?.booleanOrNull ?: false
            if (draft) return@mapNotNull null
            val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val prerelease = (obj["prerelease"] as? JsonPrimitive)?.booleanOrNull ?: false
            val publishedAt = parseIsoTimestamp((obj["published_at"] as? JsonPrimitive)?.contentOrNull)
            val assets = (obj["assets"] as? JsonArray)?.mapNotNull { assetElement ->
                val asset = assetElement as? JsonObject ?: return@mapNotNull null
                val name = (asset["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val url = (asset["browser_download_url"] as? JsonPrimitive)?.contentOrNull
                    ?: return@mapNotNull null
                ReleaseAsset(name, url, (asset["size"] as? JsonPrimitive)?.longOrNull)
            }.orEmpty()
            GitHubRelease(tag, prerelease, publishedAt, assets)
        }
    }

    private fun parseIsoTimestamp(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        return runCatching {
            val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            format.timeZone = java.util.TimeZone.getTimeZone("UTC")
            format.parse(value)?.time ?: 0L
        }.getOrDefault(0L)
    }

    private companion object {
        const val TAG = "GitHubReleases"

        /** GitHub's unauthenticated API allows 60 requests/hour per IP — cache well above that. */
        const val CACHE_TTL_MS = 15 * 60 * 1000L
    }
}
