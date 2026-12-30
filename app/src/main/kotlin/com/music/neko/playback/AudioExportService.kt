package neko.music.app.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.music.innertube.YouTube
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import neko.music.app.R
import neko.music.app.constants.AudioQuality
import neko.music.app.constants.ExportProgressKey
import neko.music.app.constants.ExportedSongIdsKey
import neko.music.app.constants.ExportingSongIdsKey
import neko.music.app.db.MusicDatabase
import neko.music.app.di.DownloadCache
import neko.music.app.di.PlayerCache
import neko.music.app.utils.YTPlayerUtils
import neko.music.app.utils.YTPlayerUtils.PlaybackData
import neko.music.app.utils.dataStore
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

@AndroidEntryPoint
class AudioExportService : Service() {
  @Inject @DownloadCache lateinit var downloadCache: SimpleCache
  @Inject @PlayerCache lateinit var playerCache: SimpleCache
  @Inject lateinit var database: MusicDatabase
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .writeTimeout(30, TimeUnit.SECONDS)
      .proxy(YouTube.proxy)
      .proxyAuthenticator { _, response ->
        YouTube.proxyAuth?.let { auth ->
          response.request.newBuilder().header("Proxy-Authorization", auth).build()
        } ?: response.request
      }
      .build()
  private val exports = ExportTaskQueue(serviceScope, onIdle = ::finishExports)

  override fun onCreate() {
    super.onCreate()
    activeInstance = this
    DownloadPromptController.init(this)
    getSystemService<NotificationManager>()
      ?.createNotificationChannel(
        NotificationChannel(
          CHANNEL_ID,
          getString(R.string.export_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        )
      )
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_CANCEL_ALL) {
      cancelAllExports()
      return START_NOT_STICKY
    }
    val songTitle = intent?.getStringExtra(EXTRA_SONG_TITLE).orEmpty()
    promoteToForeground(songTitle)

    val songId = intent?.getStringExtra(EXTRA_SONG_ID)
    val targetDirectoryUri = intent?.getStringExtra(EXTRA_TARGET_DIRECTORY_URI)
    if (songId.isNullOrBlank() || targetDirectoryUri.isNullOrBlank()) {
      Timber.w(
        "AudioExportService missing required extras: songIdBlank=%s uriBlank=%s",
        songId.isNullOrBlank(),
        targetDirectoryUri.isNullOrBlank(),
      )
      if (exports.isIdle) stopSelf(startId)
      return START_NOT_STICKY
    }
    if (DownloadPromptController.isUserInitiatedRemoval(songId)) {
      Timber.d("Skipping export for user-removed songId=%s", songId)
      if (exports.isIdle) stopSelf(startId)
      return START_NOT_STICKY
    }
    val songArtist = intent.getStringExtra(EXTRA_SONG_ARTIST).orEmpty()
    val songAlbum = intent.getStringExtra(EXTRA_SONG_ALBUM).orEmpty()
    val artworkUrl = intent.getStringExtra(EXTRA_ARTWORK_URL).orEmpty()
    val subfolderName = intent.getStringExtra(EXTRA_SUBFOLDER_NAME)?.takeIf { it.isNotBlank() }
    val notifyPrompt = intent.getBooleanExtra(EXTRA_NOTIFY_PROMPT, true)

    exports.submit(key = "${songId}_${subfolderName.orEmpty()}", songId = songId) {
      exportSong(
        songId = songId,
        songTitle = songTitle,
        songArtist = songArtist,
        songAlbum = songAlbum,
        artworkUrl = artworkUrl,
        targetDirectoryUri = targetDirectoryUri,
        subfolderName = subfolderName,
        notifyPrompt = notifyPrompt,
      )
    }
    return START_NOT_STICKY
  }

