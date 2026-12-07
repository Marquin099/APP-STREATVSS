package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.net.InetAddress

class VlcPlayerManager(
    private val context: Context,
    private val loop: Boolean = false,
    private val muted: Boolean = false,
    private val useTextureView: Boolean = false
) {
    var libVLC: LibVLC? = null
        private set
    var mediaPlayer: MediaPlayer? = null
        private set

    var isPlaying by mutableStateOf(false)
    var currentPosition by mutableStateOf(0L)
    var duration by mutableStateOf(0L)
    var errorMessage by mutableStateOf<String?>(null)
    var isBuffering by mutableStateOf(false)
    var isVideoReady by mutableStateOf(false)

    private var lastPlayedUrl: String? = null
    private var lastHeaders: Map<String, String>? = null
    private var currentMedia: Media? = null
    private var pendingSeekPositionMs: Long? = null
    @Volatile
    private var isReleased = false
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingPlayJob: Job? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            mediaPlayer?.let { player ->
                currentPosition = player.time
                val d = player.length
                if (d > 0) {
                    duration = d
                }
                if (player.isPlaying) {
                    mainHandler.postDelayed(this, 1000)
                }
            }
        }
    }

    init {
        try {
            // Highly optimized global options for IPTV, low-latency, and max compatibility
            val globalOptions = ArrayList<String>().apply {
                add("--quiet")
                add("--no-osd")
                add("--no-video-title-show")
                add("--aout=android_audiotrack")
                add("--http-reconnect")       // Auto-reconnect if connection drops
                add("--network-caching=1000") // 1 second network caching
                add("--live-caching=1000")
                add("--file-caching=1000")
                if (muted) {
                    add("--no-sub-autodetect-file")
                } else {
                    resolveSubtitleFontPath()?.let { fontPath ->
                        add("--freetype-font=$fontPath")
                    }
                }
                if (loop) {
                    add("--loop")
                }
            }

            val vlc = LibVLC(context, globalOptions)
            libVLC = vlc

            val player = MediaPlayer(vlc)
            mediaPlayer = player

            if (muted) {
                player.volume = 0
            } else {
                player.volume = 100
            }

            player.setEventListener { event ->
                mainHandler.post {
                    val p = mediaPlayer ?: return@post
                    when (event.type) {
                        MediaPlayer.Event.Playing -> {
                            isPlaying = true
                            isBuffering = false
                            isVideoReady = true
                            errorMessage = null
                            pendingSeekPositionMs?.let { targetPos ->
                                pendingSeekPositionMs = null
                                if (targetPos > 0L) {
                                    p.time = targetPos
                                    currentPosition = targetPos
                                }
                            }
                            startProgressPolling()
                            Log.d("VlcPlayerManager", "VLC State CHANGED: Playing URL: $lastPlayedUrl")
                        }
                        MediaPlayer.Event.Paused -> {
                            isPlaying = false
                            stopProgressPolling()
                            Log.d("VlcPlayerManager", "VLC State CHANGED: Paused")
                        }
                        MediaPlayer.Event.Stopped -> {
                            isPlaying = false
                            stopProgressPolling()
                            Log.d("VlcPlayerManager", "VLC State CHANGED: Stopped")
                        }
                        MediaPlayer.Event.Buffering -> {
                            val buffPercent = event.buffering
                            isBuffering = buffPercent < 100f
                            Log.d("VlcPlayerManager", "VLC State CHANGED: Buffering ($buffPercent%)")
                        }
                        MediaPlayer.Event.EndReached -> {
                            isPlaying = false
                            isBuffering = false
                            stopProgressPolling()
                            Log.d("VlcPlayerManager", "VLC State CHANGED: EndReached")
                            if (loop) {
                                mainHandler.post {
                                    playUrl(lastPlayedUrl ?: "")
                                }
                            }
                        }
                        MediaPlayer.Event.EncounteredError -> {
                            isPlaying = false
                            isBuffering = false
                            stopProgressPolling()

                            val detail = "Erro de reprodução no VLC. Isso pode ser causado por link expirado, formato de vídeo incompatível ou restrição de rede."
                            errorMessage = "Erro de Reprodução (VLC EncounteredError)"

                            Log.w(
                                "VlcPlayerManager",
                                "LibVLC playback failed for $lastPlayedUrl: $detail"
                            )
                        }
                        MediaPlayer.Event.TimeChanged -> {
                            currentPosition = p.time
                        }
                        MediaPlayer.Event.LengthChanged -> {
                            val len = p.length
                            if (len > 0) {
                                duration = len
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            errorMessage = "Falha ao inicializar o VLC: ${e.localizedMessage}"
            Log.e("VlcPlayerManager", "VLC Initialization error", e)
        }
    }

    fun playUrl(
        url: String,
        headers: Map<String, String>? = null,
        startPaused: Boolean = false,
        initialPositionMs: Long = 0L
    ) {
        if (isReleased) return
        val player = mediaPlayer ?: return
        try {
            var finalUrl = url
            try {
                val uri = Uri.parse(url)
                val pathSegments = uri.pathSegments
                if (pathSegments.size >= 4) {
                    val type = pathSegments[0].lowercase()
                    if (type == "movie" || type == "movies") {
                        val lastSegment = pathSegments.last()
                        if (lastSegment.endsWith(".ts", ignoreCase = true)) {
                            val correctedSegment = lastSegment.substring(0, lastSegment.length - 3) + ".mp4"
                            finalUrl = url.replace(lastSegment, correctedSegment)
                            Log.d("VlcPlayerManager", "Corrected movie URL from .ts to .mp4: $finalUrl")
                        }
                    }
                }
            } catch (ex: Exception) {
                Log.w("VlcPlayerManager", "Error correcting URL extension: ${ex.message}")
            }

            if (finalUrl.isBlank()) {
                errorMessage = "URL de reprodução inválida."
                isBuffering = false
                return
            }

            pendingPlayJob?.cancel()
            lastPlayedUrl = finalUrl
            lastHeaders = headers
            pendingSeekPositionMs = if (initialPositionMs > 0L) initialPositionMs else null
            errorMessage = null
            isBuffering = !startPaused
            isVideoReady = false

            if (player.isPlaying) {
                player.stop()
            }

            val parsedUri = Uri.parse(finalUrl)
            val scheme = parsedUri.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") {
                val host = parsedUri.host
                if (host.isNullOrBlank()) {
                    errorMessage = "URL de reprodução inválida."
                    isBuffering = false
                    return
                }
                pendingPlayJob = ioScope.launch {
                    val hostResolvable = try {
                        InetAddress.getByName(host)
                        true
                    } catch (e: Exception) {
                        Log.w("VlcPlayerManager", "Host unreachable ($host): ${e.message}")
                        false
                    }
                    mainHandler.post {
                        if (isReleased || lastPlayedUrl != finalUrl) return@post
                        if (!hostResolvable) {
                            isPlaying = false
                            isBuffering = false
                            errorMessage = "Servidor indisponível ou sem conexão com o host ($host)."
                            return@post
                        }
                        startMediaPlayback(finalUrl, headers, startPaused, initialPositionMs)
                    }
                }
            } else {
                startMediaPlayback(finalUrl, headers, startPaused, initialPositionMs)
            }
        } catch (e: Exception) {
            errorMessage = e.localizedMessage ?: "Erro ao carregar mídia."
            isBuffering = false
            Log.w("VlcPlayerManager", "playUrl error: ${e.message}")
        }
    }

    private fun startMediaPlayback(
        finalUrl: String,
        headers: Map<String, String>?,
        startPaused: Boolean = false,
        initialPositionMs: Long = 0L
    ) {
        if (isReleased) return
        val player = mediaPlayer ?: return
        val vlc = libVLC ?: return
        try {
            val media = Media(vlc, Uri.parse(finalUrl))

            // Standard performance and network caching options
            media.addOption(":network-caching=1000")
            media.addOption(":live-caching=1000")
            media.addOption(":file-caching=1000")

            // Inject user agent only (highly standard desktop player approach)
            val userAgent = headers?.get("User-Agent") ?: "VLC/3.0.18 LibVLC/3.0.18"
            media.addOption(":http-user-agent=$userAgent")

            Log.d("VlcPlayerManager", "Directly playing MRL: $finalUrl (User-Agent: $userAgent)")

            currentMedia?.release()
            currentMedia = media

            player.media = media
            if (startPaused) {
                isPlaying = false
                isBuffering = false
                if (initialPositionMs > 0L) {
                    currentPosition = initialPositionMs
                }
            } else {
                player.play()
            }
        } catch (e: Exception) {
            errorMessage = e.localizedMessage ?: "Erro ao carregar mídia."
            isBuffering = false
            Log.w("VlcPlayerManager", "startMediaPlayback error: ${e.message}")
        }
    }

    @SuppressLint("ResourceType", "DiscouragedApi")
    private fun resolveSubtitleFontPath(): String? {
        try {
            val bundledFontFile = File(context.filesDir, "vlc_subtitle_font.ttf")
            if (!bundledFontFile.exists() || bundledFontFile.length() == 0L) {
                val fontResId = context.resources
                    .getIdentifier("roboto", "font", context.packageName)
                    .takeIf { it != 0 }
                    ?: context.resources.getIdentifier("roboto", "raw", context.packageName)
                if (fontResId != 0) {
                    context.resources.openRawResource(fontResId).use { input ->
                        bundledFontFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
            if (bundledFontFile.exists() && bundledFontFile.canRead() && bundledFontFile.length() > 0L) {
                return bundledFontFile.absolutePath
            }
        } catch (e: Exception) {
            Log.w("VlcPlayerManager", "Unable to prepare bundled subtitle font: ${e.message}")
        }

        val candidates = listOf(
            "/system/fonts/RobotoStatic-Regular.ttf",
            "/system/fonts/NotoSans-Regular.ttf",
            "/system/fonts/DroidSans.ttf"
        )
        for (path in candidates) {
            val file = File(path)
            if (file.exists() && file.canRead() && file.length() > 0L) {
                return path
            }
        }
        val fontsDir = File("/system/fonts")
        if (fontsDir.isDirectory) {
            val fallback = fontsDir.listFiles()?.firstOrNull { file ->
                file.isFile &&
                    file.canRead() &&
                    file.name.endsWith(".ttf", ignoreCase = true) &&
                    !file.name.contains("Emoji", ignoreCase = true) &&
                    !file.name.contains("Roboto-Regular", ignoreCase = true)
            }
            if (fallback != null) return fallback.absolutePath
        }
        return null
    }

    fun play() {
        mediaPlayer?.play()
    }

    fun pause() {
        mediaPlayer?.pause()
    }

    fun stop() {
        pendingPlayJob?.cancel()
        pendingPlayJob = null
        lastPlayedUrl = null
        pendingSeekPositionMs = null
        isPlaying = false
        isBuffering = false
        mediaPlayer?.stop()
    }

    fun setMute(mute: Boolean) {
        mediaPlayer?.volume = if (mute) 0 else 100
    }

    fun seekTo(positionMs: Long) {
        mediaPlayer?.let { player ->
            pendingSeekPositionMs = if (player.isPlaying) null else positionMs
            player.time = positionMs
            currentPosition = positionMs
        }
    }

    var currentAspectRatio by mutableStateOf<String?>(null)

    fun setAspectRatio(ratio: String?) {
        currentAspectRatio = ratio
        mediaPlayer?.aspectRatio = ratio
    }

    fun getAudioTracks(): Array<MediaPlayer.TrackDescription>? {
        return mediaPlayer?.audioTracks
    }

    var currentAudioTrack by mutableStateOf(-1)
    fun getSelectedAudioTrack(): Int {
        val active = mediaPlayer?.audioTrack ?: -1
        return if (active != -1) active else currentAudioTrack
    }
    fun setAudioTrack(id: Int) {
        currentAudioTrack = id
        mediaPlayer?.audioTrack = id
    }

    fun getSpuTracks(): Array<MediaPlayer.TrackDescription>? {
        return mediaPlayer?.spuTracks
    }

    var currentSpuTrack by mutableStateOf(-1)
    fun getSelectedSpuTrack(): Int {
        val active = mediaPlayer?.spuTrack ?: -1
        return if (active != -1) active else currentSpuTrack
    }
    fun setSpuTrack(id: Int) {
        currentSpuTrack = id
        mediaPlayer?.spuTrack = id
    }

    fun attachVideoLayout(videoLayout: VLCVideoLayout) {
        mediaPlayer?.let { player ->
            player.detachViews()
            player.attachViews(videoLayout, null, !muted, useTextureView)
        }
    }

    fun detachVideoLayout() {
        mediaPlayer?.detachViews()
    }

    private fun startProgressPolling() {
        mainHandler.removeCallbacks(progressRunnable)
        mainHandler.post(progressRunnable)
    }

    private fun stopProgressPolling() {
        mainHandler.removeCallbacks(progressRunnable)
    }

    fun release() {
        isReleased = true
        pendingPlayJob?.cancel()
        ioScope.cancel()
        stopProgressPolling()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            currentMedia?.release()
            currentMedia = null
        } catch (e: Exception) {
            Log.w("VlcPlayerManager", "Error releasing currentMedia: ${e.message}")
        }

        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.detachViews()
                player.release()
            }
        } catch (e: Exception) {
            Log.w("VlcPlayerManager", "Error releasing MediaPlayer: ${e.message}")
        } finally {
            mediaPlayer = null
        }

        try {
            libVLC?.release()
        } catch (e: Exception) {
            Log.w("VlcPlayerManager", "Error releasing LibVLC: ${e.message}")
        } finally {
            libVLC = null
        }
    }
}
