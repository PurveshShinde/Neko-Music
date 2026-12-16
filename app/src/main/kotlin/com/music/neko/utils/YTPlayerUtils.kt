/** Metrolist Project (C) 2026 Licensed under GPL-3.0 | See git history for contributors */
package neko.music.app.utils

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.music.innertube.NewPipeExtractor
import com.music.innertube.YouTube
import com.music.innertube.models.YouTubeClient
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_43_32
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_65_10
import com.music.innertube.models.YouTubeClient.Companion.IOS
import com.music.innertube.models.YouTubeClient.Companion.IPADOS
import com.music.innertube.models.YouTubeClient.Companion.TVHTML5
import com.music.innertube.models.YouTubeClient.Companion.VISIONOS
import com.music.innertube.models.YouTubeClient.Companion.WEB_CREATOR
import com.music.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.music.innertube.models.response.PlayerResponse
import neko.music.app.constants.AudioQuality
import neko.music.app.utils.YTPlayerUtils.MAIN_CLIENT
import neko.music.app.utils.YTPlayerUtils.STREAM_FALLBACK_CLIENTS
import neko.music.app.utils.YTPlayerUtils.validateStatus
import neko.music.app.utils.cipher.CipherDeobfuscator
import neko.music.app.utils.potoken.PoTokenGenerator
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import timber.log.Timber

object YTPlayerUtils {
  private val extractionMutex = Mutex()
  private const val logTag = "YTPlayerUtils"
  private const val TAG = "YTPlayerUtils"

  /**
   * Which stream resolution engine to prefer.
   * - POTOKEN: Use Meld's PoToken + CipherDeobfuscator (default, most reliable)
   * - BRAVEPIPE: Use NewPipeExtractor (BravePipe) as primary
   * - AUTO: Try PoToken first, fall back to BravePipe automatically
   */
  @Volatile var forceOpusEnabled: Boolean = false

  @Volatile
  var playbackEngine: neko.music.app.constants.PlaybackEngine =
    neko.music.app.constants.PlaybackEngine.AUTO

