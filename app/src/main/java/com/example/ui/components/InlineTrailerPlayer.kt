package com.example.ui.components

import android.content.Context
import android.media.MediaCodecList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.MainThread
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val YT_TAG = "InAppYouTubeExtractor"
private const val EXTRACTOR_TIMEOUT_MS = 30_000L
private const val URL_CACHE_TTL_MS = 5 * 60_000L
private const val WATCH_CONFIG_TTL_MS = 6 * 60 * 60_000L
private const val WATCH_CONFIG_RETRY_MS = 60_000L
private const val FALLBACK_INNERTUBE_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"

internal const val YOUTUBE_TRAILER_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

data class TrailerPlaybackSource(
    val videoUrl: String,
    val audioUrl: String? = null,
    val fallbackVideoUrl: String? = null,
    val maxVideoHeight: Int = 0
)

private data class YoutubeGuestSession(
    val apiKey: String,
    val visitorData: String
)

private fun parseYoutubeGuestSession(payload: String): YoutubeGuestSession? = try {
    val json = payload.trimStart().removePrefix(")]}'").trimStart()
    val root = JSONArray(json)
    val envelope = root.optJSONArray(0)
    val config = envelope?.optJSONArray(2)
    val devices = config?.optJSONArray(0)
    val device = devices?.optJSONArray(0)
    val apiKey = config?.optString(1)?.takeIf { it.isNotBlank() && it != "null" }
    val visitor = device?.optString(13)?.takeIf { it.isNotBlank() && it != "null" }
    if (apiKey != null && visitor != null) YoutubeGuestSession(apiKey, visitor) else null
} catch (_: Exception) {
    null
}

private data class YouTubeClient(
    val key: String,
    val id: String,
    val version: String,
    val userAgent: String,
    val context: Map<String, Any>,
    val priority: Int
)

private data class WatchConfig(
    val apiKey: String?,
    val visitorData: String?
)

private data class StreamCandidate(
    val client: String,
    val priority: Int,
    val url: String,
    val score: Double,
    val hasN: Boolean,
    val itag: String,
    val height: Int,
    val fps: Int,
    val ext: String,
    val mimeType: String = ""
)

private data class ManifestBestVariant(
    val url: String,
    val width: Int,
    val height: Int,
    val bandwidth: Long
)

private data class ManifestCandidate(
    val client: String,
    val priority: Int,
    val manifestUrl: String,
    val selectedVariantUrl: String,
    val height: Int,
    val bandwidth: Long
)

private data class RequestResponse(
    val ok: Boolean,
    val status: Int,
    val statusText: String,
    val url: String,
    val body: String
)

private fun youTubeVideoDecoderMime(mimeType: String): String? {
    val codecs = mimeType.substringAfter("codecs=", "").trim().trim('"').lowercase()
    return when {
        codecs.startsWith("avc1") || codecs.startsWith("avc3") -> "video/avc"
        codecs.startsWith("av01") -> "video/av01"
        codecs.startsWith("vp09") || codecs.startsWith("vp9") -> "video/x-vnd.on2.vp9"
        codecs.startsWith("hev1") || codecs.startsWith("hvc1") -> "video/hevc"
        else -> null
    }
}

private object DeviceVideoDecoders {
    private val answers = ConcurrentHashMap<String, Boolean>()

    fun canDecode(decoderMime: String): Boolean = answers.getOrPut(decoderMime) {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(decoderMime, ignoreCase = true) }
            }
        }.getOrDefault(true)
    }
}

private fun trailerVideoProbeOrder(
    candidates: List<StreamCandidate>,
    minimumHeight: Int,
    canDecode: (String) -> Boolean = { true }
): List<StreamCandidate> {
    val sorted = candidates.filter { it.height in maxOf(720, minimumHeight)..1080 && it.ext == "mp4" }
        .filter { candidate -> youTubeVideoDecoderMime(candidate.mimeType)?.let(canDecode) ?: true }
        .distinctBy { it.url }
        .sortedWith(
            compareByDescending<StreamCandidate> { it.height }
                .thenBy { it.hasN }
                .thenBy { if (it.mimeType.contains("avc1")) 0 else 1 }
                .thenByDescending { it.fps }
                .thenByDescending { it.score }
                .thenBy { it.priority }
        )
    return sorted.distinctBy { it.client to it.height }
}

private val DEFAULT_YT_HEADERS = mapOf(
    "accept-language" to "en-US,en;q=0.9",
    "user-agent" to YOUTUBE_TRAILER_USER_AGENT
)

