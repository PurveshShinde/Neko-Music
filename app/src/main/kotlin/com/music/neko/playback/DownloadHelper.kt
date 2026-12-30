package neko.music.app.playback

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.core.net.toUri
import androidx.datastore.preferences.core.Preferences
import androidx.documentfile.provider.DocumentFile
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.music.innertube.models.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import neko.music.app.constants.AutoBackupDirectoryUriKey
import neko.music.app.constants.ExportDirectoryUriKey
import neko.music.app.db.entities.Song
import neko.music.app.utils.dataStore
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Metadata needed to enqueue an offline song download or playlist batch download.
 */
data class DownloadSongTarget(
  val id: String,
  val title: String,
  val artist: String = "",
  val album: String = "",
  val thumbnailUrl: String = "",
)

/**
 * Temporary flash notification shown briefly inside the app for download start and completion.
 */
data class DownloadFlashMessage(
  val id: Long,
  val text: String,
  val isCompleted: Boolean = false,
  val isError: Boolean = false,
)

private data class PlaylistBatchTracker(
  val playlistName: String,
  val pendingDownloadIds: MutableSet<String>,
  val pendingExportIds: MutableSet<String>,
  var hadFailureOrCancel: Boolean = false,
  var cancellationReported: Boolean = false,
)

/**
 * Coordinates brief temporary flash messages for single songs and logical playlist downloads,
 * avoiding persistent capsules, status-bar notifications, duplicate flashes, or overlapping toasts.
 */
object DownloadPromptController {
  private val nextId = AtomicLong(1L)
  private val queue = ArrayDeque<DownloadFlashMessage>()
  private val lock = Any()
  private val activeSingleStarted = ConcurrentHashMap.newKeySet<String>()
  private val userInitiatedRemovals = ConcurrentHashMap.newKeySet<String>()
  private val reportedFailures = ConcurrentHashMap.newKeySet<String>()
  private val playlistBatches = mutableListOf<PlaylistBatchTracker>()
  private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
  @Volatile private var appContext: Context? = null
  private var activeToast: Toast? = null
  private var lastEnqueuedSignature: String? = null
  private var lastEnqueuedTimeMs: Long = 0L

  private val _currentFlash = MutableStateFlow<DownloadFlashMessage?>(null)
  val currentFlash: StateFlow<DownloadFlashMessage?> = _currentFlash.asStateFlow()

  fun init(context: Context) {
    appContext = context.applicationContext
  }

  fun onPlaylistDownloadStarted(
    playlistName: String,
    downloadIds: Set<String>,
    exportIds: Set<String>,
  ) {
    if (playlistName.isBlank()) return
    reportedFailures.removeAll(downloadIds)
    reportedFailures.removeAll(exportIds)
    val tracker =
      PlaylistBatchTracker(
        playlistName = playlistName,
        pendingDownloadIds = downloadIds.toMutableSet(),
        pendingExportIds = exportIds.toMutableSet(),
      )
    synchronized(lock) {
      playlistBatches.removeAll { it.playlistName == playlistName }
      playlistBatches.add(tracker)
    }
    enqueueFlash(
      signature = "playlist_start:$playlistName",
      text = "Downloading playlist: $playlistName...",
    )
  }

  fun onSongDownloadStarted(songId: String, songTitle: String) {
    reportedFailures.remove(songId)
    val belongsToPlaylist = synchronized(lock) { isInPlaylistBatchLocked(songId) }
    if (belongsToPlaylist) return
    if (!activeSingleStarted.add(songId)) return
    val displayTitle = songTitle.ifBlank { songId }
    enqueueFlash(
      signature = "song_start:$songId",
      text = "Downloading $displayTitle...",
    )
  }

  fun onSongExoDownloadCompleted(
    songId: String,
    songTitle: String,
    willExportToStorage: Boolean,
  ) {
    val finishedPlaylist =
      synchronized(lock) {
        val matching = playlistBatches.filter { songId in it.pendingDownloadIds || songId in it.pendingExportIds }
        if (matching.isNotEmpty()) {
          val completedBatches = mutableListOf<PlaylistBatchTracker>()
          matching.forEach { batch ->
            batch.pendingDownloadIds.remove(songId)
            if (!willExportToStorage) {
              batch.pendingExportIds.remove(songId)
            }
            if (batch.pendingDownloadIds.isEmpty() && batch.pendingExportIds.isEmpty()) {
              playlistBatches.remove(batch)
              if (!batch.hadFailureOrCancel) {
                completedBatches.add(batch)
              }
            }
          }
          completedBatches to true
        } else {
          emptyList<PlaylistBatchTracker>() to false
        }
      }

    if (finishedPlaylist.second) {
      finishedPlaylist.first.forEach { batch ->
        enqueueFlash(
          signature = "playlist_done:${batch.playlistName}",
          text = "Playlist downloaded: ${batch.playlistName}",
          isCompleted = true,
        )
      }
      return
    }

    if (!willExportToStorage) {
      activeSingleStarted.remove(songId)
      val displayTitle = songTitle.ifBlank { songId }
      enqueueFlash(
        signature = "song_done:$songId",
        text = "Download completed: $displayTitle",
        isCompleted = true,
      )
    }
  }