  private val httpClient =
    OkHttpClient.Builder()
      .proxy(YouTube.proxy)
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(20, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .build()

  private val poTokenGenerator = PoTokenGenerator()

  fun initialize() {
    poTokenGenerator.initialize()
  }

  /**
   * Size of the first media chunk ExoPlayer requests. Must stay in sync with
   * `MusicService.CHUNK_LENGTH`; kept as a local copy so this object does not have to depend on the
   * playback service. Used by [validateStatus] so the probe and the real request match.
   */
  private const val VALIDATION_CHUNK_LENGTH = 512 * 1024L
  private const val PREWARM_CHUNK_BYTES = 256 * 1024L
  internal const val HOT_STREAM_CACHE_MAX_SIZE = 80
  internal const val HOT_STREAM_TTL_MS = 35L * 60L * 1000L

  class OfflinePlaybackException(message: String) : IOException(message)

  private data class CachedPlayback(
    val data: PlaybackData,
    val expiresAtElapsedMs: Long,
  )

  private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val hotStreamCache = LruCache<String, CachedPlayback>(HOT_STREAM_CACHE_MAX_SIZE)
  private val inFlightResolutions = ConcurrentHashMap<String, Deferred<Result<PlaybackData>>>()
  private val inFlightPrewarms = ConcurrentHashMap<String, Deferred<Unit>>()

  internal fun isNetworkValidated(connectivityManager: ConnectivityManager): Boolean {
    val network = connectivityManager.activeNetwork ?: return false
    val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
  }

  internal fun effectiveMaxKbps(targetMaxKbps: Int, isMetered: Boolean): Int =
    if (isMetered) targetMaxKbps.coerceAtMost(160) else targetMaxKbps

  internal fun shouldPrewarmBytes(
    connectivityManager: ConnectivityManager,
    isDataSaver: Boolean,
  ): Boolean = !isDataSaver && !connectivityManager.isActiveNetworkMetered

  @OptIn(UnstableApi::class)
  suspend fun prefetchAndPrewarm(
    videoId: String,
    audioQuality: AudioQuality,
    connectivityManager: ConnectivityManager,
    playerCache: SimpleCache? = null,
    isDataSaver: Boolean = false,
  ) {
    if (videoId.isBlank() || isDataSaver || !isNetworkValidated(connectivityManager)) return

    val playback =
      playerResponseForPlayback(
        videoId = videoId,
        audioQuality = audioQuality,
        connectivityManager = connectivityManager,
      ).getOrNull() ?: return

    if (playerCache == null || !shouldPrewarmBytes(connectivityManager, isDataSaver)) {
      return
    }

    if (runCatching { playerCache.isCached(videoId, 0L, PREWARM_CHUNK_BYTES) }.getOrDefault(false)) {
      return
    }

    inFlightPrewarms[videoId]?.let { existing ->
      existing.await()
      return
    }

    val deferred = CompletableDeferred<Unit>()
    val raceWinner = inFlightPrewarms.putIfAbsent(videoId, deferred)
    if (raceWinner != null) {
      raceWinner.await()
      return
    }

    try {
      prewarmFirstChunk(videoId, playback, playerCache)
    } finally {
      inFlightPrewarms.remove(videoId, deferred)
      deferred.complete(Unit)
    }
  }

  @OptIn(UnstableApi::class)
  private suspend fun prewarmFirstChunk(
    videoId: String,
    playback: PlaybackData,
    playerCache: SimpleCache,
  ) {
    val coroutineJob = currentCoroutineContext()[Job]
    runCatching {
      val headers = buildMap {
        playback.headers?.let { putAll(it) }
        YouTube.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
      }
      val upstreamFactory =
        OkHttpDataSource.Factory(httpClient).apply {
          if (headers.isNotEmpty()) {
            setDefaultRequestProperties(headers)
          }
        }
      val cacheDataSource =
        CacheDataSource.Factory()
          .setCache(playerCache)
          .setUpstreamDataSourceFactory(upstreamFactory)
          .setCacheWriteDataSinkFactory(
            androidx.media3.datasource.cache.CacheDataSink.Factory()
              .setCache(playerCache)
              .setFragmentSize(Long.MAX_VALUE)
          )
          .createDataSourceForDownloading()

      val length =
        playback.format.contentLength?.takeIf { it > 0L }?.coerceAtMost(PREWARM_CHUNK_BYTES)
          ?: PREWARM_CHUNK_BYTES
      val spec =
        DataSpec.Builder()
          .setUri(playback.streamUrl)
          .setKey(videoId)
          .setPosition(0L)
          .setLength(length)
          .build()

      val writer = CacheWriter(cacheDataSource, spec, null, null)
      val cancellationHandle = coroutineJob?.invokeOnCompletion { writer.cancel() }
      try {
        writer.cache()
      } finally {
        cancellationHandle?.dispose()
      }
    }.onFailure { e ->
      Timber.tag(TAG).d(e, "Pre-warm chunk skipped for $videoId")
    }
  }

  fun evictHotStream(mediaId: String) {
    val prefix = "${mediaId}_"
    hotStreamCache.snapshot().keys
      .filter { it.startsWith(prefix) }
      .forEach { hotStreamCache.remove(it) }
  }

  fun invalidateStreamUrl(url: String) {
    hotStreamCache.snapshot().forEach { (key, cached) ->
      if (cached.data.streamUrl == url) {
        hotStreamCache.remove(key)
      }
    }
  }

  fun clearHotStreamCache() {
    hotStreamCache.evictAll()
  }

  fun prefetchStream(
    videoId: String,
    audioQuality: AudioQuality,
    connectivityManager: ConnectivityManager,
  ) {
    if (videoId.isBlank() || !isNetworkValidated(connectivityManager)) return
    val key = cacheKey(videoId, audioQuality)
    val now = SystemClock.elapsedRealtime()
    val cached = hotStreamCache.get(key)
    if (cached != null && cached.expiresAtElapsedMs > now) return
    if (inFlightResolutions.containsKey(key)) return

    resolverScope.launch {
      playerResponseForPlayback(
        videoId = videoId,
        audioQuality = audioQuality,
        connectivityManager = connectivityManager,
      )
    }
  }

  private fun cacheKey(videoId: String, audioQuality: AudioQuality): String {
    val isLoggedIn = !com.music.innertube.YouTube.cookie.isNullOrBlank()
    val targetMaxKbps =
      if (isLoggedIn || audioQuality.permitsHigh()) {
        audioQuality.maxKbps.coerceAtMost(320)
      } else {
        audioQuality.maxKbps.coerceAtMost(160)
      }
    return "${videoId}_$targetMaxKbps"
  }

  /**
   * Compact, redacted description of a googlevideo stream URL, for logging.
   *
   * User-supplied logcats for the 403 / IO_UNSPECIFIED reports contained **no stream URL at all** —
   * zero occurrences of `googlevideo`, `expire=`, `itag=` or `pot=` across 32k lines — so every
   * conclusion had to be inferred from mime and bitrate. These are the parameters that actually
   * decide whether the CDN serves the stream. Signature material (`sig`, `signature`, `sparams`) is
   * never printed, and `pot`/`n` are reduced to presence and length.
   */
  private fun describeStreamUrl(url: String): String =
    try {
      val uri = Uri.parse(url)
      val expire = uri.getQueryParameter("expire")?.toLongOrNull()
      val nowSec = System.currentTimeMillis() / 1000
      buildString {
        append("host=").append(uri.host ?: "?")
        append(" itag=").append(uri.getQueryParameter("itag") ?: "-")
        append(" mime=").append(uri.getQueryParameter("mime") ?: "-")
        append(" c=").append(uri.getQueryParameter("c") ?: "-")
        append(" expire=").append(expire ?: "-")
        if (expire != null) append("(in ").append(expire - nowSec).append("s)")
        append(" hasPot=").append(uri.getQueryParameter("pot") != null)
        append(" nLen=").append(uri.getQueryParameter("n")?.length ?: -1)
        append(" cpn=").append(uri.getQueryParameter("cpn") ?: "-")
        append(" lmt=").append(uri.getQueryParameter("lmt") ?: "-")
        append(" sabr=").append(uri.getQueryParameter("sabr") ?: "-")
        append(" clen=").append(uri.getQueryParameter("clen") ?: "-")
      }
    } catch (e: Exception) {
      "unparseable url (${e.javaClass.simpleName})"
    }

  /**
   * Everything about a `/player` response that decides whether it can produce a playable stream.
   *
   * `urls`/`ciphers`/`bare` is the key triple: a format carrying neither a `url` nor a
   * `signatureCipher` means YouTube served a **SABR-only** response for that client, which this app
   * cannot use at all. Distinguishing that from "no suitable format" and from "playability not OK"
   * is the difference between three completely different bugs.
   */
  private fun describeResponse(client: YouTubeClient, response: PlayerResponse?): String =
    try {
      if (response == null) {
        Fix403.kv("client" to client.clientName, "response" to "NULL(requestFailed)")
      } else {
        val adaptive = response.streamingData?.adaptiveFormats.orEmpty()
        val audio = adaptive.filter { it.isAudio }
        Fix403.kv(
          "client" to client.clientName,
          "clientVersion" to client.clientVersion,
          "status" to response.playabilityStatus.status,
          "reason" to response.playabilityStatus.reason,
          "hasStreamingData" to (response.streamingData != null),
          "expiresInSeconds" to response.streamingData?.expiresInSeconds,
          "adaptiveFormats" to adaptive.size,
          "audioFormats" to audio.size,
          "urls" to adaptive.count { !it.url.isNullOrEmpty() },
          "ciphers" to
            adaptive.count { !it.signatureCipher.isNullOrEmpty() || !it.cipher.isNullOrEmpty() },
          // Neither url nor cipher => SABR-only response, unusable by this app.
          "bare" to
            adaptive.count {
              it.url.isNullOrEmpty() &&
                it.signatureCipher.isNullOrEmpty() &&
                it.cipher.isNullOrEmpty()
            },
          "audioItags" to audio.joinToString("/") { it.itag.toString() }.ifEmpty { "-" },
          "musicVideoType" to response.videoDetails?.musicVideoType,
          "title" to response.videoDetails?.title,
        )
      }
    } catch (e: Exception) {
      "describeResponse failed (${e.javaClass.simpleName}: ${e.message})"
    }

  private val MAIN_CLIENT: YouTubeClient = WEB_REMIX

  /**
   * Ordered by *measured* ability to serve a whole file, not by theory.
   *
   * The decisive measurement: an IOS/IPADOS/ANDROID_VR(old) stream URL is a **~1 MiB preview**.
   * googlevideo serves a fixed byte prefix and answers 403 to everything past it — an offset-based
   * cap, binary-searched to the byte and stable across independent resolves:
   * ```
   * videoId       itag 251 last readable byte   = seconds of audio
   * Rr1Cdli5nE8   1040807                         ~61 of 268
   * phLb_SoPBlA   1049091                         ~61 of 274
   * UbX5Yns8fHk   1019638                         ~67 of 159
   * ```
   *
   * It is not request-count, not rate, not expiry: a fresh URL asked for `bytes=524288-1048575` as
   * its *first* request already 403s, and a range straddling the cap is rejected wholesale. Adding
   * `cpn`/`rn`, the client's own User-Agent, Origin/Referer, `alr`, `ratebypass` or a bogus `pot`
   * changes nothing. This is what produced the field reports of playback dying after 30-90 seconds
   * — ExoPlayer reads ahead, so the 403 lands before the audible stall.
   *
   * VISIONOS is the exception and the reason it now leads: probed on the same three videoIds it
   * read every file start to finish (2.4 / 4.5 / 4.7 MB, 100% 206), survived 51 ranged reads paced
   * over 300 s, and returned 206 for the exact byte offsets that 403 in production.
   *
   * IOS/IPADOS are kept at the tail deliberately — upstream deleted them, but a 1 MiB preview still
   * beats no stream at all if everything above fails. They must never be reached while a client
   * above them can serve the file.
   */
  private val STREAM_FALLBACK_CLIENTS: Array<YouTubeClient> =
    arrayOf(
      VISIONOS, // only client measured to serve a complete file
      ANDROID_VR_1_65_10, // current yt-dlp/YouTube.js pin; whole-file capable
      TVHTML5,
      ANDROID_VR_1_43_32, // version-gated; kept as the control against 1.65.10
      IPADOS, // ~1 MiB preview only — last resort
      IOS, // ~1 MiB preview only — last resort
      // The only client that answers OK for age-restricted / explicit tracks, because it is the
      // only authenticated one left in the chain. Its formats are always behind the signature
      // cipher, so it only works while PlayerConfigStore has a config for the live player.
      WEB_CREATOR
    )
  // TVHTML5_SIMPLY_EMBEDDED_PLAYER was here as the login-free age-restriction bypass. It is dead
  // server-side: measured on device across four consecutive cascades and again in isolated probes,
  // it answers `ERROR / "YouTube is no longer supported in this application or device"` every
  // time, with zero formats. Keeping it cost a round trip (~70 ms) on every resolution that had
  // to pass through it and could never succeed. The definition is left in YouTubeClient.

  /**
   * For normal content we skip the MAIN_CLIENT (WEB_REMIX) stream attempt and start at the top of
   * [STREAM_FALLBACK_CLIENTS]. WEB_REMIX returns formats behind YouTube's signature cipher /
   * n-challenge, which can no longer be solved client-side; that attempt lives at `clientIndex ==
   * -1`, not inside the array, so skipping it means starting at index 0. Metadata/history still
   * come from the WEB_REMIX response fetched above.
   *
   * This used to be `indexOf(ANDROID_VR_1_43_32)`, which was index 2 under the old ordering. Under
   * the current ordering that expression resolves to **4**, silently skipping VISIONOS, ANDROID_VR
   * 1.65.10 and both TVHTML5 entries on every normal-content playback — i.e. it would have quietly
   * disabled the entire fix. Pinned to 0 and covered by a unit test.
   */
  private val NORMAL_CONTENT_STREAM_START_INDEX: Int = 0

  /**
   * Privately-owned (uploaded) tracks need TVHTML5. Resolved by identity rather than by a hardcoded
   * index, which under the previous ordering happened to be 1 and would now point at
   * [ANDROID_VR_1_65_10].
   */
  private val PRIVATE_TRACK_STREAM_START_INDEX: Int =
    STREAM_FALLBACK_CLIENTS.indexOf(TVHTML5).takeIf { it >= 0 } ?: 0

  data class PlaybackData(
    val audioConfig: PlayerResponse.PlayerConfig.AudioConfig?,
    val videoDetails: PlayerResponse.VideoDetails?,
    val playbackTracking: PlayerResponse.PlaybackTracking?,
    val format: PlayerResponse.StreamingData.Format,
    val streamUrl: String,
    val streamExpiresInSeconds: Int,
    val headers: Map<String, String>? = null,
  )
  /**
   * Custom player response intended to use for playback. Metadata like audioConfig and videoDetails
   * are from [MAIN_CLIENT]. Format & stream can be from [MAIN_CLIENT] or [STREAM_FALLBACK_CLIENTS].
   */
  suspend fun playerResponseForPlayback(
    videoId: String,
    playlistId: String? = null,
    audioQuality: AudioQuality,
    connectivityManager: ConnectivityManager,
  ): Result<PlaybackData> {
    val key = cacheKey(videoId, audioQuality)
    val now = SystemClock.elapsedRealtime()
    hotStreamCache.get(key)?.let { cached ->
      if (cached.expiresAtElapsedMs > now) {
        return Result.success(cached.data)
      } else {
        hotStreamCache.remove(key)
      }
    }

    if (!isNetworkValidated(connectivityManager)) {
      return Result.failure(OfflinePlaybackException("No validated internet connection for $videoId"))
    }

    inFlightResolutions[key]?.let { existing ->
      return existing.await()
    }

    val deferred = CompletableDeferred<Result<PlaybackData>>()
    val raceWinner = inFlightResolutions.putIfAbsent(key, deferred)
    if (raceWinner != null) {
      return raceWinner.await()
    }

    val isMetered = connectivityManager.isActiveNetworkMetered
    val result =
      try {
        resolvePlaybackUncached(videoId, audioQuality, isMetered)
          .onSuccess { data ->
            val ttlMs =
              minOf(HOT_STREAM_TTL_MS, data.streamExpiresInSeconds.toLong() * 1000L / 2L)
                .coerceAtLeast(30_000L)
            hotStreamCache.put(key, CachedPlayback(data, SystemClock.elapsedRealtime() + ttlMs))
          }
      } finally {
        inFlightResolutions.remove(key, deferred)
      }
    deferred.complete(result)
    return result
  }

  private suspend fun resolvePlaybackUncached(
    videoId: String,
    audioQuality: AudioQuality,
    isMetered: Boolean,
  ): Result<PlaybackData> = runCatching {
    val isLoggedIn = !com.music.innertube.YouTube.cookie.isNullOrBlank()
    val targetMaxKbps = if (isLoggedIn || audioQuality.permitsHigh()) {
      audioQuality.maxKbps.coerceAtMost(320)
    } else {
      audioQuality.maxKbps.coerceAtMost(160)
    }
    val preferredMaxKbps = effectiveMaxKbps(targetMaxKbps, isMetered)
    val extracted =
      try {
        neko.music.app.utils.InnerTubeXResolver.extract(
          videoId = videoId,
          maxKbps = preferredMaxKbps,
          requireM4a = false,
        )
      } catch (e: SocketTimeoutException) {
        Timber.tag(logTag).w(e, "Socket timeout resolving $videoId at ${preferredMaxKbps}kbps; falling back to lower bitrate")
        neko.music.app.utils.InnerTubeXResolver.extract(
          videoId = videoId,
          maxKbps = 128,
          requireM4a = false,
        ) ?: neko.music.app.utils.InnerTubeXResolver.extract(
          videoId = videoId,
          maxKbps = 128,
          requireM4a = true,
        )
      } ?: throw Exception("No stream found via InnerTubeXResolver")

    val realBitrate = extracted.bitrate ?: (extracted.kbps * 1000)

    PlaybackData(
      audioConfig =
        com.music.innertube.models.response.PlayerResponse.PlayerConfig.AudioConfig(
          loudnessDb = extracted.loudnessDb,
          perceptualLoudnessDb = extracted.perceptualLoudnessDb
        ),
      videoDetails = null,
      playbackTracking = null,
      format =
        com.music.innertube.models.response.PlayerResponse.StreamingData.Format(
          itag = if (extracted.itag > 0) extracted.itag else 251,
          url = extracted.url,
          mimeType = extracted.mimeType,
          bitrate = realBitrate,
          width = null,
          height = null,
          contentLength = extracted.contentLength,
          quality = if (extracted.kbps >= 240) "high" else "medium",
          fps = null,
          qualityLabel = null,
          averageBitrate = realBitrate,
          audioQuality = if (extracted.kbps >= 240) "AUDIO_QUALITY_HIGH" else "AUDIO_QUALITY_MEDIUM",
          approxDurationMs = null,
          audioSampleRate = extracted.sampleRate ?: 48000,
          audioChannels = 2,
          loudnessDb = extracted.loudnessDb,
          lastModified = null,
          signatureCipher = null,
          cipher = null,
          audioTrack = null
        ),
      streamUrl = extracted.url,
      streamExpiresInSeconds = 21600,
      headers = extracted.headers
    )
  }

  suspend fun playerResponseForMetadata(
    videoId: String,
    playlistId: String? = null,
  ): Result<PlayerResponse> {
    Timber.tag(logTag)
      .d(
        "Fetching metadata-only player response for videoId: $videoId using MAIN_CLIENT: ${MAIN_CLIENT.clientName}"
      )
    return YouTube.player(
        videoId,
        playlistId,
        client = WEB_REMIX
      ) // ANDROID_VR does not work with history
      .onSuccess { Timber.tag(logTag).d("Successfully fetched metadata") }
      .onFailure { Timber.tag(logTag).e(it, "Failed to fetch metadata") }
  }

  private fun findFormat(
    playerResponse: PlayerResponse,
    audioQuality: AudioQuality,
    connectivityManager: ConnectivityManager,
  ): PlayerResponse.StreamingData.Format? {
    Timber.tag(logTag)
      .d(
        "Finding format with audioQuality: $audioQuality, network metered: ${connectivityManager.isActiveNetworkMetered}, forceOpus: $forceOpusEnabled"
      )

    var availableFormats =
      playerResponse.streamingData?.adaptiveFormats?.filter { it.isAudio && it.isOriginal }
        ?: emptyList()

    // Explicitly force Opus/WebM if enabled and available
    if (forceOpusEnabled) {
      val opusFormats = availableFormats.filter { it.mimeType.contains("audio/webm") }
      if (opusFormats.isNotEmpty()) {
        availableFormats = opusFormats
        Timber.tag(logTag).d("Forcing Opus: Filtered down to ${opusFormats.size} webm formats")
      }
    }

    val isMetered = connectivityManager.isActiveNetworkMetered
    val format =
      if (isMetered) {
        availableFormats.maxByOrNull { fmt ->
          when (fmt.itag) {
            250 -> 300_000
            140 -> 250_000
            251 -> 150_000
            else -> if (fmt.bitrate <= 160_000) fmt.bitrate else fmt.bitrate / 2
          }
        }
      } else {
        availableFormats.maxByOrNull { fmt ->
          when (fmt.itag) {
            251 -> 500_000 + fmt.bitrate
            250 -> 300_000 + fmt.bitrate
            140 -> 200_000 + fmt.bitrate
            else -> fmt.bitrate + if (fmt.mimeType.startsWith("audio/webm")) 10240 else 0
          }
        }
      }

    if (format != null) {
      Timber.tag(logTag).d("Selected format: ${format.mimeType}, bitrate: ${format.bitrate}")
    } else {
      Timber.tag(logTag).d("No suitable audio format found")
    }

    return format
  }
  /**
   * Checks if the stream url returns a successful status.
   *
   * **The probe must mirror the request ExoPlayer actually issues.** `MusicService`'s resolver ends
   * with `.subrange(0, CHUNK_LENGTH)`, so the first media request is always `Range:
   * bytes=0-524287`. A Range-*less* probe is a different request, and googlevideo answers it with
   * **403 on every YouTube Music art track** (`- Topic` uploads — i.e. nearly everything this app
   * plays) while serving the ranged GET with 206. Measured:
   * ```
   * videoId       client   HEAD(noRange)  HEAD(Range0-512k)  GET(Range0-512k)
   * Rr1Cdli5nE8   IPADOS   403            206                206   "Like That"
   * phLb_SoPBlA   IPADOS   403            206                206   "Not Like Us"
   * dQw4w9WgXcQ   IPADOS   200            206                206   ordinary video
   * ```
   *
   * Ordinary videos answer 200, which is why a Range-less probe looks fine in casual testing and
   * fails systematically in production. Sending the Range makes a 403 here mean the stream really
   * is forbidden, which in turn makes rejecting it safe.
   *
   * Rules here:
   * - 2xx (200/206) → valid
   * - 405 → treat as valid (HEAD method refused outright; ExoPlayer will GET)
   * - 403/410 → invalid; move on to the next fallback client
   * - IOException (timeout/reset) → treat as valid; ExoPlayer has its own retry and killing the
   *   client here just cascades us down the fallback chain for no reason
   * - other HTTP codes (4xx/5xx) → invalid
   *
   * **The probe must also reach past the preview window.** IOS/IPADOS/old-ANDROID_VR URLs are
   * served only for a fixed prefix of roughly 1 MiB and 403 beyond it (see the
   * [STREAM_FALLBACK_CLIENTS] KDoc for the measured per-video caps). A probe that only asks for
   * `bytes=0-524287` sits entirely inside that window, so it returns 206 for a stream that is
   * guaranteed to die around 60 seconds in — it accepts precisely the URLs we need to reject.
   *
   * So when the format's `contentLength` is known we probe the **last byte of the file** instead: a
   * URL that will serve its final byte is not a truncated preview, and the check is independent of
   * where any particular cap happens to fall. We fall back to the first-chunk probe only when
   * `contentLength` is absent.
   *
   * Remaining known discrepancy: we send `Cookie` here and ExoPlayer does not.
   */
  private fun validateStatus(
    url: String,
    contentLength: Long? = null,
    label: String = ""
  ): Boolean {
    Timber.tag(logTag).d("Validating stream URL status")
    try {
      // Last byte when we know the size, else the first chunk ExoPlayer will ask for.
      val range =
        if (contentLength != null && contentLength > 0) {
          "bytes=${contentLength - 1}-${contentLength - 1}"
        } else {
          "bytes=0-${VALIDATION_CHUNK_LENGTH - 1}"
        }
      val requestBuilder = okhttp3.Request.Builder().head().url(url).addHeader("Range", range)
      val extraHeaders =
        neko.music.app.utils.InnerTubeXResolver.headersFor(url)
          ?: neko.music.app.utils.PlayerClient.forStreamUrl(url).mediaHeaders()
      for ((k, v) in extraHeaders) {
        requestBuilder.header(k, v)
      }

      YouTube.cookie?.let { cookie -> requestBuilder.addHeader("Cookie", cookie) }

      val response = httpClient.newCall(requestBuilder.build()).execute()
      response.close()
      val code = response.code
      val accepted = response.isSuccessful || code == 405
      when {
        !accepted ->
          Timber.tag(logTag)
            .w("Stream URL REJECTED: code=$code range=$range $label ${describeStreamUrl(url)}")
        !response.isSuccessful ->
          Timber.tag(logTag)
            .w("Stream URL accepted on non-2xx code=$code (HEAD refused) range=$range $label")
        else ->
          Timber.tag(logTag).d("Stream URL validation: code=$code range=$range accepted $label")
      }
      return accepted
    } catch (e: java.io.IOException) {
      // Network timeout / reset while HEAD-probing. The stream URL itself may still
      // be fine — let ExoPlayer attempt GET rather than burning a fallback client.
      Timber.tag(logTag).w(e, "Stream URL HEAD probe failed (IO); accepting optimistically")
      return true
    } catch (e: Exception) {
      Timber.tag(logTag).e(e, "Stream URL validation failed with exception")
      reportException(e)
    }
    return false
  }

  data class SignatureTimestampResult(val timestamp: Int?, val isAgeRestricted: Boolean)

  private suspend fun getSignatureTimestampOrNull(videoId: String): SignatureTimestampResult {
    Timber.tag(logTag).d("Getting signature timestamp for videoId: $videoId")
    val result = extractionMutex.withLock { NewPipeExtractor.getSignatureTimestamp(videoId) }
    return result.fold(
      onSuccess = { timestamp ->
        Timber.tag(logTag).d("Signature timestamp obtained: $timestamp")
        SignatureTimestampResult(timestamp, isAgeRestricted = false)
      },
      onFailure = { error ->
        val isAgeRestricted =
          error.message?.contains("age-restricted", ignoreCase = true) == true ||
            error.cause?.message?.contains("age-restricted", ignoreCase = true) == true
        if (isAgeRestricted) {
          Timber.tag(logTag).d("Age-restricted content detected from NewPipe")
          Timber.tag(TAG).i("Age-restricted detected early via NewPipe: videoId=$videoId")
        } else {
          Timber.tag(logTag).e(error, "Failed to get signature timestamp")
          reportException(error)
        }
        SignatureTimestampResult(null, isAgeRestricted)
      }
    )
  }

  private suspend fun findUrlOrNull(
    format: PlayerResponse.StreamingData.Format,
    videoId: String,
    playerResponse: PlayerResponse,
    skipNewPipe: Boolean = false
  ): Pair<String, Map<String, String>?>? {
    val engine = playbackEngine
    Timber.tag(logTag)
      .d(
        "Finding stream URL for format: ${format.mimeType}, videoId: $videoId, engine: $engine, skipNewPipe: $skipNewPipe"
      )

    // First check if format already has a URL
    if (!format.url.isNullOrEmpty()) {
      Timber.tag(logTag).d("Using URL from format directly")
      return format.url!! to null
    }

    // --- InnerTubeX Path ---
    try {
      val extracted = InnerTubeXResolver.extract(videoId, format.bitrate / 1000)
      if (extracted != null) {
        Timber.tag(logTag).d("Stream URL obtained via InnerTubeX (client: ${extracted.clientName})")
        return extracted.url to extracted.headers
      }
    } catch (e: Exception) {
      Timber.tag(logTag).e(e, "InnerTubeX extraction failed")
    }

    // --- PoToken / CipherDeobfuscator path ---
    val useCipher =
      engine == neko.music.app.constants.PlaybackEngine.POTOKEN ||
        engine == neko.music.app.constants.PlaybackEngine.AUTO
    if (useCipher) {
      val signatureCipher = format.signatureCipher ?: format.cipher
      if (!signatureCipher.isNullOrEmpty()) {
        Timber.tag(logTag)
          .d("Format has signatureCipher, using custom deobfuscation (engine=$engine)")
        try {
          val customDeobfuscatedUrl =
            CipherDeobfuscator.deobfuscateStreamUrl(signatureCipher, videoId)
          if (customDeobfuscatedUrl != null) {
            Timber.tag(logTag).d("Stream URL obtained via custom cipher deobfuscation")
            return customDeobfuscatedUrl to null
          }
        } catch (e: Exception) {
          Timber.tag(logTag).e(e, "Custom cipher deobfuscation failed")
        }
        Timber.tag(logTag).d("Custom cipher deobfuscation failed or returned null")
      }
    }

    // --- BravePipe / NewPipeExtractor path ---
    val useBravePipe =
      engine == neko.music.app.constants.PlaybackEngine.BRAVEPIPE ||
        engine == neko.music.app.constants.PlaybackEngine.AUTO
    if (useBravePipe) {
      if (skipNewPipe) {
        Timber.tag(logTag).d("Skipping NewPipe methods for age-restricted content")
      } else {
        // Try to get URL using NewPipeExtractor signature deobfuscation
        try {
          val deobfuscatedUrl =
            extractionMutex.withLock { NewPipeExtractor.getStreamUrl(format, videoId) }
          if (deobfuscatedUrl != null) {
            Timber.tag(logTag).d("Stream URL obtained via NewPipe deobfuscation")
            return deobfuscatedUrl to null
          }
        } catch (e: Exception) {
          Timber.tag(logTag).e(e, "NewPipe deobfuscation failed")
        }

        // Fallback: try to get URL from StreamInfo
        Timber.tag(logTag).d("Trying StreamInfo fallback for URL")
        try {
          val streamUrls = extractionMutex.withLock { YouTube.getNewPipeStreamUrls(videoId) }
          if (streamUrls.isNotEmpty()) {
            val streamUrl = streamUrls.find { it.first == format.itag }?.second
            if (streamUrl != null) {
              Timber.tag(logTag).d("Stream URL obtained from StreamInfo")
              return streamUrl to null
            }

            // If exact itag not found, try to find any audio stream
            val audioStream =
              streamUrls
                .find { urlPair ->
                  playerResponse.streamingData?.adaptiveFormats?.any {
                    it.itag == urlPair.first && it.isAudio
                  } == true
                }
                ?.second

            if (audioStream != null) {
              Timber.tag(logTag).d("Audio stream URL obtained from StreamInfo (different itag)")
              return audioStream to null
            }
          }
        } catch (e: Exception) {
          Timber.tag(logTag).e(e, "StreamInfo fallback failed")
        }
      }
    }

    // --- Emergency Piped API Fallback ---
    Timber.tag(logTag).d("Trying Emergency Piped API Fallback")
    try {
      val pipedUrl = "https://pipedapi.kavin.rocks/streams/$videoId"
      val request = okhttp3.Request.Builder().url(pipedUrl).build()
      httpClient.newCall(request).execute().use { response ->
        if (response.isSuccessful) {
          val body = response.body.string()
          val json = org.json.JSONObject(body)
          val audioStreams = json.optJSONArray("audioStreams")
          if (audioStreams != null && audioStreams.length() > 0) {
            var bestUrl: String? = null
            var bestBitrate = 0
            for (i in 0 until audioStreams.length()) {
              val stream = audioStreams.optJSONObject(i)
              if (stream != null) {
                val url = stream.optString("url").takeIf { it.isNotEmpty() }
                val bitrate = stream.optInt("bitrate", 0)
                if (url != null && bitrate > bestBitrate) {
                  bestBitrate = bitrate
                  bestUrl = url
                }
              }
            }
            if (bestUrl != null) {
              Timber.tag(logTag).d("Stream URL obtained via Emergency Piped API")
              return bestUrl to null
            }
          }
        }
      }
    } catch (e: Exception) {
      Timber.tag(logTag).e(e, "Piped API fallback failed")
    }

    Timber.tag(logTag).e("Failed to get stream URL")
    return null
  }

  fun forceRefreshForVideo(videoId: String) {
    Timber.tag(logTag).d("Force refreshing for videoId: $videoId")
    evictHotStream(videoId)
  }
}