private val YT_CLIENTS = listOf(
    YouTubeClient(
        key = "visionos",
        id = "101",
        version = "1.02",
        userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/26.0 Safari/605.1.15",
        context = mapOf(
            "clientName" to "VISIONOS",
            "clientVersion" to "1.02",
            "deviceMake" to "Apple",
            "deviceModel" to "RealityDevice17,1",
            "osName" to "visionOS",
            "osVersion" to "26.5.23O471",
            "platform" to "MOBILE",
            "hl" to "en",
            "gl" to "US"
        ),
        priority = 0
    ),
    YouTubeClient(
        key = "android_vr",
        id = "28",
        version = "1.56.21",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.56.21 " +
            "(Linux; U; Android 12; en_US; Quest 3; Build/SQ3A.220605.009.A1) gzip",
        context = mapOf(
            "clientName" to "ANDROID_VR",
            "clientVersion" to "1.56.21",
            "deviceMake" to "Oculus",
            "deviceModel" to "Quest 3",
            "osName" to "Android",
            "osVersion" to "12",
            "platform" to "MOBILE",
            "androidSdkVersion" to 32,
            "hl" to "en",
            "gl" to "US"
        ),
        priority = 0
    ),
    YouTubeClient(
        key = "android",
        id = "3",
        version = "20.10.35",
        userAgent = "com.google.android.youtube/20.10.35 (Linux; U; Android 14; en_US) gzip",
        context = mapOf(
            "clientName" to "ANDROID",
            "clientVersion" to "20.10.35",
            "osName" to "Android",
            "osVersion" to "14",
            "platform" to "MOBILE",
            "androidSdkVersion" to 34,
            "hl" to "en",
            "gl" to "US"
        ),
        priority = 1
    ),
    YouTubeClient(
        key = "ios",
        id = "5",
        version = "20.10.1",
        userAgent = "com.google.ios.youtube/20.10.1 (iPhone16,2; U; CPU iOS 17_4 like Mac OS X)",
        context = mapOf(
            "clientName" to "IOS",
            "clientVersion" to "20.10.1",
            "deviceModel" to "iPhone16,2",
            "osName" to "iPhone",
            "osVersion" to "17.4.0.21E219",
            "platform" to "MOBILE",
            "hl" to "en",
            "gl" to "US"
        ),
        priority = 2
    )
)

private object YouTubeExtractorRegexes {
    val VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
    val API_KEY_REGEX = Regex("\"INNERTUBE_API_KEY\":\"([^\"]+)\"")
    val VISITOR_DATA_REGEX = Regex("\"VISITOR_DATA\":\"([^\"]+)\"")
    val QUALITY_LABEL_REGEX = Regex("(\\d{2,4})p")
}

@UnstableApi
class YoutubeChunkedDataSourceFactory(
    private val chunkSizeBytes: Long = CHUNK_SIZE,
    private val timeoutMs: Int = 15_000
) : DataSource.Factory {

    companion object {
        private const val TAG = "YTChunkedDS"
        private const val CHUNK_SIZE = 10L * 1024 * 1024
    }

    override fun createDataSource(): DataSource {
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(YOUTUBE_TRAILER_USER_AGENT)
            .setConnectTimeoutMs(timeoutMs)
            .setReadTimeoutMs(timeoutMs)
            .setAllowCrossProtocolRedirects(true)
            .createDataSource()
        return YoutubeChunkedDataSource(upstream, chunkSizeBytes)
    }

    private class YoutubeChunkedDataSource(
        private val upstream: DataSource,
        private val chunkSize: Long
    ) : DataSource {

        private var currentUri: Uri? = null
        private var isYouTubeStream = false
        private var totalContentLength = C.LENGTH_UNSET.toLong()
        private var currentChunkStart = 0L
        private var currentChunkEnd = 0L
        private var bytesReadInChunk = 0L
        private var originalDataSpec: DataSpec? = null

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            val host = uri.host.orEmpty()
            isYouTubeStream = host.contains("googlevideo.com")

            if (!isYouTubeStream) {
                return upstream.open(dataSpec)
            }

            originalDataSpec = dataSpec
            currentChunkStart = dataSpec.position
            totalContentLength = dataSpec.length

            return openNextChunk()
        }

        private fun openNextChunk(): Long {
            val spec = originalDataSpec ?: throw IllegalStateException("No DataSpec")
            val end = if (totalContentLength != C.LENGTH_UNSET.toLong()) {
                minOf(currentChunkStart + chunkSize - 1, currentChunkStart + totalContentLength - 1)
            } else {
                currentChunkStart + chunkSize - 1
            }
            currentChunkEnd = end

            val rangedUri = spec.uri.buildUpon()
                .appendQueryParameter("range", "$currentChunkStart-$currentChunkEnd")
                .build()

            val chunkedSpec = spec.buildUpon()
                .setUri(rangedUri)
                .setPosition(0)
                .setLength(C.LENGTH_UNSET.toLong())
                .build()

            bytesReadInChunk = 0
            upstream.open(chunkedSpec)
            return if (totalContentLength != C.LENGTH_UNSET.toLong()) totalContentLength else C.LENGTH_UNSET.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!isYouTubeStream) {
                return upstream.read(buffer, offset, length)
            }

            val bytesRead = upstream.read(buffer, offset, length)
            if (bytesRead == C.RESULT_END_OF_INPUT) {
                val chunkBytesReceived = bytesReadInChunk
                upstream.close()

                if (chunkBytesReceived < (currentChunkEnd - currentChunkStart + 1)) {
                    return C.RESULT_END_OF_INPUT
                }

                currentChunkStart += chunkBytesReceived
                if (totalContentLength != C.LENGTH_UNSET.toLong()) {
                    totalContentLength -= chunkBytesReceived
                    if (totalContentLength <= 0) {
                        return C.RESULT_END_OF_INPUT
                    }
                }

                return try {
                    openNextChunk()
                    upstream.read(buffer, offset, length).also { firstRead ->
                        if (firstRead > 0) bytesReadInChunk += firstRead
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Failed to open next chunk at $currentChunkStart: ${e.message}")
                    C.RESULT_END_OF_INPUT
                }
            }

            bytesReadInChunk += bytesRead
            return bytesRead
        }

        override fun getUri(): Uri? = upstream.uri ?: currentUri

        override fun close() {
            upstream.close()
            currentUri = null
            originalDataSpec = null
        }
    }
}