  fun onSongExportCompleted(songId: String, songTitle: String) {
    if (userInitiatedRemovals.contains(songId)) return
    val finishedPlaylist =
      synchronized(lock) {
        val matching = playlistBatches.filter { songId in it.pendingExportIds || songId in it.pendingDownloadIds }
        if (matching.isNotEmpty()) {
          val completedBatches = mutableListOf<PlaylistBatchTracker>()
          matching.forEach { batch ->
            batch.pendingExportIds.remove(songId)
            if (batch.pendingDownloadIds.isEmpty() && batch.pendingExportIds.isEmpty()) {
              playlistBatches.remove(batch)
              if (!batch.hadFailureOrCancel) {
                completedBatches.add(batch)
              }
            }
          }
          completedBatches to true
        } else {
          emptyList<PlaylistBatchTracker>() to false
        }
      }

    if (finishedPlaylist.second) {
      finishedPlaylist.first.forEach { batch ->
        enqueueFlash(
          signature = "playlist_done:${batch.playlistName}",
          text = "Playlist downloaded: ${batch.playlistName}",
          isCompleted = true,
        )
      }
      return
    }

    activeSingleStarted.remove(songId)
    val displayTitle = songTitle.ifBlank { songId }
    enqueueFlash(
      signature = "song_done:$songId",
      text = "Download completed: $displayTitle",
      isCompleted = true,
    )
  }

  fun onSongDownloadFailedOrCancelled(
    songId: String,
    songTitle: String,
    cancelled: Boolean,
  ) {
    if (userInitiatedRemovals.contains(songId)) return
    val affectedBatches =
      synchronized(lock) {
        val matching = playlistBatches.filter { songId in it.pendingDownloadIds || songId in it.pendingExportIds }
        val batchesToNotify = mutableListOf<PlaylistBatchTracker>()
        matching.forEach { batch ->
          batch.hadFailureOrCancel = true
          batch.pendingDownloadIds.remove(songId)
          batch.pendingExportIds.remove(songId)
          if (!batch.cancellationReported) {
            batch.cancellationReported = true
            batchesToNotify.add(batch)
          }
          if (batch.pendingDownloadIds.isEmpty() && batch.pendingExportIds.isEmpty()) {
            playlistBatches.remove(batch)
          }
        }
        batchesToNotify to matching.isNotEmpty()
      }

    if (affectedBatches.second) {
      affectedBatches.first.forEach { batch ->
        val prefix = if (cancelled) "Download cancelled" else "Download failed"
        enqueueFlash(
          signature = "playlist_err:${batch.playlistName}:$cancelled",
          text = "$prefix: ${batch.playlistName}",
          isError = true,
        )
      }
      return
    }

    val wasActive = activeSingleStarted.remove(songId)
    if (userInitiatedRemovals.contains(songId)) return
    if (!wasActive && cancelled) return
    if (!cancelled && !reportedFailures.add(songId)) return
    val displayTitle = songTitle.ifBlank { songId }
    val prefix = if (cancelled) "Download cancelled" else "Download failed"
    enqueueFlash(
      signature = "song_err:$songId:$cancelled",
      text = "$prefix: $displayTitle",
      isError = true,
    )
  }

  fun markUserInitiatedRemoval(songIds: Collection<String>, playlistName: String? = null) {
    userInitiatedRemovals.addAll(songIds)
    activeSingleStarted.removeAll(songIds.toSet())
    synchronized(lock) {
      if (!playlistName.isNullOrBlank()) {
        playlistBatches.removeAll { it.playlistName == playlistName }
      }
      val removeSet = songIds.toSet()
      val iterator = playlistBatches.iterator()
      while (iterator.hasNext()) {
        val batch = iterator.next()
        batch.pendingDownloadIds.removeAll(removeSet)
        batch.pendingExportIds.removeAll(removeSet)
        if (batch.pendingDownloadIds.isEmpty() && batch.pendingExportIds.isEmpty()) {
          iterator.remove()
        }
      }
    }
  }

  fun isUserInitiatedRemoval(songId: String): Boolean = songId in userInitiatedRemovals

  fun clearUserInitiatedRemoval(songId: String) {
    userInitiatedRemovals.remove(songId)
    reportedFailures.remove(songId)
  }

  fun clearAllActive() {
    synchronized(lock) {
      playlistBatches.forEach { batch ->
        userInitiatedRemovals.addAll(batch.pendingDownloadIds)
        userInitiatedRemovals.addAll(batch.pendingExportIds)
      }
      userInitiatedRemovals.addAll(activeSingleStarted)
      playlistBatches.clear()
      activeSingleStarted.clear()
      queue.clear()
    }
  }

  fun showDeletedPlaylistToast(playlistName: String) {
    val label = playlistName.ifBlank { "playlist" }
    enqueueFlash(
      signature = "playlist_deleted:$label",
      text = "Deleted playlist: $label",
    )
  }

  fun showDeletedSongToast(songTitle: String) {
    val label = songTitle.ifBlank { "song" }
    enqueueFlash(
      signature = "song_deleted:$label",
      text = "Deleted: $label",
    )
  }

  fun showAllDownloadsDeletedToast() {
    enqueueFlash(
      signature = "all_downloads_deleted",
      text = "Deleted all downloads",
    )
  }

  fun onFlashExpired(flashId: Long) {
    synchronized(lock) {
      if (_currentFlash.value?.id == flashId) {
        _currentFlash.value = queue.removeFirstOrNull()
      }
    }
  }

  fun dismissCurrent() {
    synchronized(lock) {
      _currentFlash.value = queue.removeFirstOrNull()
    }
  }

  fun resetForTest() {
    synchronized(lock) {
      queue.clear()
      playlistBatches.clear()
      activeSingleStarted.clear()
      userInitiatedRemovals.clear()
      reportedFailures.clear()
      lastEnqueuedSignature = null
      lastEnqueuedTimeMs = 0L
      _currentFlash.value = null
      activeToast = null
    }
  }

  private fun isInPlaylistBatchLocked(songId: String): Boolean =
    playlistBatches.any { songId in it.pendingDownloadIds || songId in it.pendingExportIds }

