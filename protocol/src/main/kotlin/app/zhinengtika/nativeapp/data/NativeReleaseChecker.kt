package app.zhinengtika.nativeapp.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface NativeReleaseCheck {
    data class UpdateAvailable(val currentVersion: String, val latestVersion: String, val releaseUrl: String) : NativeReleaseCheck
    data class UpToDate(val currentVersion: String) : NativeReleaseCheck
}

/** Manual, credential-free check. Never uses /latest, which is reserved for the old Qt client. */
class NativeReleaseChecker(
    private val client: OkHttpClient = DEFAULT_CLIENT,
    private val releasesUrl: String = RELEASES_API,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun check(currentVersion: String): NativeReleaseCheck {
        val installed = Version.parse(currentVersion) ?: throw IOException("当前应用版本号格式无法识别")
        val started = System.nanoTime()
        var latest: Release? = null
        for (page in 1..MAX_PAGES) {
            currentCoroutineContext().ensureActive()
            if (System.nanoTime() - started > TimeUnit.SECONDS.toNanos(45)) throw IOException("检查超时，请稍后重试")
            val url = releasesUrl.toHttpUrl().newBuilder()
                .setQueryParameter("per_page", PAGE_SIZE.toString())
                .setQueryParameter("page", page.toString()).build()
            val request = Request.Builder().url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "ZhiNengTiKa-Native-Android")
                .get().build()
            val records = fetchReleases(request)
            currentCoroutineContext().ensureActive()
            for (record in records) {
                if (record.draft || record.prerelease) continue
                val version = Version.parseTag(record.tag) ?: continue
                if (latest == null || version > latest.version) latest = Release(record.tag, version)
            }
            if (records.size < PAGE_SIZE) {
                val release = latest ?: throw IOException("没有找到原生版稳定发布，请手动查看发布页")
                return if (release.version > installed) {
                    NativeReleaseCheck.UpdateAvailable(currentVersion, release.version.toString(), "$RELEASES_PAGE/tag/${release.tag}")
                } else {
                    NativeReleaseCheck.UpToDate(currentVersion)
                }
            }
        }
        throw IOException("发布记录过多，无法完整检查；请手动查看发布页")
    }

    private suspend fun fetchReleases(request: Request): List<GithubRelease> = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val records = response.use {
                        continuation.context.ensureActive()
                        if (response.code == 403 || response.code == 429) {
                            throw IOException("GitHub 限流或拒绝访问，请稍后重试或手动打开发布页")
                        }
                        if (!response.isSuccessful) throw IOException("GitHub 返回 HTTP ${response.code}")
                        val body = response.body ?: throw IOException("GitHub 返回了空响应")
                        val bytes = body.byteStream().use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                continuation.context.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (output.size() + count > MAX_RESPONSE_BYTES) throw IOException("发布信息响应过大")
                                output.write(buffer, 0, count)
                            }
                            output.toByteArray()
                        }
                        continuation.context.ensureActive()
                        val text = bytes.toString(Charsets.UTF_8)
                        TemplateTransfer.checkJsonNesting(text)
                        json.decodeFromString<List<GithubRelease>>(text)
                    }
                    continuation.resume(records)
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
        })
    }

    @Serializable
    private data class GithubRelease(
        @SerialName("tag_name") val tag: String,
        val draft: Boolean,
        val prerelease: Boolean,
    )

    private data class Release(val tag: String, val version: Version)
    private data class Version(val major: Long, val minor: Long, val patch: Long) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
        override fun toString(): String = "$major.$minor.$patch"

        companion object {
            private val appVersion = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+].*)?$")
            private val releaseTag = Regex("^native-v(\\d+)\\.(\\d+)\\.(\\d+)$")
            fun parse(value: String): Version? = appVersion.matchEntire(value)?.toVersion()
            fun parseTag(value: String): Version? = releaseTag.matchEntire(value)?.toVersion()
            private fun MatchResult.toVersion(): Version? = runCatching {
                Version(groupValues[1].toLong(), groupValues[2].toLong(), groupValues[3].toLong())
            }.getOrNull()
        }
    }

    companion object {
        const val RELEASES_PAGE = "https://github.com/2034974607/ZhiNengTiKa/releases"
        const val RELEASES_API = "https://api.github.com/repos/2034974607/ZhiNengTiKa/releases"
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 10
        private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
        private val DEFAULT_CLIENT = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).build()
    }
}
