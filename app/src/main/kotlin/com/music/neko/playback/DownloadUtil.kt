package neko.music.app.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.core.content.getSystemService
import androidx.datastore.preferences.core.edit
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.scheduler.Requirements
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.music.innertube.YouTube
import com.music.innertube.models.IpVersion
import dagger.hilt.android.qualifiers.ApplicationContext
import neko.music.app.constants.AudioQuality
import neko.music.app.constants.AutoBackupDirectoryUriKey
import neko.music.app.constants.DownloadOnWifiOnlyKey
import neko.music.app.constants.DownloadQuality
import neko.music.app.constants.DownloadQualityKey
import neko.music.app.constants.DownloadWithMetadataKey
import neko.music.app.constants.ExportDirectoryUriKey
import neko.music.app.constants.ExportedSongIdsKey
import neko.music.app.constants.ExportingSongIdsKey
import neko.music.app.constants.IpVersionKey
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.FormatEntity
import neko.music.app.db.entities.LyricsEntity
import neko.music.app.db.entities.SongEntity
import neko.music.app.di.DownloadCache
import neko.music.app.di.PlayerCache
import neko.music.app.lyrics.LyricsProviderRegistry
import neko.music.app.lyrics.LyricsUtils
import neko.music.app.ui.utils.resize
import neko.music.app.utils.YTPlayerUtils
import neko.music.app.utils.dataStore
import neko.music.app.utils.enumPreference
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Dns
import okhttp3.OkHttpClient
import timber.log.Timber