  private fun enqueueFlash(
    signature: String,
    text: String,
    isCompleted: Boolean = false,
    isError: Boolean = false,
  ) {
    val now = System.currentTimeMillis()
    val msg: DownloadFlashMessage
    synchronized(lock) {
      if (signature == lastEnqueuedSignature && (now - lastEnqueuedTimeMs) < 1500L) {
        return
      }
      lastEnqueuedSignature = signature
      lastEnqueuedTimeMs = now
      msg =
        DownloadFlashMessage(
          id = nextId.getAndIncrement(),
          text = text,
          isCompleted = isCompleted,
          isError = isError,
        )
      _currentFlash.value = msg
    }
    val ctx = appContext ?: return
    mainHandler.post {
      activeToast?.cancel()
      activeToast = Toast.makeText(ctx, msg.text, Toast.LENGTH_SHORT).also { it.show() }
    }
  }
}

/**
 * Persists a lightweight mapping of which song IDs were saved to `downloads/` or
 * `downloads/<PlaylistName>/` so manual file-manager deletions sync back into the app.
 */
object DownloadFolderManifest {
  private const val MANIFEST_FILENAME = "download_folder_manifest.json"
  private val ioLock = Any()

  private fun manifestFile(context: Context): File = File(context.filesDir, MANIFEST_FILENAME)

  private fun readRoot(context: Context): JSONObject =
    try {
      val file = manifestFile(context)
      if (file.isFile) JSONObject(file.readText()) else JSONObject()
    } catch (e: Exception) {
      Timber.w(e, "Failed reading download folder manifest")
      JSONObject()
    }

  private fun writeRoot(context: Context, root: JSONObject) {
    try {
      manifestFile(context).writeText(root.toString())
    } catch (e: Exception) {
      Timber.w(e, "Failed writing download folder manifest")
    }
  }

  fun recordPlaylistTrack(
    context: Context,
    subfolderName: String,
    songId: String,
    fileName: String,
  ) {
    if (subfolderName.isBlank() || songId.isBlank() || fileName.isBlank()) return
    synchronized(ioLock) {
      val root = readRoot(context)
      val playlists = root.optJSONObject("playlists") ?: JSONObject()
      val tracks = playlists.optJSONObject(subfolderName) ?: JSONObject()
      tracks.put(songId, fileName)
      playlists.put(subfolderName, tracks)
      root.put("playlists", playlists)
      writeRoot(context, root)
    }
  }

  fun recordStandaloneTrack(context: Context, songId: String, fileName: String) {
    if (songId.isBlank() || fileName.isBlank()) return
    synchronized(ioLock) {
      val root = readRoot(context)
      val standalone = root.optJSONObject("standalone") ?: JSONObject()
      standalone.put(songId, fileName)
      root.put("standalone", standalone)
      writeRoot(context, root)
    }
  }

  fun removeSongRecord(context: Context, songId: String) {
    synchronized(ioLock) {
      val root = readRoot(context)
      val standalone = root.optJSONObject("standalone")
      standalone?.remove(songId)
      val playlists = root.optJSONObject("playlists")
      if (playlists != null) {
        val folderNames = mutableListOf<String>()
        playlists.keys().forEach { folderNames.add(it) }
        folderNames.forEach { folder ->
          val tracks = playlists.optJSONObject(folder)
          tracks?.remove(songId)
          if (tracks == null || tracks.length() == 0) {
            playlists.remove(folder)
          }
        }
      }
      writeRoot(context, root)
    }
  }

  /**
   * Checks the user-granted storage folder for manually deleted playlist folders or `.mp3` files.
   * Returns song IDs whose external downloads no longer exist anywhere in `downloads/`.
   */
  fun findDeletedExternalDownloads(
    context: Context,
    storageUriString: String,
  ): Set<String> {
    if (storageUriString.isBlank()) return emptySet()
    val uri = Uri.parse(storageUriString)

    synchronized(ioLock) {
      val root = readRoot(context)
      val playlists = root.optJSONObject("playlists")
      val standalone = root.optJSONObject("standalone")
      if ((playlists == null || playlists.length() == 0) &&
        (standalone == null || standalone.length() == 0)
      ) {
        return emptySet()
      }

      val checker = FolderExistenceChecker.open(context, uri) ?: return emptySet()
      val deletedCandidateIds = mutableSetOf<String>()
      val stillPresentIds = mutableSetOf<String>()

      if (playlists != null) {
        val folderNames = mutableListOf<String>()
        playlists.keys().forEach { folderNames.add(it) }
        folderNames.forEach { folderName ->
          val tracks = playlists.optJSONObject(folderName) ?: return@forEach
          val folderExists = checker.hasPlaylistFolder(folderName)
          if (!folderExists) {
            tracks.keys().forEach { id -> deletedCandidateIds.add(id) }
            playlists.remove(folderName)
          } else {
            val presentNames = checker.listFilesInPlaylistFolder(folderName)
            val trackIds = mutableListOf<String>()
            tracks.keys().forEach { trackIds.add(it) }
            trackIds.forEach { songId ->
              val expectedName = tracks.optString(songId)
              if (expectedName.isNotBlank() && expectedName !in presentNames) {
                deletedCandidateIds.add(songId)
                tracks.remove(songId)
              } else {
                stillPresentIds.add(songId)
              }
            }
            if (tracks.length() == 0) {
              playlists.remove(folderName)
            }
          }
        }
      }

      if (standalone != null) {
        val rootNames = checker.listFilesInDownloadsRoot()
        val standaloneIds = mutableListOf<String>()
        standalone.keys().forEach { standaloneIds.add(it) }
        standaloneIds.forEach { songId ->
          val expectedName = standalone.optString(songId)
          if (expectedName.isNotBlank() && expectedName !in rootNames) {
            deletedCandidateIds.add(songId)
            standalone.remove(songId)
          } else {
            stillPresentIds.add(songId)
          }
        }
      }

      val toRemove = deletedCandidateIds - stillPresentIds
      if (deletedCandidateIds.isNotEmpty()) {
        writeRoot(context, root)
      }
      return toRemove
    }
  }