object InAppYouTubeExtractor {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val urlCache = ConcurrentHashMap<String, Pair<TrailerPlaybackSource, Long>>()
    private val watchConfigMutex = Mutex()
    private var cachedWatchConfig: WatchConfig? = null
    private var watchConfigFetchedAt: Long = 0L

    suspend fun extractPlaybackSource(youtubeKeyOrUrl: String): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        if (youtubeKeyOrUrl.isBlank()) return@withContext null
        val videoId = extractVideoId(youtubeKeyOrUrl) ?: return@withContext null

        val cached = urlCache[videoId]
        if (cached != null && System.currentTimeMillis() - cached.second < URL_CACHE_TTL_MS) {
            return@withContext cached.first
        }

        val source = try {
            withTimeout(EXTRACTOR_TIMEOUT_MS) {
                extractPlaybackSourceInternal(videoId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(YT_TAG, "[$videoId] extraction failed: ${e.message}")
            null
        }

        if (source != null) {
            urlCache[videoId] = source to System.currentTimeMillis()
        } else {
            Log.w(YT_TAG, "[$videoId] no playable source found")
        }
        source
    }

    fun evictCache(videoId: String) {
        urlCache.remove(videoId)
    }

    private suspend fun extractPlaybackSourceInternal(
        videoId: String,
        allowKeyRefresh: Boolean = true
    ): TrailerPlaybackSource? {
        val watchConfig = getWatchConfig()
        val apiKey = watchConfig.apiKey ?: FALLBACK_INNERTUBE_KEY

        val progressive = mutableListOf<StreamCandidate>()
        val adaptiveVideo = mutableListOf<StreamCandidate>()
        val adaptiveAudio = mutableListOf<StreamCandidate>()
        val manifestUrls = mutableListOf<Triple<String, Int, String>>()

        var keyRejected = false
        coroutineScope {
            val clientJobs = YT_CLIENTS.map { client ->
                async(Dispatchers.IO) {
                    try {
                        val playerResponse = fetchPlayerResponse(
                            apiKey = apiKey,
                            videoId = videoId,
                            client = client,
                            visitorData = watchConfig.visitorData
                        )
                        client to playerResponse
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty()
                        if (msg.contains("401") || msg.contains("403")) keyRejected = true
                        null
                    }
                }
            }

            clientJobs.awaitAll().filterNotNull().forEach { (client, playerResponse) ->
                val streamingData = playerResponse.optJSONObject("streamingData") ?: return@forEach
                val hlsManifestUrl = streamingData.optString("hlsManifestUrl", "")
                if (hlsManifestUrl.isNotBlank()) {
                    synchronized(manifestUrls) {
                        manifestUrls += Triple(client.key, client.priority, hlsManifestUrl)
                    }
                }

                val formats = streamingData.optJSONArray("formats")
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val format = formats.optJSONObject(i) ?: continue
                        val url = format.optString("url", "").takeIf { it.isNotBlank() } ?: continue
                        val mimeType = format.optString("mimeType", "")
                        if (!mimeType.contains("video/") && mimeType.isNotBlank()) continue
                        val height = (format.optInt("height", 0).takeIf { it > 0 }
                            ?: parseQualityLabel(format.optString("qualityLabel", ""))
                            ?: 0)
                        val fps = format.optInt("fps", 0)
                        val bitrate = format.optDouble("bitrate", format.optDouble("averageBitrate", 0.0))
                        synchronized(progressive) {
                            progressive += StreamCandidate(
                                client = client.key,
                                priority = client.priority,
                                url = url,
                                score = videoScore(height, fps, bitrate),
                                hasN = hasNParam(url),
                                itag = format.optString("itag", ""),
                                height = height,
                                fps = fps,
                                ext = if (mimeType.contains("webm")) "webm" else "mp4",
                                mimeType = mimeType
                            )
                        }
                    }
                }

                val adaptiveFormats = streamingData.optJSONArray("adaptiveFormats")
                if (adaptiveFormats != null) {
                    for (i in 0 until adaptiveFormats.length()) {
                        val format = adaptiveFormats.optJSONObject(i) ?: continue
                        val url = format.optString("url", "").takeIf { it.isNotBlank() } ?: continue
                        val mimeType = format.optString("mimeType", "")
                        if (mimeType.contains("video/")) {
                            val height = (format.optInt("height", 0).takeIf { it > 0 }
                                ?: parseQualityLabel(format.optString("qualityLabel", ""))
                                ?: 0)
                            val fps = format.optInt("fps", 0)
                            val bitrate = format.optDouble("bitrate", format.optDouble("averageBitrate", 0.0))
                            synchronized(adaptiveVideo) {
                                adaptiveVideo += StreamCandidate(
                                    client = client.key,
                                    priority = client.priority,
                                    url = url,
                                    score = videoScore(height, fps, bitrate),
                                    hasN = hasNParam(url),
                                    itag = format.optString("itag", ""),
                                    height = height,
                                    fps = fps,
                                    ext = if (mimeType.contains("webm")) "webm" else "mp4",
                                    mimeType = mimeType
                                )
                            }
                        } else if (mimeType.contains("audio/")) {
                            val bitrate = format.optDouble("bitrate", format.optDouble("averageBitrate", 0.0))
                            val asr = format.optDouble("audioSampleRate", 0.0)
                            synchronized(adaptiveAudio) {
                                adaptiveAudio += StreamCandidate(
                                    client = client.key,
                                    priority = client.priority,
                                    url = url,
                                    score = audioScore(bitrate, asr),
                                    hasN = hasNParam(url),
                                    itag = format.optString("itag", ""),
                                    height = 0,
                                    fps = 0,
                                    ext = if (mimeType.contains("webm")) "webm" else "m4a"
                                )
                            }
                        }
                    }
                }
            }
        }