@Singleton
class DownloadUtil
@Inject
constructor(
  @ApplicationContext context: Context,
  val database: MusicDatabase,
  val databaseProvider: DatabaseProvider,
  @DownloadCache val downloadCache: SimpleCache,
  @PlayerCache val playerCache: SimpleCache,
) {
  private val appContext = context.applicationContext
  private val reconcileMutex = Mutex()
  private val connectivityManager = context.getSystemService<ConnectivityManager>()!!
  private val downloadQuality by
    enumPreference(
      context,
      DownloadQualityKey,
      DownloadQuality.YOUTUBE
    )
  private val ipVersion by enumPreference(context, IpVersionKey, IpVersion.AUTO)
  private val songUrlCache = ConcurrentHashMap<String, ResolvedStream>()

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val completedExportDispatched = ConcurrentHashMap.newKeySet<String>()
  private val playlistFoldersBySongId = ConcurrentHashMap<String, String>()
  private val inFlightDownloads = ConcurrentHashMap.newKeySet<String>()

  fun registerPlaylistDownload(songId: String, subfolderName: String) {
    val sanitized = DownloadHelper.sanitizeFolderName(subfolderName)
    if (sanitized.isNotBlank()) {
      playlistFoldersBySongId[songId] = sanitized
    }
  }

  val downloads = MutableStateFlow<Map<String, Download>>(emptyMap())

  private val dataSourceFactory: androidx.media3.datasource.DataSource.Factory =
    ResolvingDataSource.Factory(
      ChunkingDataSourceFactory(
        // Read already-streamed bytes from playerCache instead of re-downloading them:
        // a song played before being downloaded would otherwise be fetched twice.
        CacheDataSource.Factory()
          .setCache(playerCache)
          .setUpstreamDataSourceFactory(
            OkHttpDataSource.Factory(
              OkHttpClient.Builder()
                .dns(
                  object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> {
                      val addresses = Dns.SYSTEM.lookup(hostname)
                      return when (this@DownloadUtil.ipVersion) {
                        IpVersion.IPV4 ->
                          addresses.filter { it is Inet4Address }.ifEmpty { addresses }
                        IpVersion.IPV6 ->
                          addresses.filter { it is Inet6Address }.ifEmpty { addresses }
                        IpVersion.AUTO -> addresses
                      }
                    }
                  }
                )
                .proxy(YouTube.proxy)
                .proxyAuthenticator { _, response ->
                  YouTube.proxyAuth?.let { auth ->
                    response.request.newBuilder().header("Proxy-Authorization", auth).build()
                  } ?: response.request
                }
                .build(),
            )
          )
          .setCacheWriteDataSinkFactory(null)
          .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
      )
    ) { dataSpec ->
      // If this is a Canvas request (e.g., Apple Music or Tidal), bypass YouTube resolution!
      if (
        dataSpec.uri.toString().contains("apple.com") ||
          dataSpec.uri.toString().contains("music.apple") ||
          dataSpec.uri.toString().contains(".m3u8") ||
          dataSpec.uri.toString().contains(".mp4") ||
          dataSpec.key?.endsWith("_canvas") == true
      ) {
        return@Factory dataSpec
      }

      val mediaId = dataSpec.key ?: error("No media id")

      songUrlCache["${mediaId}_${downloadQuality.name}"]
        ?.takeIf { it.expiresAtMs > System.currentTimeMillis() }
        ?.let {
          return@Factory it.resolve(dataSpec)
        }

      val playbackData =
        runBlocking(Dispatchers.IO) {
            YTPlayerUtils.playerResponseForPlayback(
              videoId = mediaId,
              audioQuality = AudioQuality.AUTO,
              connectivityManager = connectivityManager
            )
          }
          .getOrThrow()
      val format = playbackData.format

      database.query {
        upsert(
          FormatEntity(
            id = mediaId,
            itag = format.itag,
            mimeType = format.mimeType.split(";")[0],
            codecs =
              format.mimeType.split("codecs=").getOrNull(1)?.removeSurrounding("\"") ?: "opus",
            bitrate = format.bitrate,
            sampleRate = format.audioSampleRate,
            contentLength = format.contentLength ?: 0L,
            loudnessDb = playbackData.audioConfig?.loudnessDb,
            perceptualLoudnessDb = playbackData.audioConfig?.perceptualLoudnessDb,
            playbackUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl
          ),
        )

        val now = LocalDateTime.now()
        val existingSongInfo = getSongByIdBlocking(mediaId)
        val existing = existingSongInfo?.song

        val downloadMetadata = runBlocking {
          context.dataStore.data.first()[DownloadWithMetadataKey] ?: true
        }
        if (downloadMetadata) {
          scope.launch(Dispatchers.IO) {
            try {
              val title = existingSongInfo?.title ?: playbackData.videoDetails?.title ?: ""
              val artist =
                existingSongInfo?.artists?.joinToString { it.name }
                  ?: playbackData.videoDetails?.author
                  ?: ""
              val albumName = existingSongInfo?.album?.title ?: title
              val duration = playbackData.videoDetails?.lengthSeconds?.toIntOrNull() ?: 0

              // 2. Fetch Lyrics
              val providers =
                LyricsProviderRegistry.getDefaultProviderOrder().mapNotNull {
                  LyricsProviderRegistry.getProviderByName(it)
                }
              var foundLyrics: String? = null
              var foundProvider: String? = null

              for (provider in providers) {
                if (!provider.isEnabled(context)) continue
                val res = provider.getLyrics(mediaId, title, artist, duration, null).getOrNull()
                if (res != null && res != LyricsEntity.LYRICS_NOT_FOUND && res.isNotBlank()) {
                  foundLyrics = res
                  foundProvider = provider.name
                  if (LyricsUtils.hasSyncedLyrics(res)) {
                    break // Synced lyrics, stop searching
                  }
                }
              }
              if (foundLyrics != null && foundProvider != null) {
                database.query {
                  upsert(LyricsEntity(id = mediaId, lyrics = foundLyrics, provider = foundProvider))
                }
              }
            } catch (e: Exception) {
              e.printStackTrace()
            }
          }
        }

        val updatedSong =
          if (existing != null) {
            existing.copy(
              thumbnailUrl =
                existing.thumbnailUrl
                  ?: playbackData.videoDetails
                    ?.thumbnail
                    ?.thumbnails
                    ?.lastOrNull()
                    ?.url
                    ?.resize(1200, 1200)
            )
          } else {
            SongEntity(
              id = mediaId,
              title = playbackData.videoDetails?.title ?: "Unknown",
              duration = playbackData.videoDetails?.lengthSeconds?.toIntOrNull() ?: 0,
              thumbnailUrl =
                playbackData.videoDetails
                  ?.thumbnail
                  ?.thumbnails
                  ?.lastOrNull()
                  ?.url
                  ?.resize(1200, 1200),
              dateDownload = null,
              isDownloaded = false
            )
          }

        upsert(updatedSong)

        updatedSong.thumbnailUrl?.let { url ->
          val request =
            ImageRequest.Builder(context)
              .data(url)
              .memoryCachePolicy(CachePolicy.ENABLED)
              .diskCachePolicy(CachePolicy.ENABLED)
              .build()
          SingletonImageLoader.get(context).enqueue(request)
        }
      }

      val stream = ResolvedStream.from(playbackData)
      songUrlCache["${mediaId}_${downloadQuality.name}"] = stream
      stream.resolve(dataSpec)
    }

  val downloadNotificationHelper =
    DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)

  @OptIn(DelicateCoroutinesApi::class)
  val downloadManager: DownloadManager =
    DownloadManager(
        context,
        databaseProvider,
        downloadCache,
        dataSourceFactory,
        Executors.newFixedThreadPool(3)
      )
      .apply {
        maxParallelDownloads = 3
        addListener(
          object : DownloadManager.Listener {
            override fun onDownloadChanged(
              downloadManager: DownloadManager,
              download: Download,
              finalException: Exception?,
            ) {
              downloads.update { map ->
                map.toMutableMap().apply { set(download.request.id, download) }
              }

              val title =
                runCatching { androidx.media3.common.util.Util.fromUtf8Bytes(download.request.data) }
                  .getOrNull()
                  ?.takeIf { it.isNotBlank() }
                  ?: "Unknown"

              when (download.state) {
                Download.STATE_QUEUED,
                Download.STATE_DOWNLOADING -> {
                  inFlightDownloads.add(download.request.id)
                  DownloadPromptController.clearUserInitiatedRemoval(download.request.id)
                  completedExportDispatched.removeAll { it.startsWith("${download.request.id}|") }
                  DownloadPromptController.onSongDownloadStarted(
                    songId = download.request.id,
                    songTitle = title,
                  )
                }
                else -> Unit
              }

              scope.launch {
                when (download.state) {
                  Download.STATE_COMPLETED -> {
                    inFlightDownloads.remove(download.request.id)
                    val timestamp = if (download.updateTimeMs > 0) download.updateTimeMs else System.currentTimeMillis()
                    val downloadDate = LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), ZoneOffset.UTC)
                    database.withTransaction {
                      val rowId =
                        insert(
                          SongEntity(
                            id = download.request.id,
                            title = title,
                            dateDownload = downloadDate,
                            isDownloaded = true
                          )
                        )
                      if (rowId == -1L) {
                        updateDownloadedInfo(download.request.id, true, downloadDate)
                      }
                    }

                    val playlistFolder = playlistFoldersBySongId.remove(download.request.id)
                    val dispatchKey = "${download.request.id}|${playlistFolder.orEmpty()}"
                    // If the user configured a storage folder, verify physical export presence and
                    // save an MP3 copy into downloads/ (or downloads/<playlist>/).
                    if (completedExportDispatched.add(dispatchKey)) {
                      val prefs = context.dataStore.data.first()
                      val savedExportUri = prefs[ExportDirectoryUriKey].orEmpty()
                      val savedAutoBackupUri = prefs[AutoBackupDirectoryUriKey].orEmpty()
                      val targetDirectoryUri = DownloadHelper.resolveStorageDirectoryUri(prefs)
                      var willExportToStorage = false
                      if (targetDirectoryUri.isNotBlank()) {
                        val parsedTargetUri = Uri.parse(targetDirectoryUri)
                        val targetScheme = parsedTargetUri.scheme.orEmpty().ifBlank { "unknown" }
                        if (targetScheme != "file") {
                          val persistedPerm =
                            runCatching { appContext.contentResolver.persistedUriPermissions }
                              .getOrNull()
                              ?.firstOrNull { it.uri == parsedTargetUri }
                          Timber.d(
                            "Export target check songId=%s scheme=%s fromExportKey=%s fromBackupKey=%s persistedRead=%s persistedWrite=%s",
                            download.request.id,
                            targetScheme,
                            savedExportUri.isNotBlank(),
                            savedAutoBackupUri.isNotBlank(),
                            persistedPerm?.isReadPermission,
                            persistedPerm?.isWritePermission,
                          )
                        } else {
                          Timber.d(
                            "Export target check songId=%s scheme=%s fromExportKey=%s fromBackupKey=%s",
                            download.request.id,
                            targetScheme,
                            savedExportUri.isNotBlank(),
                            savedAutoBackupUri.isNotBlank(),
                          )
                        }

                        val dbSong = runCatching { database.song(download.request.id).first() }.getOrNull()
                        val resolvedTitle = dbSong?.song?.title?.takeIf { it.isNotBlank() } ?: title
                        val activelyExporting =
                          AudioExportService.isActivelyExporting(download.request.id, playlistFolder)
                        val alreadyOnDisk =
                          if (playlistFolder != null) {
                            DownloadHelper.isSongSavedInSubfolder(
                              context = appContext,
                              targetDirectoryUri = targetDirectoryUri,
                              subfolderName = playlistFolder,
                              songId = download.request.id,
                              songTitle = resolvedTitle,
                            )
                          } else {
                            DownloadHelper.isSongSavedInDownloadsRoot(
                              context = appContext,
                              targetDirectoryUri = targetDirectoryUri,
                              songId = download.request.id,
                              songTitle = resolvedTitle,
                            )
                          }
                        val userRemoved = DownloadPromptController.isUserInitiatedRemoval(download.request.id)
                        if (!activelyExporting && !alreadyOnDisk && !userRemoved) {
                          willExportToStorage = true
                          val resolvedArtist = dbSong?.artists?.joinToString(", ") { it.name }.orEmpty()
                          val resolvedAlbum = dbSong?.album?.title ?: dbSong?.song?.albumName.orEmpty()
                          val resolvedThumb = dbSong?.song?.thumbnailUrl.orEmpty()
                          AudioExportService.start(
                            context = context,
                            songId = download.request.id,
                            songTitle = resolvedTitle,
                            songArtist = resolvedArtist,
                            songAlbum = resolvedAlbum,
                            artworkUrl = resolvedThumb,
                            targetDirectoryUri = targetDirectoryUri,
                            subfolderName = playlistFolder,
                            notifyPrompt = true,
                          )
                        } else {
                          willExportToStorage = activelyExporting && !userRemoved
                          Timber.d(
                            "Skipping AudioExportService dispatch songId=%s activelyExporting=%s alreadyOnDisk=%s userRemoved=%s",
                            download.request.id,
                            activelyExporting,
                            alreadyOnDisk,
                            userRemoved,
                          )
                        }
                      } else {
                        Timber.d(
                          "No export directory URI configured; skipping export for songId=%s",
                          download.request.id,
                        )
                      }
                      DownloadPromptController.onSongExoDownloadCompleted(
                        songId = download.request.id,
                        songTitle = title,
                        willExportToStorage = willExportToStorage,
                      )
                    }
                  }
                  Download.STATE_FAILED -> {
                    inFlightDownloads.remove(download.request.id)
                    playlistFoldersBySongId.remove(download.request.id)
                    completedExportDispatched.removeAll { it.startsWith("${download.request.id}|") }
                    database.updateDownloadedInfo(download.request.id, false, null)
                    DownloadPromptController.onSongDownloadFailedOrCancelled(
                      songId = download.request.id,
                      songTitle = title,
                      cancelled = false,
                    )
                  }
                  Download.STATE_REMOVING -> {
                    val wasInFlight = inFlightDownloads.remove(download.request.id)
                    playlistFoldersBySongId.remove(download.request.id)
                    completedExportDispatched.removeAll { it.startsWith("${download.request.id}|") }
                    database.updateDownloadedInfo(download.request.id, false, null)
                    if (wasInFlight && !DownloadPromptController.isUserInitiatedRemoval(download.request.id)) {
                      DownloadPromptController.onSongDownloadFailedOrCancelled(
                        songId = download.request.id,
                        songTitle = title,
                        cancelled = true,
                      )
                    }
                  }
                  else -> {}
                }
              }
            }

            override fun onDownloadRemoved(
              downloadManager: DownloadManager,
              download: Download,
            ) {
              val title =
                runCatching { androidx.media3.common.util.Util.fromUtf8Bytes(download.request.data) }
                  .getOrNull()
                  ?.takeIf { it.isNotBlank() }
                  ?: "Unknown"
              val wasInFlight = inFlightDownloads.remove(download.request.id)
              val wasUserRemoval = DownloadPromptController.isUserInitiatedRemoval(download.request.id)
              playlistFoldersBySongId.remove(download.request.id)
              completedExportDispatched.removeAll { it.startsWith("${download.request.id}|") }
              downloads.update { map ->
                map.toMutableMap().apply { remove(download.request.id) }
              }
              if (wasInFlight && !wasUserRemoval) {
                DownloadPromptController.onSongDownloadFailedOrCancelled(
                  songId = download.request.id,
                  songTitle = title,
                  cancelled = true,
                )
              }
              scope.launch {
                DownloadFolderManifest.removeSongRecord(appContext, download.request.id)
                database.updateDownloadedInfo(download.request.id, false, null)
                context.dataStore.edit { prefs ->
                  val updated =
                    prefs[ExportedSongIdsKey]
                      .orEmpty()
                      .split(',')
                      .map { it.trim() }
                      .filter { it.isNotBlank() && it != download.request.id }
                  prefs[ExportedSongIdsKey] = updated.joinToString(",")
                }
              }
            }
          }
        )
      }

  init {
    DownloadPromptController.init(appContext)
    val result = mutableMapOf<String, Download>()
    downloadManager.downloadIndex.getDownloads().use { cursor ->
      while (cursor.moveToNext()) {
        result[cursor.download.request.id] = cursor.download
      }
    }
    downloads.value = result

    scope.launch(Dispatchers.IO) {
      result.values.forEach { download ->
        if (download.state == Download.STATE_COMPLETED) {
          val timestamp = if (download.updateTimeMs > 0) download.updateTimeMs else System.currentTimeMillis()
          val downloadDate = LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), ZoneOffset.UTC)
          val title = runCatching { androidx.media3.common.util.Util.fromUtf8Bytes(download.request.data) }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
          database.withTransaction {
            val rowId =
              insert(
                SongEntity(
                  id = download.request.id,
                  title = title,
                  dateDownload = downloadDate,
                  isDownloaded = true
                )
              )
            if (rowId == -1L) {
              updateDownloadedInfo(download.request.id, true, downloadDate)
            }
          }
        }
      }
    }

    // Wi-Fi-only downloads: DownloadManager pauses queued downloads whenever the
    // active requirements aren't met, so flipping this pref mid-download stops it
    // on mobile data without losing progress.
    scope.launch {
      context.dataStore.data
        .map { it[DownloadOnWifiOnlyKey] ?: false }
        .distinctUntilChanged()
        .collectLatest { wifiOnly ->
          downloadManager.requirements =
            Requirements(if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
        }
    }
  }

  fun getDownload(songId: String): Flow<Download?> = downloads.map { it[songId] }

  /**
   * Reconciles external downloads in the user's storage folder (`downloads/`). When a playlist
   * folder or track file was manually deleted via a file manager, removes its in-app download
   * entries so the UI automatically switches back to showing the Download button.
   */
  suspend fun reconcileExternalDownloads() =
    reconcileMutex.withLock {
      val prefs = runCatching { appContext.dataStore.data.first() }.getOrNull() ?: return@withLock
      val targetDirectoryUri = DownloadHelper.resolveStorageDirectoryUri(prefs)
      if (targetDirectoryUri.isBlank()) return@withLock

      val deletedIds =
        DownloadFolderManifest.findDeletedExternalDownloads(appContext, targetDirectoryUri)
      if (deletedIds.isEmpty()) return@withLock

      DownloadPromptController.markUserInitiatedRemoval(deletedIds)
      AudioExportService.cancelSongs(deletedIds)
      downloads.update { current ->
        current.toMutableMap().apply { deletedIds.forEach { remove(it) } }
      }
      deletedIds.forEach { songId ->
        playlistFoldersBySongId.remove(songId)
        completedExportDispatched.removeAll { it.startsWith("$songId|") }
        database.updateDownloadedInfo(songId, false, null)
        runCatching {
          androidx.media3.exoplayer.offline.DownloadService.sendRemoveDownload(
            appContext,
            ExoDownloadService::class.java,
            songId,
            false,
          )
        }
      }
      appContext.dataStore.edit { mutablePrefs ->
        val updated =
          mutablePrefs[ExportedSongIdsKey]
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() && it !in deletedIds }
        mutablePrefs[ExportedSongIdsKey] = updated.joinToString(",")
      }
    }

  fun release() {
    scope.cancel()
  }

  companion object {
    /**
     * Computes the aggregated download state for a collection of song IDs.
     * - [Download.STATE_COMPLETED] if all songs are completed.
     * - [Download.STATE_DOWNLOADING] if at least one song is currently queued or downloading.
     * - [Download.STATE_STOPPED] otherwise (idle, stopped, or empty).
     */
    fun computeDownloadState(
      songIds: Collection<String>?,
      downloads: Map<String, Download>,
    ): Int {
      if (songIds.isNullOrEmpty()) return Download.STATE_STOPPED
      return if (songIds.all { downloads[it]?.state == Download.STATE_COMPLETED }) {
        Download.STATE_COMPLETED
      } else if (
        songIds.any {
          downloads[it]?.state == Download.STATE_QUEUED ||
            downloads[it]?.state == Download.STATE_DOWNLOADING
        }
      ) {
        Download.STATE_DOWNLOADING
      } else {
        Download.STATE_STOPPED
      }
    }

    /**
     * Returns true if the song is currently completed, queued, or downloading.
     */
    fun hasDownload(songId: String, downloads: Map<String, Download>): Boolean {
      val state = downloads[songId]?.state
      return state == Download.STATE_COMPLETED ||
        state == Download.STATE_QUEUED ||
        state == Download.STATE_DOWNLOADING
    }
  }
}