  fun deletePlaylistFolder(
    context: Context,
    storageUriString: String,
    subfolderName: String,
  ) {
    if (subfolderName.isBlank()) return
    synchronized(ioLock) {
      val root = readRoot(context)
      root.optJSONObject("playlists")?.remove(subfolderName)
      writeRoot(context, root)
    }
    if (storageUriString.isBlank()) return
    val uri = Uri.parse(storageUriString)
    runCatching {
      if (uri.scheme == "file") {
        val rootFile = File(uri.path ?: return@runCatching)
        val downloadsDir =
          if (rootFile.name.equals("downloads", ignoreCase = true)) rootFile
          else File(rootFile, "downloads")
        File(downloadsDir, subfolderName).takeIf { it.exists() }?.deleteRecursively()
      } else {
        val rootDoc = DocumentFile.fromTreeUri(context, uri) ?: return@runCatching
        val downloadsDoc =
          if (rootDoc.name.equals("downloads", ignoreCase = true)) rootDoc
          else rootDoc.findFile("downloads")?.takeIf { it.isDirectory }
        downloadsDoc?.findFile(subfolderName)?.takeIf { it.isDirectory }?.delete()
      }
    }
  }

  fun deleteStandaloneFile(
    context: Context,
    storageUriString: String,
    songId: String,
    fallbackTitle: String = "",
  ) {
    var recordedFileName = ""
    synchronized(ioLock) {
      val root = readRoot(context)
      val standalone = root.optJSONObject("standalone")
      recordedFileName = standalone?.optString(songId).orEmpty()
      standalone?.remove(songId)
      writeRoot(context, root)
    }
    if (storageUriString.isBlank()) return
    val fileName =
      recordedFileName.ifBlank {
        fallbackTitle.takeIf { it.isNotBlank() }?.let { "${DownloadHelper.sanitizeFileName(it, songId)}.mp3" }.orEmpty()
      }
    if (fileName.isBlank()) return
    val uri = Uri.parse(storageUriString)
    runCatching {
      if (uri.scheme == "file") {
        val rootFile = File(uri.path ?: return@runCatching)
        val downloadsDir =
          if (rootFile.name.equals("downloads", ignoreCase = true)) rootFile
          else File(rootFile, "downloads")
        File(downloadsDir, fileName).takeIf { it.isFile }?.delete()
      } else {
        val rootDoc = DocumentFile.fromTreeUri(context, uri) ?: return@runCatching
        val downloadsDoc =
          if (rootDoc.name.equals("downloads", ignoreCase = true)) rootDoc
          else rootDoc.findFile("downloads")?.takeIf { it.isDirectory }
        downloadsDoc?.findFile(fileName)?.takeIf { it.isFile }?.delete()
      }
    }
  }

  fun getRecordedFileName(
    context: Context,
    subfolderName: String?,
    songId: String,
  ): String? {
    synchronized(ioLock) {
      val root = readRoot(context)
      return if (subfolderName.isNullOrBlank()) {
        root.optJSONObject("standalone")?.optString(songId)?.takeIf { it.isNotBlank() }
      } else {
        root.optJSONObject("playlists")?.optJSONObject(subfolderName)?.optString(songId)?.takeIf {
          it.isNotBlank()
        }
      }
    }
  }

  fun isFileOwnedByOtherSong(
    context: Context,
    subfolderName: String?,
    songId: String,
    fileName: String,
  ): Boolean {
    synchronized(ioLock) {
      val root = readRoot(context)
      val container =
        if (subfolderName.isNullOrBlank()) {
          root.optJSONObject("standalone")
        } else {
          root.optJSONObject("playlists")?.optJSONObject(subfolderName)
        } ?: return false
      val keys = container.keys()
      while (keys.hasNext()) {
        val existingId = keys.next()
        if (existingId != songId && container.optString(existingId).equals(fileName, ignoreCase = true)) {
          return true
        }
      }
      return false
    }
  }

  fun resolveUniqueFileName(
    context: Context,
    subfolderName: String?,
    songId: String,
    safeTitle: String,
  ): String {
    getRecordedFileName(context, subfolderName, songId)?.let { return it }
    val baseName = "$safeTitle.mp3"
    if (!isFileOwnedByOtherSong(context, subfolderName, songId, baseName)) {
      return baseName
    }
    val idSuffix = DownloadHelper.sanitizeFileName(songId, "track").take(6)
    val suffixed = "$safeTitle ($idSuffix).mp3"
    if (!isFileOwnedByOtherSong(context, subfolderName, songId, suffixed)) {
      return suffixed
    }
    var index = 2
    while (true) {
      val candidate = "$safeTitle ($idSuffix-$index).mp3"
      if (!isFileOwnedByOtherSong(context, subfolderName, songId, candidate)) {
        return candidate
      }
      index++
    }
  }

  fun clearAll(context: Context, storageUriString: String) {
    synchronized(ioLock) {
      manifestFile(context).delete()
    }
    if (storageUriString.isBlank()) return
    val uri = Uri.parse(storageUriString)
    runCatching {
      if (uri.scheme == "file") {
        val rootFile = File(uri.path ?: return@runCatching)
        val downloadsDir =
          if (rootFile.name.equals("downloads", ignoreCase = true)) rootFile
          else File(rootFile, "downloads")
        downloadsDir.listFiles()?.forEach { it.deleteRecursively() }
      } else {
        val rootDoc = DocumentFile.fromTreeUri(context, uri) ?: return@runCatching
        val downloadsDoc =
          if (rootDoc.name.equals("downloads", ignoreCase = true)) rootDoc
          else rootDoc.findFile("downloads")?.takeIf { it.isDirectory }
        downloadsDoc?.listFiles()?.forEach { it.delete() }
      }
    }
  }
}