  private fun promoteToForeground(songTitle: String) {
    val cancelIntent =
      PendingIntent.getService(
        this,
        0,
        Intent(this, AudioExportService::class.java).setAction(ACTION_CANCEL_ALL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val notification =
      NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.download)
        .setContentTitle(getString(R.string.downloading))
        .setContentText(songTitle.ifBlank { getString(R.string.exporting) })
        .setOngoing(true)
        .addAction(R.drawable.close, getString(R.string.cancel_exports), cancelIntent)
        .build()
    val foregroundServiceType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
      } else {
        0
      }
    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundServiceType)
  }

  private fun cancelExportsForSongs(songIds: Set<String>) {
    exports.cancelSongs(songIds)
    if (exports.isIdle) finishExports()
  }

  private fun cancelAllExports() {
    exports.cancelAll()
    httpClient.dispatcher.cancelAll()
    if (exports.isIdle) finishExports()
  }

  private suspend fun exportSong(
    songId: String,
    songTitle: String,
    songArtist: String,
    songAlbum: String,
    artworkUrl: String,
    targetDirectoryUri: String,
    subfolderName: String? = null,
    notifyPrompt: Boolean = true,
  ) {
    val safeTitle = sanitizeTitle(songTitle.ifBlank { songId })
    val safeSubfolder = subfolderName?.let { DownloadHelper.sanitizeFolderName(it) }?.takeIf { it.isNotBlank() }
    val displayTitle = songTitle.ifBlank { safeTitle }
    val uriScheme =
      runCatching { Uri.parse(targetDirectoryUri).scheme }.getOrNull().orEmpty().ifBlank { "unknown" }
    var stage = "init"

    if (DownloadPromptController.isUserInitiatedRemoval(songId)) {
      Timber.d("Export aborted before start (user-initiated removal) songId=%s", songId)
      return
    }

    val tempFiles = mutableListOf<File>()

    try {
      val tempSourceFile =
        File.createTempFile("export_source_", ".m4a", cacheDir).also(tempFiles::add)
      val tempArtworkFile =
        File.createTempFile("export_cover_", ".jpg", cacheDir).also(tempFiles::add)
      val tempMp3File = File.createTempFile("export_result_", ".mp3", cacheDir).also(tempFiles::add)
      addExportingSongId(songId)
      if (notifyPrompt) {
        DownloadPromptController.onSongDownloadStarted(songId = songId, songTitle = displayTitle)
      }
      stage = "read_cache_or_resolve"
      val dbSong =
        if (::database.isInitialized) {
          runCatching { database.song(songId).firstOrNull() }.getOrNull()
        } else {
          null
        }
      val dbFormat =
        if (::database.isInitialized) {
          runCatching { database.format(songId).firstOrNull() }.getOrNull()
        } else {
          null
        }
      val dbContentLength = dbFormat?.contentLength?.takeIf { it > 0L }

      val copiedFromCache =
        (if (::downloadCache.isInitialized) {
          copyCachedAudio(downloadCache, songId, dbContentLength, tempSourceFile) { percent ->
            updateExportProgress(songId, percent)
          }
        } else {
          false
        }) ||
          (if (::playerCache.isInitialized) {
            copyCachedAudio(playerCache, songId, dbContentLength, tempSourceFile) { percent ->
              updateExportProgress(songId, percent)
            }
          } else {
            false
          })

      if (copiedFromCache) {
        Timber.d("Export reusing cached audio bytes without re-download for songId=%s", songId)
      } else {
        stage = "resolve_playback"
        val connectivityManager =
          getSystemService<ConnectivityManager>() ?: error("No connectivity manager")
        val playbackData =
          YTPlayerUtils.playerResponseForPlayback(
              videoId = songId,
              audioQuality = AudioQuality.AUTO,
              connectivityManager = connectivityManager,
            )
            .getOrThrow()

        currentCoroutineContext().ensureActive()
        stage = "download_stream"
        downloadStream(playbackData, tempSourceFile) { percent ->
          updateExportProgress(songId, percent)
        }
      }

      stage = "fetch_metadata_and_artwork"
      val (year, artworkDownloaded) =
        coroutineScope {
          val yearDeferred = async {
            dbSong?.song?.year ?: withTimeoutOrNull(1_500L) { fetchSongYear(songId) }
          }
          val artDeferred = async {
            withTimeoutOrNull(2_500L) { downloadArtwork(artworkUrl, tempArtworkFile) } ?: false
          }
          yearDeferred.await() to artDeferred.await()
        }
      currentCoroutineContext().ensureActive()
      stage = "convert_to_mp3"
      convertToMp3(
        sourceFile = tempSourceFile,
        outputFile = tempMp3File,
        songTitle = songTitle,
        songArtist = songArtist,
        songAlbum = songAlbum,
        year = year,
        artworkFile = if (artworkDownloaded) tempArtworkFile else null,
      )
      currentCoroutineContext().ensureActive()
      if (DownloadPromptController.isUserInitiatedRemoval(songId)) {
        return
      }
      stage = "write_output"
      val exportedFileName =
        writeOutputFile(songId, safeTitle, targetDirectoryUri, safeSubfolder, tempMp3File)
      currentCoroutineContext().ensureActive()
      if (DownloadPromptController.isUserInitiatedRemoval(songId)) {
        return
      }
      stage = "record_exported"
      addExportedSongId(songId)
      if (safeSubfolder != null) {
        DownloadFolderManifest.recordPlaylistTrack(
          context = this,
          subfolderName = safeSubfolder,
          songId = songId,
          fileName = exportedFileName,
        )
      } else {
        DownloadFolderManifest.recordStandaloneTrack(
          context = this,
          songId = songId,
          fileName = exportedFileName,
        )
      }
      if (notifyPrompt) {
        DownloadPromptController.onSongExportCompleted(songId = songId, songTitle = displayTitle)
      }
    } catch (e: CancellationException) {
      Timber.w(
        e,
        "Export cancelled at stage=%s songId=%s title=%s uriScheme=%s subfolder=%s",
        stage,
        songId,
        displayTitle,
        uriScheme,
        safeSubfolder ?: "<root>",
      )
      if (notifyPrompt) {
        DownloadPromptController.onSongDownloadFailedOrCancelled(
          songId = songId,
          songTitle = displayTitle,
          cancelled = true,
        )
      }
      throw e
    } catch (e: Exception) {
      Timber.e(
        e,
        "Export failed at stage=%s songId=%s title=%s uriScheme=%s targetUri=%s subfolder=%s",
        stage,
        songId,
        displayTitle,
        uriScheme,
        targetDirectoryUri,
        safeSubfolder ?: "<root>",
      )
      DownloadPromptController.onSongDownloadFailedOrCancelled(
        songId = songId,
        songTitle = displayTitle,
        cancelled = false,
      )
    } finally {
      tempFiles.forEach(File::delete)
      withContext(NonCancellable) {
        clearExportProgress(songId)
        removeExportingSongId(songId)
      }
    }
  }

  private suspend fun fetchSongYear(songId: String): Int? =
    YouTube.getMediaInfo(songId).getOrNull()?.uploadDate?.let {
      Regex("(19|20)\\d{2}").find(it)?.value?.toIntOrNull()
    }

  private suspend fun downloadStream(
    playbackData: PlaybackData,
    destFile: File,
    onProgress: suspend (Int) -> Unit = {},
  ) {
    val formatLength = playbackData.format.contentLength?.takeIf { it > 0L }
    val streamUrl =
      if (formatLength != null && !playbackData.streamUrl.contains("range=")) {
        val separator = if (playbackData.streamUrl.contains('?')) '&' else '?'
        "${playbackData.streamUrl}${separator}range=0-$formatLength"
      } else {
        playbackData.streamUrl
      }
    val requestBuilder = Request.Builder().url(streamUrl)
    if (formatLength == null) {
      requestBuilder.header("Range", "bytes=0-")
    }
    ResolvedStream.from(playbackData).headers.forEach { (name, value) ->
      requestBuilder.header(name, value)
    }
    val request = requestBuilder.build()
    var knownTotalBytes: Long? = null
    var bytesWritten = 0L
    var lastReportedPercent = -1

    httpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) error("Stream request failed with ${response.code}")
      val body = response.body ?: error("No response body")
      knownTotalBytes = body.contentLength().takeIf { it > 0L } ?: formatLength
      val progressDenominator = knownTotalBytes ?: 4_000_000L
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      body.byteStream().use { input ->
        destFile.outputStream().use { output ->
          var read: Int
          while (input.read(buffer).also { read = it } != -1) {
            currentCoroutineContext().ensureActive()
            output.write(buffer, 0, read)
            bytesWritten += read
            val percent = ((bytesWritten * 100) / progressDenominator).toInt().coerceIn(0, 99)
            if (percent >= lastReportedPercent + 2) {
              lastReportedPercent = percent
              onProgress(percent)
            }
          }
          output.flush()
        }
      }
    }
    if (bytesWritten <= 0L) {
      error("Incomplete export source: 0 bytes written")
    }
    knownTotalBytes?.let { expected ->
      if (bytesWritten < expected) {
        error("Incomplete export source: wrote $bytesWritten of $expected bytes")
      }
    }
  }

  private fun downloadArtwork(artworkUrl: String, destFile: File): Boolean {
    if (artworkUrl.isBlank()) return false
    return runCatching {
      httpClient.newCall(Request.Builder().url(artworkUrl).build()).execute().use { response ->
        if (!response.isSuccessful) return@use
        response.body?.byteStream()?.use { input ->
          destFile.outputStream().use { output ->
            input.copyTo(output)
            output.flush()
          }
        }
      }
    }
      .isSuccess && destFile.length() > 0L
  }

  private suspend fun convertToMp3(
    sourceFile: File,
    outputFile: File,
    songTitle: String,
    songArtist: String,
    songAlbum: String,
    year: Int?,
    artworkFile: File?,
  ) {
    val args =
      buildFfmpegArguments(
        inputPath = sourceFile.absolutePath,
        outputPath = outputFile.absolutePath,
        title = songTitle,
        artist = songArtist,
        album = songAlbum,
        year = year,
        coverPath = artworkFile?.absolutePath,
      )
    suspendCancellableCoroutine<Unit> { continuation ->
      val session =
        FFmpegKit.executeWithArgumentsAsync(args) { completed ->
          if (!continuation.isActive) return@executeWithArgumentsAsync
          val returnCode = completed.returnCode
          if (returnCode != null && ReturnCode.isSuccess(returnCode) && outputFile.length() > 0L) {
            continuation.resume(Unit)
          } else {
            continuation.resumeWithException(
              IllegalStateException("FFmpeg export failed: ${completed.output}")
            )
          }
        }
      continuation.invokeOnCancellation { FFmpegKit.cancel(session.sessionId) }
    }
  }

  private suspend fun writeOutputFile(
    songId: String,
    safeTitle: String,
    targetDirectoryUri: String,
    subfolderName: String?,
    sourceFile: File,
  ): String =
    DownloadHelper.writeAndVerifyExportFile(
      context = this,
      songId = songId,
      safeTitle = safeTitle,
      targetDirectoryUri = targetDirectoryUri,
      subfolderName = subfolderName,
      sourceFile = sourceFile,
      copyFn = ::copyExport,
    )

  private suspend fun copyExport(sourceFile: File, output: OutputStream): Long {
    var totalBytes = 0L
    sourceFile.inputStream().use { input ->
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read == -1) break
        output.write(buffer, 0, read)
        totalBytes += read
      }
      output.flush()
    }
    return totalBytes
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun finishExports() {
    serviceScope.launch(NonCancellable) {
      try {
        dataStore.edit { preferences ->
          if (exports.isIdle) {
            preferences.remove(ExportingSongIdsKey)
            preferences.remove(ExportProgressKey)
          }
        }
      } catch (e: Exception) {
        Timber.e(e, "Unable to clear export state")
      } finally {
        withContext(Dispatchers.Main.immediate) {
          if (exports.isIdle) stopSelf()
        }
      }
    }
  }

  override fun onTimeout(startId: Int, fgsType: Int) {
    exports.cancelAll()
    httpClient.dispatcher.cancelAll()
    stopSelf()
  }

  override fun onDestroy() {
    if (activeInstance === this) {
      activeInstance = null
    }
    exports.cancelAll()
    httpClient.dispatcher.cancelAll()
    serviceScope.cancel()
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    super.onDestroy()
  }

  private suspend fun addExportedSongId(songId: String) {
    dataStore.edit { preferences ->
      val current =
        preferences[ExportedSongIdsKey]
          .orEmpty()
          .split(',')
          .map { it.trim() }
          .filter { it.isNotBlank() }
      val updated = listOf(songId) + current.filterNot { it == songId }
      preferences[ExportedSongIdsKey] = updated.take(1000).joinToString(",")
    }
  }

  private suspend fun addExportingSongId(songId: String) {
    dataStore.edit { preferences ->
      val current =
        preferences[ExportingSongIdsKey]
          .orEmpty()
          .split(',')
          .map { it.trim() }
          .filter { it.isNotBlank() }
      val updated = listOf(songId) + current.filterNot { it == songId }
      preferences[ExportingSongIdsKey] = updated.take(1000).joinToString(",")
    }
  }

  private suspend fun removeExportingSongId(songId: String) {
    dataStore.edit { preferences ->
      val current =
        preferences[ExportingSongIdsKey]
          .orEmpty()
          .split(',')
          .map { it.trim() }
          .filter { it.isNotBlank() }
      preferences[ExportingSongIdsKey] = current.filterNot { it == songId }.joinToString(",")
    }
  }

  private suspend fun updateExportProgress(songId: String, percent: Int) {
    dataStore.edit { preferences ->
      val current =
        preferences[ExportProgressKey]
          .orEmpty()
          .split(',')
          .filter { it.isNotBlank() }
          .associate {
            val parts = it.split(':')
            parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
          }
          .toMutableMap()
      current[songId] = percent
      preferences[ExportProgressKey] = current.map { "${it.key}:${it.value}" }.joinToString(",")
    }
  }

  private suspend fun clearExportProgress(songId: String) {
    dataStore.edit { preferences ->
      val current =
        preferences[ExportProgressKey]
          .orEmpty()
          .split(',')
          .filter { it.isNotBlank() }
          .associate {
            val parts = it.split(':')
            parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
          }
          .toMutableMap()
      current.remove(songId)
      preferences[ExportProgressKey] = current.map { "${it.key}:${it.value}" }.joinToString(",")
    }
  }

  companion object {
    private const val CHANNEL_ID = "music_export"
    private const val NOTIFICATION_ID = 889
    private const val ACTION_CANCEL_ALL = "neko.music.app.CANCEL_EXPORTS"
    private const val EXTRA_SONG_ID = "extra_song_id"
    private const val EXTRA_SONG_TITLE = "extra_song_title"
    private const val EXTRA_SONG_ARTIST = "extra_song_artist"
    private const val EXTRA_SONG_ALBUM = "extra_song_album"
    private const val EXTRA_ARTWORK_URL = "extra_artwork_url"
    private const val EXTRA_TARGET_DIRECTORY_URI = "extra_target_directory_uri"
    private const val EXTRA_SUBFOLDER_NAME = "extra_subfolder_name"
    private const val EXTRA_NOTIFY_PROMPT = "extra_notify_prompt"

    @Volatile private var activeInstance: AudioExportService? = null

    fun cancelAll(context: Context) {
      activeInstance?.cancelAllExports()
      if (activeInstance != null) {
        runCatching {
          context.startService(
            Intent(context, AudioExportService::class.java).setAction(ACTION_CANCEL_ALL)
          )
        }
      }
    }

    fun cancelSongs(songIds: Collection<String>) {
      val ids = songIds.toSet()
      if (ids.isEmpty()) return
      activeInstance?.cancelExportsForSongs(ids)
    }

    fun isActivelyExporting(songId: String, subfolderName: String?): Boolean {
      val key = "${songId}_${subfolderName.orEmpty()}"
      return activeInstance?.exports?.containsKey(key) == true
    }

    fun start(
      context: Context,
      songId: String,
      songTitle: String,
      songArtist: String,
      songAlbum: String,
      artworkUrl: String,
      targetDirectoryUri: String,
      subfolderName: String? = null,
      notifyPrompt: Boolean = true,
    ) {
      if (notifyPrompt) {
        DownloadPromptController.clearUserInitiatedRemoval(songId)
      }
      val intent =
        Intent(context, AudioExportService::class.java).apply {
          putExtra(EXTRA_SONG_ID, songId)
          putExtra(EXTRA_SONG_TITLE, songTitle)
          putExtra(EXTRA_SONG_ARTIST, songArtist)
          putExtra(EXTRA_SONG_ALBUM, songAlbum)
          putExtra(EXTRA_ARTWORK_URL, artworkUrl)
          putExtra(EXTRA_TARGET_DIRECTORY_URI, targetDirectoryUri)
          putExtra(EXTRA_NOTIFY_PROMPT, notifyPrompt)
          if (!subfolderName.isNullOrBlank()) {
            putExtra(EXTRA_SUBFOLDER_NAME, subfolderName)
          }
        }
      val uriScheme =
        runCatching { Uri.parse(targetDirectoryUri).scheme }.getOrNull().orEmpty().ifBlank { "unknown" }
      Timber.d(
        "Starting AudioExportService songId=%s title=%s scheme=%s subfolder=%s notifyPrompt=%s",
        songId,
        songTitle,
        uriScheme,
        subfolderName ?: "<root>",
        notifyPrompt,
      )
      try {
        ContextCompat.startForegroundService(context, intent)
      } catch (e: IllegalStateException) {
        Timber.e(
          e,
          "Failed to start AudioExportService in foreground songId=%s title=%s scheme=%s",
          songId,
          songTitle,
          uriScheme,
        )
        DownloadPromptController.onSongDownloadFailedOrCancelled(
          songId = songId,
          songTitle = songTitle.ifBlank { songId },
          cancelled = false,
        )
      }
    }

    internal suspend fun copyCachedAudio(
      cache: SimpleCache,
      songId: String,
      dbContentLength: Long?,
      destFile: File,
      onProgress: suspend (Int) -> Unit = {},
    ): Boolean {
      val metaLength =
        ContentMetadata.getContentLength(cache.getContentMetadata(songId))
          .takeIf { it > 0L && it != C.LENGTH_UNSET.toLong() }
      val expectedLength = metaLength ?: dbContentLength?.takeIf { it > 0L } ?: return false
      if (!cache.isCached(songId, 0L, expectedLength)) {
        return false
      }
      val cacheDataSource =
        CacheDataSource.Factory()
          .setCache(cache)
          .setUpstreamDataSourceFactory(null)
          .setCacheWriteDataSinkFactory(null)
          .createDataSource()
      val dataSpec =
        DataSpec.Builder()
          .setUri(songId.toUri())
          .setKey(songId)
          .setPosition(0L)
          .setLength(expectedLength)
          .build()
      var bytesWritten = 0L
      var lastReportedPercent = -1
      try {
        cacheDataSource.open(dataSpec)
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        destFile.outputStream().use { output ->
          while (true) {
            currentCoroutineContext().ensureActive()
            val read = cacheDataSource.read(buffer, 0, buffer.size)
            if (read == C.RESULT_END_OF_INPUT) break
            if (read > 0) {
              output.write(buffer, 0, read)
              bytesWritten += read
              val percent = ((bytesWritten * 100) / expectedLength).toInt().coerceIn(0, 99)
              if (percent >= lastReportedPercent + 10) {
                lastReportedPercent = percent
                onProgress(percent)
              }
            }
          }
          output.flush()
        }
      } finally {
        runCatching { cacheDataSource.close() }
      }
      return bytesWritten == expectedLength
    }

    private fun sanitizeTitle(title: String): String =
      title.replace(Regex("[\\\\/:*?\"<>|]"), "_").replace(Regex("\\s+"), " ").trim().ifBlank {
        "song_${System.currentTimeMillis()}"
      }

    private fun buildFfmpegArguments(
      inputPath: String,
      outputPath: String,
      title: String,
      artist: String,
      album: String,
      year: Int?,
      coverPath: String?,
    ): Array<String> {
      val args = mutableListOf("-y", "-i", inputPath)
      if (coverPath != null) {
        args.addAll(
          listOf(
            "-i",
            coverPath,
            "-map",
            "0:a",
            "-map",
            "1:v",
            "-c:v",
            "mjpeg",
            "-disposition:v",
            "attached_pic",
          )
        )
      }
      args.addAll(listOf("-c:a", "libmp3lame", "-b:a", "320k", "-id3v2_version", "3"))
      args.addAll(
        listOf(
          "-metadata",
          "title=$title",
          "-metadata",
          "artist=$artist",
          "-metadata",
          "album=$album",
        )
      )
      if (year != null) {
        args.addAll(listOf("-metadata", "date=$year", "-metadata", "year=$year"))
      }
      if (coverPath != null) {
        args.addAll(
          listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)")
        )
      }
      args.add(outputPath)
      return args.toTypedArray()
    }
  }
}