        val noStreams = manifestUrls.isEmpty() && progressive.isEmpty() && adaptiveVideo.isEmpty()
        if (noStreams && keyRejected && allowKeyRefresh) {
            refreshWatchConfigFromPage(videoId)
            return extractPlaybackSourceInternal(videoId, allowKeyRefresh = false)
        }

        if (manifestUrls.isEmpty() && progressive.isEmpty() && adaptiveVideo.isEmpty() && adaptiveAudio.isEmpty()) {
            return null
        }

        var bestManifest: ManifestCandidate? = null
        if (manifestUrls.isNotEmpty()) {
            coroutineScope {
                val manifestJobs = manifestUrls.map { (clientKey, priority, manifestUrl) ->
                    async(Dispatchers.IO) {
                        try {
                            val variant = parseHlsManifest(manifestUrl) ?: return@async null
                            ManifestCandidate(
                                client = clientKey,
                                priority = priority,
                                manifestUrl = manifestUrl,
                                selectedVariantUrl = variant.url,
                                height = variant.height,
                                bandwidth = variant.bandwidth
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                manifestJobs.awaitAll().filterNotNull().forEach { candidate ->
                    if (bestManifest == null || candidate.height > bestManifest!!.height ||
                        (candidate.height == bestManifest!!.height && candidate.bandwidth > bestManifest!!.bandwidth)
                    ) {
                        bestManifest = candidate
                    }
                }
            }
        }

        val bestProgressive = sortCandidates(progressive.filter { it.height <= 1080 }).firstOrNull()
            ?: sortCandidates(progressive).lastOrNull()

        val manifest = bestManifest
        if (manifest != null && manifest.height >= 1080) {
            return TrailerPlaybackSource(
                videoUrl = manifest.manifestUrl,
                fallbackVideoUrl = bestProgressive?.url,
                maxVideoHeight = manifest.height
            )
        }
        if (bestProgressive != null && bestProgressive.height >= 1080) {
            return TrailerPlaybackSource(
                videoUrl = bestProgressive.url,
                fallbackVideoUrl = manifest?.manifestUrl,
                maxVideoHeight = bestProgressive.height
            )
        }

        val fallback = if (manifest != null && manifest.height >= (bestProgressive?.height ?: 0)) {
            TrailerPlaybackSource(
                videoUrl = manifest.manifestUrl,
                fallbackVideoUrl = bestProgressive?.url,
                maxVideoHeight = manifest.height
            )
        } else {
            bestProgressive?.let { TrailerPlaybackSource(it.url, maxVideoHeight = it.height) }
        }

        val decodable = { candidate: StreamCandidate ->
            youTubeVideoDecoderMime(candidate.mimeType)?.let(DeviceVideoDecoders::canDecode) ?: true
        }
        val hdVideos = trailerVideoProbeOrder(
            adaptiveVideo,
            (fallback?.maxVideoHeight ?: 0) + 1,
            DeviceVideoDecoders::canDecode
        )
        val videosToProbe = if (fallback == null) {
            hdVideos + sortCandidates(adaptiveVideo.filter { it.height in 1..719 && it.ext == "mp4" && decodable(it) })
                .distinctBy { it.client }
                .take(2)
        } else {
            hdVideos
        }

        val probeDeadline = SystemClock.elapsedRealtime() + 3500L
        val probeResults = mutableMapOf<String, Boolean>()
        fun playable(url: String): Boolean = probeResults.getOrPut(url) {
            val remaining = probeDeadline - SystemClock.elapsedRealtime()
            remaining > 0 && isPlayableMediaUrl(url, remaining.coerceAtMost(1200L).toInt())
        }

        for (video in videosToProbe.take(8)) {
            if (SystemClock.elapsedRealtime() >= probeDeadline) break
            val audio = sortCandidates(adaptiveAudio.filter { it.client == video.client && it.ext == "m4a" })
                .firstOrNull() ?: continue
            if (playable(video.url) && playable(audio.url)) {
                return TrailerPlaybackSource(
                    videoUrl = video.url,
                    audioUrl = audio.url,
                    fallbackVideoUrl = fallback?.videoUrl,
                    maxVideoHeight = video.height
                )
            }
        }
        return fallback
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun isPlayableMediaUrl(url: String, timeoutMs: Int): Boolean = try {
        val source = YoutubeChunkedDataSourceFactory(timeoutMs = timeoutMs.coerceAtLeast(1)).createDataSource()
        try {
            source.open(DataSpec(Uri.parse(url)))
            source.read(ByteArray(1), 0, 1) == 1
        } finally {
            source.close()
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        false
    }

    private suspend fun getWatchConfig(): WatchConfig {
        return watchConfigMutex.withLock {
            val now = System.currentTimeMillis()
            val cached = cachedWatchConfig
            val ttl = if (cached?.visitorData != null) WATCH_CONFIG_TTL_MS else WATCH_CONFIG_RETRY_MS
            if (cached != null && now - watchConfigFetchedAt < ttl) {
                return@withLock cached
            }
            val session = try {
                val response = performRequest(
                    url = "https://www.youtube.com/sw.js_data?hl=en",
                    method = "GET",
                    headers = DEFAULT_YT_HEADERS + ("referer" to "https://www.youtube.com/sw.js"),
                    timeoutMs = 2000L
                )
                if (response.ok) parseYoutubeGuestSession(response.body) else null
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            val config = WatchConfig(
                apiKey = session?.apiKey ?: FALLBACK_INNERTUBE_KEY,
                visitorData = session?.visitorData
            )
            cachedWatchConfig = config
            watchConfigFetchedAt = now
            config
        }
    }

    private suspend fun refreshWatchConfigFromPage(videoId: String) {
        watchConfigMutex.withLock {
            val watchResponse = performRequest(
                url = "https://www.youtube.com/watch?v=$videoId&hl=en",
                method = "GET",
                headers = DEFAULT_YT_HEADERS
            )
            if (watchResponse.ok) {
                val apiKey = YouTubeExtractorRegexes.API_KEY_REGEX.find(watchResponse.body)?.groupValues?.getOrNull(1)
                val visitorData = YouTubeExtractorRegexes.VISITOR_DATA_REGEX.find(watchResponse.body)?.groupValues?.getOrNull(1)
                if (apiKey != null) {
                    cachedWatchConfig = WatchConfig(apiKey = apiKey, visitorData = visitorData)
                    watchConfigFetchedAt = System.currentTimeMillis()
                }
            }
        }
    }

    private fun extractVideoId(input: String): String? {
        val trimmed = input.trim()
        if (YouTubeExtractorRegexes.VIDEO_ID_REGEX.matches(trimmed)) return trimmed

        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }

        return try {
            val uri = Uri.parse(normalized)
            val host = uri.host?.lowercase().orEmpty()
            if (host.endsWith("youtu.be")) {
                val id = uri.pathSegments.firstOrNull()
                if (!id.isNullOrBlank() && YouTubeExtractorRegexes.VIDEO_ID_REGEX.matches(id)) {
                    return id
                }
            }
            val queryId = uri.getQueryParameter("v")
            if (!queryId.isNullOrBlank() && YouTubeExtractorRegexes.VIDEO_ID_REGEX.matches(queryId)) {
                return queryId
            }

            val segments = uri.pathSegments
            if (segments.size >= 2) {
                val first = segments[0]
                val second = segments[1]
                if ((first == "embed" || first == "shorts" || first == "live") &&
                    YouTubeExtractorRegexes.VIDEO_ID_REGEX.matches(second)
                ) {
                    return second
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun mapToJsonValue(value: Any?): Any = when (value) {
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (k, v) ->
                if (k != null) put(k.toString(), mapToJsonValue(v))
            }
        }
        is Iterable<*> -> JSONArray().apply {
            value.forEach { put(mapToJsonValue(it)) }
        }
        null -> JSONObject.NULL
        else -> value
    }

    private fun fetchPlayerResponse(
        apiKey: String,
        videoId: String,
        client: YouTubeClient,
        visitorData: String?
    ): JSONObject {
        val endpoint = "https://www.youtube.com/youtubei/v1/player?key=${Uri.encode(apiKey)}"
        val headers = buildMap {
            putAll(DEFAULT_YT_HEADERS)
            put("content-type", "application/json")
            put("origin", "https://www.youtube.com")
            put("x-youtube-client-name", client.id)
            put("x-youtube-client-version", client.version)
            put("user-agent", client.userAgent)
            if (!visitorData.isNullOrBlank()) put("x-goog-visitor-id", visitorData)
        }
        val clientJson = JSONObject().apply {
            client.context.forEach { (k, v) -> put(k, mapToJsonValue(v)) }
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
            put("userAgent", client.userAgent)
        }
        val payloadJson = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", JSONObject().apply { put("client", clientJson) })
            put("playbackContext", JSONObject().apply {
                put("contentPlaybackContext", JSONObject().apply {
                    put("html5Preference", "HTML5_PREF_WANTS")
                })
            })
        }
        val response = performRequest(
            url = endpoint,
            method = "POST",
            headers = headers,
            body = payloadJson.toString()
        )
        if (!response.ok) {
            throw IllegalStateException("player API ${client.key} failed (${response.status})")
        }
        return JSONObject(response.body)
    }

    private fun parseHlsManifest(manifestUrl: String): ManifestBestVariant? {
        val response = performRequest(url = manifestUrl, method = "GET", headers = DEFAULT_YT_HEADERS)
        if (!response.ok) throw IllegalStateException("Failed to fetch HLS manifest (${response.status})")

        val lines = response.body.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        var bestVariant: ManifestBestVariant? = null

        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
            val attrs = parseHlsAttributeList(line)
            val nextLine = lines.getOrNull(i + 1) ?: continue
            if (nextLine.startsWith("#")) continue
            val (width, height) = parseResolution(attrs["RESOLUTION"].orEmpty())
            if (height > 1080 || width > 1920) continue
            val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
            val candidate = ManifestBestVariant(
                url = absolutizeUrl(manifestUrl, nextLine),
                width = width,
                height = height,
                bandwidth = bandwidth
            )
            if (bestVariant == null || candidate.height > bestVariant.height ||
                (candidate.height == bestVariant.height && candidate.bandwidth > bestVariant.bandwidth) ||
                (candidate.height == bestVariant.height && candidate.bandwidth == bestVariant.bandwidth && candidate.width > bestVariant.width)
            ) {
                bestVariant = candidate
            }
        }
        return bestVariant
    }

    private fun parseHlsAttributeList(line: String): Map<String, String> {
        val index = line.indexOf(':')
        if (index == -1) return emptyMap()
        val raw = line.substring(index + 1)
        val out = LinkedHashMap<String, String>()
        val key = StringBuilder()
        val value = StringBuilder()
        var inKey = true
        var inQuote = false
        for (ch in raw) {
            if (inKey) {
                if (ch == '=') inKey = false else key.append(ch)
                continue
            }
            if (ch == '"') {
                inQuote = !inQuote
                continue
            }
            if (ch == ',' && !inQuote) {
                val k = key.toString().trim()
                if (k.isNotEmpty()) out[k] = value.toString().trim()
                key.clear()
                value.clear()
                inKey = true
                continue
            }
            value.append(ch)
        }
        val lastKey = key.toString().trim()
        if (lastKey.isNotEmpty()) out[lastKey] = value.toString().trim()
        return out
    }

    private fun parseResolution(raw: String): Pair<Int, Int> {
        val parts = raw.split('x')
        if (parts.size != 2) return 0 to 0
        return (parts[0].toIntOrNull() ?: 0) to (parts[1].toIntOrNull() ?: 0)
    }

    private fun parseQualityLabel(label: String?): Int? {
        if (label.isNullOrBlank()) return null
        val match = YouTubeExtractorRegexes.QUALITY_LABEL_REGEX.find(label) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()
    }

    private fun hasNParam(url: String): Boolean = try {
        !Uri.parse(url).getQueryParameter("n").isNullOrBlank()
    } catch (_: Exception) {
        false
    }

    private fun videoScore(height: Int, fps: Int, bitrate: Double) =
        height * 1_000_000_000.0 + fps * 1_000_000.0 + bitrate

    private fun audioScore(bitrate: Double, audioSampleRate: Double) =
        bitrate * 1_000_000.0 + audioSampleRate

    private fun sortCandidates(items: List<StreamCandidate>): List<StreamCandidate> =
        items.sortedWith(
            compareByDescending<StreamCandidate> { it.score }
                .thenBy { if (it.hasN) 1 else 0 }
                .thenBy { containerPreference(it.ext) }
                .thenBy { it.priority }
        )

    private fun containerPreference(ext: String) = when (ext.lowercase()) {
        "mp4", "m4a" -> 0
        "webm" -> 1
        else -> 2
    }

    private fun absolutizeUrl(baseUrl: String, maybeRelative: String): String = try {
        URL(URL(baseUrl), maybeRelative).toString()
    } catch (_: Exception) {
        maybeRelative
    }

    private fun performRequest(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String? = null,
        timeoutMs: Long? = null
    ): RequestResponse {
        val requestBuilder = Request.Builder().url(url).headers(buildHeaders(headers))
        when (method.uppercase()) {
            "POST" -> requestBuilder.post((body ?: "").toRequestBody())
            "PUT" -> requestBuilder.put((body ?: "").toRequestBody())
            "DELETE" -> requestBuilder.delete()
            else -> requestBuilder.get()
        }
        val call = httpClient.newCall(requestBuilder.build())
        timeoutMs?.let { call.timeout().timeout(it, TimeUnit.MILLISECONDS) }
        call.execute().use { response ->
            return RequestResponse(
                ok = response.isSuccessful,
                status = response.code,
                statusText = response.message,
                url = response.request.url.toString(),
                body = response.body?.string().orEmpty()
            )
        }
    }

    private fun buildHeaders(source: Map<String, String>): Headers {
        val headers = Headers.Builder()
        source.forEach { (name, value) ->
            if (!name.equals("Accept-Encoding", ignoreCase = true)) headers.add(name, value)
        }
        if (source.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            headers.add("User-Agent", YOUTUBE_TRAILER_USER_AGENT)
        }
        return headers.build()
    }
}

@UnstableApi
object TrailerPlaybackPool {
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var owner: Lease? = null
    private var fullPlayers = 0
    private var idleRelease: Runnable? = null
    private val mutableAvailability = MutableStateFlow(0L)
    val availability = mutableAvailability.asStateFlow()

    class Lease internal constructor(val player: ExoPlayer, internal val revoked: () -> Unit) {
        val isOwner: Boolean get() = owner === this

        @MainThread
        fun close() {
            if (!isOwner) return
            owner = null
            revoked()
            player.pause()
            player.stop()
            player.clearMediaItems()
            player.clearVideoSurface()
            scheduleIdleRelease()
        }
    }

    @MainThread
    fun acquire(context: Context, onRevoked: () -> Unit): Lease? {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (fullPlayers > 0) return null
        cancelIdleRelease()
        val previous = owner
        owner = null
        previous?.revoked?.invoke()
        val shared = player ?: create(context.applicationContext).also { player = it }
        shared.pause()
        shared.stop()
        shared.clearMediaItems()
        shared.clearVideoSurface()
        return Lease(shared, onRevoked).also { owner = it }
    }

    @MainThread
    fun fullPlayback(): AutoCloseable {
        fullPlayers++
        releasePlayer()
        var closed = false
        return AutoCloseable {
            if (!closed) {
                closed = true
                fullPlayers = (fullPlayers - 1).coerceAtLeast(0)
                if (fullPlayers == 0) mutableAvailability.value++
            }
        }
    }

    @MainThread
    fun background() {
        releasePlayer()
        mutableAvailability.value++
    }

    private fun cancelIdleRelease() {
        idleRelease?.let(handler::removeCallbacks)
        idleRelease = null
    }

    private fun scheduleIdleRelease() {
        cancelIdleRelease()
        idleRelease = Runnable { if (owner == null) releasePlayer() }.also {
            handler.postDelayed(it, 30_000L)
        }
    }

    private fun releasePlayer() {
        cancelIdleRelease()
        val previous = owner
        owner = null
        previous?.revoked?.invoke()
        player?.release()
        player = null
    }

    private fun create(context: Context): ExoPlayer = ExoPlayer.Builder(context)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(10_000, 30_000, 1_000, 2_000)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        )
        .setBandwidthMeter(
            DefaultBandwidthMeter.Builder(context)
                .setInitialBitrateEstimate(8_000_000L)
                .build()
        )
        .build().apply {
            trackSelectionParameters = TrackSelectionParameters.Builder(context)
                .setMaxVideoSize(1920, 1080)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .build()
            repeatMode = Player.REPEAT_MODE_ONE
        }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun InlineTrailerPlayer(
    youtubeKey: String,
    muted: Boolean,
    isActive: Boolean = true,
    modifier: Modifier = Modifier,
    onPlaybackStarted: () -> Unit = {},
    onPlaybackError: () -> Unit = {}
) {
    if (youtubeKey.isBlank()) return

    val context = LocalContext.current
    val currentOnStarted by rememberUpdatedState(onPlaybackStarted)
    val currentOnError by rememberUpdatedState(onPlaybackError)

    var shouldPlay by remember(youtubeKey) { mutableStateOf(false) }
    var videoUrl by remember(youtubeKey) { mutableStateOf<String?>(null) }
    var audioUrl by remember(youtubeKey) { mutableStateOf<String?>(null) }
    var fallbackVideoUrl by remember(youtubeKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(youtubeKey, isActive) {
        shouldPlay = false
        videoUrl = null
        audioUrl = null
        fallbackVideoUrl = null
        if (!isActive) return@LaunchedEffect

        val source = withContext(Dispatchers.IO) {
            try {
                InAppYouTubeExtractor.extractPlaybackSource(youtubeKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(YT_TAG, "Trailer extraction error for $youtubeKey: ${e.message}")
                null
            }
        }
        if (source != null) {
            videoUrl = source.videoUrl
            audioUrl = source.audioUrl
            fallbackVideoUrl = source.fallbackVideoUrl
            shouldPlay = true
        } else {
            currentOnError()
        }
    }

    val vUrl = videoUrl
    if (!isActive || !shouldPlay || vUrl == null) return

    var frameReady by remember(youtubeKey) { mutableStateOf(false) }
    var resumePositionMs by remember(youtubeKey) { mutableLongStateOf(0L) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val availability by TrailerPlaybackPool.availability.collectAsState()
    var lease by remember(youtubeKey) { mutableStateOf<TrailerPlaybackPool.Lease?>(null) }

    DisposableEffect(youtubeKey, lifecycleState, availability) {
        val acquired = if (lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            TrailerPlaybackPool.acquire(context) {
                lease?.player?.let { current ->
                    if (current.playbackState != Player.STATE_ENDED) {
                        resumePositionMs = current.currentPosition.coerceAtLeast(0L)
                    }
                }
                lease = null
                frameReady = false
            }
        } else null
        lease = acquired
        onDispose {
            acquired?.close()
            if (lease === acquired) lease = null
        }
    }

    val activeLease = lease
    val player = activeLease?.takeIf { it.isOwner }?.player ?: return

    LaunchedEffect(player, muted) {
        player.volume = if (muted) 0f else 1f
    }

    LaunchedEffect(player, vUrl, audioUrl, youtubeKey) {
        frameReady = false
        if (!audioUrl.isNullOrBlank()) {
            val factory = DefaultMediaSourceFactory(YoutubeChunkedDataSourceFactory())
            val videoSource = factory.createMediaSource(MediaItem.fromUri(vUrl))
            val audioSource = factory.createMediaSource(MediaItem.fromUri(audioUrl!!))
            player.setMediaSource(MergingMediaSource(videoSource, audioSource), resumePositionMs)
        } else {
            val dsFactory = if (vUrl.contains("googlevideo.com")) {
                YoutubeChunkedDataSourceFactory()
            } else {
                DefaultHttpDataSource.Factory()
                    .setUserAgent(YOUTUBE_TRAILER_USER_AGENT)
                    .setAllowCrossProtocolRedirects(true)
            }
            val factory = DefaultMediaSourceFactory(dsFactory)
            player.setMediaSource(factory.createMediaSource(MediaItem.fromUri(vUrl)), resumePositionMs)
        }
        player.playWhenReady = true
        player.prepare()
    }

    DisposableEffect(lifecycleOwner, player, activeLease) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (!activeLease.isOwner) return
                frameReady = false
                InAppYouTubeExtractor.evictCache(youtubeKey)
                val fallback = fallbackVideoUrl
                if (fallback != null) {
                    fallbackVideoUrl = null
                    audioUrl = null
                    videoUrl = fallback
                } else {
                    shouldPlay = false
                    currentOnError()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!activeLease.isOwner) return
                Log.i(YT_TAG, "Native trailer ${videoSize.width}x${videoSize.height}")
            }

            override fun onRenderedFirstFrame() {
                if (!activeLease.isOwner) return
                frameReady = true
                currentOnStarted()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!activeLease.isOwner) return
                if (frameReady && isPlaying) {
                    currentOnStarted()
                }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (!activeLease.isOwner) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> if (shouldPlay && isActive) player.play()
                else -> {}
            }
        }
        player.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(observer)
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            player.pause()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
        }
    }

    AndroidView(
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.trailer_player_view, null) as PlayerView).apply {
                this.player = player
                useController = false
                controllerAutoShow = false
                hideController()
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                isFocusable = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                keepScreenOn = true
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
        },
        onRelease = { view ->
            view.player = null
        },
        modifier = modifier
            .clipToBounds()
            .graphicsLayer { alpha = if (frameReady) 1f else 0f }
            .testTag("native_trailer_$youtubeKey")
    )
}