private interface FolderExistenceChecker {
  fun hasPlaylistFolder(folderName: String): Boolean
  fun listFilesInPlaylistFolder(folderName: String): Set<String>
  fun listFilesInDownloadsRoot(): Set<String>

  companion object {
    fun open(context: Context, rootUri: Uri): FolderExistenceChecker? {
      return if (rootUri.scheme == "file") {
        val rootFile = File(rootUri.path ?: return null)
        if (!rootFile.isDirectory || !rootFile.canRead()) return null
        val downloadsDir =
          if (rootFile.name.equals("downloads", ignoreCase = true)) rootFile
          else File(rootFile, "downloads")
        FileFolderChecker(downloadsDir)
      } else {
        val rootDoc = DocumentFile.fromTreeUri(context, rootUri) ?: return null
        if (!rootDoc.exists() || !rootDoc.isDirectory || !rootDoc.canRead()) return null
        val downloadsDoc =
          if (rootDoc.name.equals("downloads", ignoreCase = true)) {
            rootDoc
          } else {
            rootDoc.findFile("downloads")?.takeIf { it.isDirectory }
          }
        SafFolderChecker(downloadsDoc)
      }
    }
  }
}

private class FileFolderChecker(private val downloadsDir: File) : FolderExistenceChecker {
  override fun hasPlaylistFolder(folderName: String): Boolean =
    downloadsDir.isDirectory && File(downloadsDir, folderName).isDirectory

  override fun listFilesInPlaylistFolder(folderName: String): Set<String> =
    File(downloadsDir, folderName).listFiles()?.filter { it.isFile }?.mapTo(mutableSetOf()) { it.name }
      ?: emptySet()

  override fun listFilesInDownloadsRoot(): Set<String> =
    if (!downloadsDir.isDirectory) emptySet()
    else downloadsDir.listFiles()?.filter { it.isFile }?.mapTo(mutableSetOf()) { it.name } ?: emptySet()
}

private class SafFolderChecker(private val downloadsDoc: DocumentFile?) : FolderExistenceChecker {
  private val subdirs by lazy {
    downloadsDoc?.listFiles()?.filter { it.isDirectory }?.associateBy { it.name.orEmpty() }
      ?: emptyMap()
  }

  override fun hasPlaylistFolder(folderName: String): Boolean = subdirs.containsKey(folderName)

  override fun listFilesInPlaylistFolder(folderName: String): Set<String> =
    subdirs[folderName]
      ?.listFiles()
      ?.filter { it.isFile }
      ?.mapNotNullTo(mutableSetOf()) { it.name }
      ?: emptySet()

  override fun listFilesInDownloadsRoot(): Set<String> =
    downloadsDoc
      ?.listFiles()
      ?.filter { it.isFile }
      ?.mapNotNullTo(mutableSetOf()) { it.name }
      ?: emptySet()
}

/**
 * Reusable helpers for downloading single tracks directly into `downloads/` and bulk playlist
 * downloads into `downloads/<PlaylistName>/`.
 */
object DownloadHelper {
  private val helperScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  fun sanitizeFileName(name: String, fallback: String): String {
    val cleaned =
      name
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.')
    return cleaned.ifBlank { fallback }
  }

  fun sanitizeFolderName(name: String): String {
    val cleaned =
      name
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.')
    return if (cleaned == "." || cleaned == "..") "" else cleaned
  }

  fun resolveStorageDirectoryUri(prefs: Preferences): String =
    prefs[ExportDirectoryUriKey].orEmpty().ifBlank { prefs[AutoBackupDirectoryUriKey].orEmpty() }

  fun enqueueSongDownload(
    context: Context,
    songId: String,
    title: String,
  ) {
    DownloadPromptController.init(context)
    DownloadPromptController.clearUserInitiatedRemoval(songId)
    val safeTitle = title.ifBlank { songId }
    DownloadPromptController.onSongDownloadStarted(songId = songId, songTitle = safeTitle)
    val request =
      DownloadRequest.Builder(songId, songId.toUri())
        .setCustomCacheKey(songId)
        .setData(safeTitle.toByteArray())
        .build()
    DownloadService.sendAddDownload(
      context,
      ExoDownloadService::class.java,
      request,
      false,
    )
  }

  fun removeSongDownload(
    context: Context,
    songId: String,
    songTitle: String,
    showToast: Boolean = true,
  ) {
    DownloadPromptController.init(context)
    DownloadPromptController.markUserInitiatedRemoval(listOf(songId))
    AudioExportService.cancelSongs(listOf(songId))
    DownloadService.sendRemoveDownload(
      context,
      ExoDownloadService::class.java,
      songId,
      false,
    )
    helperScope.launch {
      val targetUri = resolveStorageDirectoryUri(context.dataStore.data.first())
      DownloadFolderManifest.deleteStandaloneFile(context, targetUri, songId, songTitle)
    }
    if (showToast) {
      DownloadPromptController.showDeletedSongToast(songTitle)
    }
  }

  fun removePlaylistDownloads(
    context: Context,
    playlistName: String,
    songIds: List<String>,
  ) {
    DownloadPromptController.init(context)
    val displayName = playlistName.ifBlank { "Playlist" }
    val safeFolder = sanitizeFolderName(playlistName)
    DownloadPromptController.markUserInitiatedRemoval(songIds, playlistName = displayName)
    AudioExportService.cancelSongs(songIds)
    songIds.forEach { songId ->
      DownloadService.sendRemoveDownload(
        context,
        ExoDownloadService::class.java,
        songId,
        false,
      )
    }
    helperScope.launch {
      val targetUri = resolveStorageDirectoryUri(context.dataStore.data.first())
      if (safeFolder.isNotBlank()) {
        DownloadFolderManifest.deletePlaylistFolder(context, targetUri, safeFolder)
      }
    }
    DownloadPromptController.showDeletedPlaylistToast(displayName)
  }

  fun deletePlaylist(
    context: Context,
    playlistName: String,
  ) {
    DownloadPromptController.init(context)
    val displayName = playlistName.ifBlank { "Playlist" }
    val safeFolder = sanitizeFolderName(playlistName)
    DownloadPromptController.markUserInitiatedRemoval(emptyList(), playlistName = displayName)
    helperScope.launch {
      val targetUri = resolveStorageDirectoryUri(context.dataStore.data.first())
      if (safeFolder.isNotBlank()) {
        DownloadFolderManifest.deletePlaylistFolder(context, targetUri, safeFolder)
      }
    }
    DownloadPromptController.showDeletedPlaylistToast(displayName)
  }

  fun removeAllDownloads(context: Context) {
    DownloadPromptController.init(context)
    DownloadPromptController.clearAllActive()
    AudioExportService.cancelAll(context)
    DownloadService.sendRemoveAllDownloads(
      context,
      ExoDownloadService::class.java,
      false,
    )
    helperScope.launch {
      val targetUri = resolveStorageDirectoryUri(context.dataStore.data.first())
      DownloadFolderManifest.clearAll(context, targetUri)
    }
    DownloadPromptController.showAllDownloadsDeletedToast()
  }

  fun toDownloadTarget(song: Song): DownloadSongTarget =
    DownloadSongTarget(
      id = song.id,
      title = song.song.title,
      artist = song.artists.joinToString(", ") { it.name },
      album = song.album?.title ?: song.song.albumName.orEmpty(),
      thumbnailUrl = song.song.thumbnailUrl.orEmpty(),
    )

  fun toDownloadTarget(song: SongItem): DownloadSongTarget =
    DownloadSongTarget(
      id = song.id,
      title = song.title,
      artist = song.artists.joinToString(", ") { it.name },
      album = song.album?.name.orEmpty(),
      thumbnailUrl = song.thumbnail,
    )

  fun enqueuePlaylistSongs(
    context: Context,
    downloadUtil: DownloadUtil?,
    playlistName: String,
    songs: List<Song>,
  ) {
    val downloads = downloadUtil?.downloads?.value.orEmpty()
    val (alreadyCompleted, missing) =
      songs.partition {
        downloads[it.id]?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
      }
    enqueuePlaylistDownload(
      context = context,
      downloadUtil = downloadUtil,
      playlistName = playlistName,
      missingSongs = missing.map(::toDownloadTarget),
      alreadyCachedSongs = alreadyCompleted.map(::toDownloadTarget),
    )
  }

  fun enqueuePlaylistSongItems(
    context: Context,
    downloadUtil: DownloadUtil?,
    playlistName: String,
    songs: List<SongItem>,
  ) {
    val downloads = downloadUtil?.downloads?.value.orEmpty()
    val (alreadyCompleted, missing) =
      songs.partition {
        downloads[it.id]?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
      }
    enqueuePlaylistDownload(
      context = context,
      downloadUtil = downloadUtil,
      playlistName = playlistName,
      missingSongs = missing.map(::toDownloadTarget),
      alreadyCachedSongs = alreadyCompleted.map(::toDownloadTarget),
    )
  }

  fun exportPlaylistTargets(
    context: Context,
    playlistName: String,
    songs: List<DownloadSongTarget>,
    targetDirectoryUri: String,
  ) {
    DownloadPromptController.init(context)
    val safeFolder = sanitizeFolderName(playlistName).takeIf { it.isNotBlank() }
    val songIds = songs.map { it.id }.toSet()
    if (songIds.isNotEmpty() && playlistName.isNotBlank()) {
      DownloadPromptController.onPlaylistDownloadStarted(
        playlistName = playlistName,
        downloadIds = emptySet(),
        exportIds = songIds,
      )
    }
    songs.forEach { song ->
      AudioExportService.start(
        context = context,
        songId = song.id,
        songTitle = song.title,
        songArtist = song.artist,
        songAlbum = song.album,
        artworkUrl = song.thumbnailUrl,
        targetDirectoryUri = targetDirectoryUri,
        subfolderName = safeFolder,
      )
    }
  }

  /**
   * Bulk-downloads all [missingSongs] belonging to [playlistName] into `downloads/<PlaylistName>/`
   * and emits a single playlist-level notification rather than per-song flashes.
   */
  fun enqueuePlaylistDownload(
    context: Context,
    downloadUtil: DownloadUtil?,
    playlistName: String,
    missingSongs: List<DownloadSongTarget>,
    alreadyCachedSongs: List<DownloadSongTarget> = emptyList(),
  ) {
    DownloadPromptController.init(context)
    val safePlaylistFolder = sanitizeFolderName(playlistName).ifBlank { "Playlist" }
    val displayPlaylistName = playlistName.ifBlank { safePlaylistFolder }
    if (missingSongs.isEmpty() && alreadyCachedSongs.isEmpty()) return

    helperScope.launch {
      val prefs = context.dataStore.data.first()
      val targetDirectoryUri = resolveStorageDirectoryUri(prefs)
      val hasStorageFolder = targetDirectoryUri.isNotBlank()

      val cachedToExport =
        if (hasStorageFolder) {
          alreadyCachedSongs.filter { song ->
            !isSongSavedInSubfolder(
              context = context,
              targetDirectoryUri = targetDirectoryUri,
              subfolderName = safePlaylistFolder,
              songId = song.id,
              songTitle = song.title,
            )
          }
        } else {
          emptyList()
        }

      val downloadIds = missingSongs.map { it.id }.toSet()
      val exportIds =
        if (hasStorageFolder) {
          (missingSongs + cachedToExport).map { it.id }.toSet()
        } else {
          emptySet()
        }

      if (downloadIds.isNotEmpty() || exportIds.isNotEmpty()) {
        DownloadPromptController.onPlaylistDownloadStarted(
          playlistName = displayPlaylistName,
          downloadIds = downloadIds,
          exportIds = exportIds,
        )
      }

      missingSongs.forEach { song ->
        DownloadPromptController.clearUserInitiatedRemoval(song.id)
        downloadUtil?.registerPlaylistDownload(song.id, safePlaylistFolder)
        val safeTitle = song.title.ifBlank { song.id }
        val request =
          DownloadRequest.Builder(song.id, song.id.toUri())
            .setCustomCacheKey(song.id)
            .setData(safeTitle.toByteArray())
            .build()
        DownloadService.sendAddDownload(
          context,
          ExoDownloadService::class.java,
          request,
          false,
        )
      }

      if (cachedToExport.isNotEmpty()) {
        cachedToExport.forEach { song ->
          DownloadPromptController.clearUserInitiatedRemoval(song.id)
          AudioExportService.start(
            context = context,
            songId = song.id,
            songTitle = song.title,
            songArtist = song.artist,
            songAlbum = song.album,
            artworkUrl = song.thumbnailUrl,
            targetDirectoryUri = targetDirectoryUri,
            subfolderName = safePlaylistFolder,
            notifyPrompt = true,
          )
        }
      }
    }
  }

  /**
   * Writes [sourceFile] as a verified non-empty MP3 in `downloads/` (for individual songs) or
   * `downloads/<subfolderName>/` (for playlist downloads), returning the verified file name.
   */
  suspend fun writeAndVerifyExportFile(
    context: Context,
    songId: String,
    safeTitle: String,
    targetDirectoryUri: String,
    subfolderName: String?,
    sourceFile: File,
    copyFn: suspend (File, java.io.OutputStream) -> Long = { src, out ->
      src.inputStream().use { input ->
        val copied = input.copyTo(out)
        out.flush()
        copied
      }
    },
  ): String {
    if (!sourceFile.isFile || sourceFile.length() <= 0L) {
      error("Cannot export empty source audio file for songId=$songId")
    }
    if (targetDirectoryUri.isBlank()) {
      error("Export directory URI is blank")
    }
    val safeSubfolder = subfolderName?.let(::sanitizeFolderName)?.takeIf { it.isNotBlank() }
    val targetName = DownloadFolderManifest.resolveUniqueFileName(context, safeSubfolder, songId, safeTitle)
    val uri = Uri.parse(targetDirectoryUri)
    val uriScheme = uri.scheme.orEmpty().ifBlank { "unknown" }
    Timber.d(
      "writeAndVerifyExportFile songId=%s scheme=%s subfolder=%s targetName=%s sourceBytes=%d",
      songId,
      uriScheme,
      safeSubfolder ?: "<root>",
      targetName,
      sourceFile.length(),
    )

    return if (uri.scheme == "file") {
      val rootFolder = File(uri.path ?: error("Invalid export directory"))
      val downloadsFolder =
        if (rootFolder.name.equals("downloads", ignoreCase = true)) rootFolder
        else File(rootFolder, "downloads")
      val targetFolder =
        if (safeSubfolder != null) File(downloadsFolder, safeSubfolder) else downloadsFolder
      if (!targetFolder.exists() && !targetFolder.mkdirs()) {
        error("Unable to create export directory: ${targetFolder.absolutePath}")
      }
      val finalFile = File(targetFolder, targetName)
      val stagedFile = File.createTempFile("export_", ".mp3", targetFolder)
      try {
        val bytesCopied = stagedFile.outputStream().use { copyFn(sourceFile, it) }
        if (bytesCopied <= 0L || !stagedFile.isFile || stagedFile.length() <= 0L) {
          error("Staged export file is empty (copied=$bytesCopied, length=${stagedFile.length()})")
        }
        java.nio.file.Files.move(
          stagedFile.toPath(),
          finalFile.toPath(),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
        if (!finalFile.isFile || finalFile.length() <= 0L) {
          error("Exported file verification failed: ${finalFile.absolutePath}")
        }
        Timber.i(
          "Exported file songId=%s scheme=%s path=%s bytes=%d",
          songId,
          uriScheme,
          finalFile.absolutePath,
          finalFile.length(),
        )
        notifyMediaVisible(context, finalFile = finalFile, safDirUri = null, safFileUri = null)
        finalFile.name
      } finally {
        stagedFile.delete()
      }
    } else {
      val persistedPermissions =
        runCatching { context.contentResolver.persistedUriPermissions }.getOrNull().orEmpty()
      val matchingPerm = persistedPermissions.firstOrNull { it.uri == uri }
      if (matchingPerm == null || !matchingPerm.isReadPermission || !matchingPerm.isWritePermission) {
        Timber.w(
          "Persisted SAF permission missing or incomplete for songId=%s uri=%s read=%s write=%s persistedCount=%d",
          songId,
          uri,
          matchingPerm?.isReadPermission,
          matchingPerm?.isWritePermission,
          persistedPermissions.size,
        )
      } else {
        Timber.d(
          "Persisted SAF permission active for songId=%s uri=%s read=%s write=%s",
          songId,
          uri,
          matchingPerm.isReadPermission,
          matchingPerm.isWritePermission,
        )
      }

      val rootDir =
        DocumentFile.fromTreeUri(context, uri) ?: error("Export directory unavailable: $uri")
      if (!rootDir.exists() || !rootDir.isDirectory) {
        error("Export directory missing or not a directory: $uri")
      }
      val downloadsDir =
        if (rootDir.name.equals("downloads", ignoreCase = true)) {
          rootDir
        } else {
          rootDir.findFile("downloads")?.takeIf { it.isDirectory }
            ?: rootDir.createDirectory("downloads")
            ?: error("Unable to access or create downloads directory under $uri")
        }
      val destinationDir =
        if (safeSubfolder != null) {
          downloadsDir.findFile(safeSubfolder)?.takeIf { it.isDirectory }
            ?: downloadsDir.createDirectory(safeSubfolder)
            ?: error("Unable to create playlist folder: $safeSubfolder")
        } else {
          downloadsDir
        }
      destinationDir.findFile(targetName)?.takeIf { it.isFile }?.delete()
      val outputFile =
        destinationDir.createFile("audio/mpeg", targetName)
          ?: error("Unable to create output file: $targetName")
      try {
        val output =
          context.contentResolver.openOutputStream(outputFile.uri, "w")
            ?: error("Export file is not writable: ${outputFile.uri}")
        val bytesCopied = output.use { copyFn(sourceFile, it) }
        if (bytesCopied <= 0L) {
          error("Exported SAF file wrote 0 bytes: $targetName")
        }
        val actualName = outputFile.name?.takeIf { it.isNotBlank() } ?: targetName
        Timber.i(
          "Exported SAF file songId=%s scheme=%s dirUri=%s fileUri=%s name=%s bytesCopied=%d",
          songId,
          uriScheme,
          destinationDir.uri,
          outputFile.uri,
          actualName,
          bytesCopied,
        )
        notifyMediaVisible(
          context = context,
          finalFile = resolvePrimaryExternalFile(uri, safeSubfolder, actualName),
          safDirUri = destinationDir.uri,
          safFileUri = outputFile.uri,
        )
        actualName
      } catch (e: Exception) {
        runCatching { outputFile.delete() }
        throw e
      }
    }
  }

  private fun resolvePrimaryExternalFile(
    treeUri: Uri,
    safeSubfolder: String?,
    fileName: String,
  ): File? {
    if (treeUri.authority != "com.android.externalstorage.documents") return null
    val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
    if (!docId.startsWith("primary:")) return null
    val relPath = docId.removePrefix("primary:").trim('/')
    val root = Environment.getExternalStorageDirectory()
    val baseDir = if (relPath.isEmpty()) root else File(root, relPath)
    val downloadsDir =
      if (baseDir.name.equals("downloads", ignoreCase = true)) baseDir
      else File(baseDir, "downloads")
    val targetDir =
      if (!safeSubfolder.isNullOrBlank()) File(downloadsDir, safeSubfolder) else downloadsDir
    return File(targetDir, fileName).takeIf { it.isFile }
  }

  private fun notifyMediaVisible(
    context: Context,
    finalFile: File?,
    safDirUri: Uri?,
    safFileUri: Uri?,
  ) {
    val appCtx = context.applicationContext
    if (safDirUri != null) {
      runCatching { appCtx.contentResolver.notifyChange(safDirUri, null) }
    }
    if (safFileUri != null) {
      runCatching { appCtx.contentResolver.notifyChange(safFileUri, null) }
    }
    if (finalFile != null) {
      runCatching {
        MediaScannerConnection.scanFile(
          appCtx,
          arrayOf(finalFile.absolutePath),
          arrayOf("audio/mpeg"),
          null,
        )
      }
    }
  }

  fun isSongSavedInDownloadsRoot(
    context: Context,
    targetDirectoryUri: String,
    songId: String,
    songTitle: String,
  ): Boolean {
    if (targetDirectoryUri.isBlank()) return false
    val recorded = DownloadFolderManifest.getRecordedFileName(context, null, songId)
    val expectedName = recorded ?: "${sanitizeFileName(songTitle, songId)}.mp3"
    if (recorded == null && DownloadFolderManifest.isFileOwnedByOtherSong(context, null, songId, expectedName)) {
      return false
    }
    return hasNonEmptyFile(context, targetDirectoryUri, subfolderName = null, fileName = expectedName)
  }

  fun isSongSavedInSubfolder(
    context: Context,
    targetDirectoryUri: String,
    subfolderName: String,
    songId: String,
    songTitle: String,
  ): Boolean {
    if (targetDirectoryUri.isBlank() || subfolderName.isBlank()) return false
    val safeSubfolder = sanitizeFolderName(subfolderName).ifBlank { return false }
    val recorded = DownloadFolderManifest.getRecordedFileName(context, safeSubfolder, songId)
    val expectedName = recorded ?: "${sanitizeFileName(songTitle, songId)}.mp3"
    if (recorded == null && DownloadFolderManifest.isFileOwnedByOtherSong(context, safeSubfolder, songId, expectedName)) {
      return false
    }
    return hasNonEmptyFile(context, targetDirectoryUri, subfolderName = safeSubfolder, fileName = expectedName)
  }

  private fun hasNonEmptyFile(
    context: Context,
    targetDirectoryUri: String,
    subfolderName: String?,
    fileName: String,
  ): Boolean {
    val uri = Uri.parse(targetDirectoryUri)
    return if (uri.scheme == "file") {
      val rootFolder = File(uri.path ?: return false)
      val downloadsDir =
        if (rootFolder.name.equals("downloads", ignoreCase = true)) rootFolder
        else File(rootFolder, "downloads")
      val targetDir =
        if (!subfolderName.isNullOrBlank()) File(downloadsDir, subfolderName) else downloadsDir
      val file = File(targetDir, fileName)
      file.isFile && file.length() > 0L
    } else {
      val rootDir = DocumentFile.fromTreeUri(context, uri) ?: return false
      if (!rootDir.exists() || !rootDir.isDirectory) return false
      val downloadsDir =
        if (rootDir.name.equals("downloads", ignoreCase = true)) rootDir
        else rootDir.findFile("downloads")?.takeIf { it.isDirectory } ?: return false
      val targetDir =
        if (!subfolderName.isNullOrBlank()) {
          downloadsDir.findFile(subfolderName)?.takeIf { it.isDirectory } ?: return false
        } else {
          downloadsDir
        }
      val fileDoc = targetDir.findFile(fileName) ?: return false
      fileDoc.isFile && fileDoc.length() > 0L
    }
  }
}
