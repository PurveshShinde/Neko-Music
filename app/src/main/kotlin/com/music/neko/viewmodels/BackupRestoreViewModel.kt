package neko.music.app.viewmodels

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import neko.music.app.MainActivity
import neko.music.app.R
import neko.music.app.db.InternalDatabase
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.ArtistEntity
import neko.music.app.db.entities.Song
import neko.music.app.db.entities.SongEntity
import neko.music.app.extensions.div
import neko.music.app.extensions.zipInputStream
import neko.music.app.extensions.zipOutputStream
import neko.music.app.playback.MusicService
import neko.music.app.playback.MusicService.Companion.PERSISTENT_QUEUE_FILE
import neko.music.app.utils.AutoBackupResult
import neko.music.app.utils.BackupCoordinator
import neko.music.app.utils.SyncUtils
import neko.music.app.utils.reportException
import java.io.FileInputStream
import java.util.zip.ZipEntry
import javax.inject.Inject
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class CsvImportState(
  val previewRows: List<List<String>> = emptyList(),
  val artistColumnIndex: Int = 0,
  val titleColumnIndex: Int = 1,
  val urlColumnIndex: Int = -1,
  val hasHeader: Boolean = true,
)

data class ConvertedSongLog(
  val title: String,
  val artists: String,
)

@HiltViewModel
class BackupRestoreViewModel
private constructor(
  val database: MusicDatabase,
  private val backupCoordinator: BackupCoordinator,
  private val syncUtils: SyncUtils?,
  @Suppress("UNUSED_PARAMETER") marker: Unit,
) : ViewModel() {

  @Inject
  constructor(
    database: MusicDatabase,
    backupCoordinator: BackupCoordinator,
    syncUtils: SyncUtils,
  ) : this(database, backupCoordinator, syncUtils, Unit)

  constructor(
    database: MusicDatabase,
    backupCoordinator: BackupCoordinator,
  ) : this(database, backupCoordinator, null, Unit)

  fun launchRestore(context: Context, uri: Uri) {
    viewModelScope.launch { restore(context, uri) }
  }

  suspend fun backup(context: Context, uri: Uri) =
    withContext(Dispatchers.IO) {
      backupCoordinator
        .createManualBackup(uri)
        .onSuccess {
          withContext(Dispatchers.Main) {
            Toast.makeText(context, R.string.backup_create_success, Toast.LENGTH_SHORT).show()
          }
        }
        .onFailure {
          reportException(it)
          withContext(Dispatchers.Main) {
            Toast.makeText(context, R.string.backup_create_failed, Toast.LENGTH_SHORT).show()
          }
        }
    }

  suspend fun runAutomaticBackupNow(): AutoBackupResult = backupCoordinator.runAutomaticBackup()

  suspend fun restore(context: Context, uri: Uri) =
    withContext(Dispatchers.IO) {
      backupCoordinator.withBackupLock {
        val tempDir = java.io.File(context.cacheDir, "restore_staging_${System.nanoTime()}").apply {
          mkdirs()
        }
        val stagedDbTemp = java.io.File(tempDir, InternalDatabase.DB_NAME)
        val stagedSettingsTemp = java.io.File(tempDir, SETTINGS_FILENAME)
        var dbDirectoryStaging: java.io.File? = null
        var dbRollbackFile: java.io.File? = null
        var settingsRollbackFile: java.io.File? = null
        try {
          Timber.tag("RESTORE").i("Starting restore from URI: $uri")
          var hasDbEntry = false
          var hasSettingsEntry = false
          val opened =
            context.applicationContext.contentResolver.openInputStream(uri)?.use { raw ->
              raw.zipInputStream().use { inputStream ->
                var entry = inputStream.nextEntry
                while (entry != null) {
                  Timber.tag("RESTORE").i("Found zip entry: ${entry.name}")
                  when (entry.name) {
                    SETTINGS_FILENAME -> {
                      hasSettingsEntry = true
                      java.io.FileOutputStream(stagedSettingsTemp).use { outputStream ->
                        inputStream.copyTo(outputStream)
                        outputStream.fd.sync()
                      }
                      if (stagedSettingsTemp.length() <= 0L) {
                        throw IllegalArgumentException("Backup settings entry is empty")
                      }
                    }
                    InternalDatabase.DB_NAME -> {
                      hasDbEntry = true
                      java.io.FileOutputStream(stagedDbTemp).use { outputStream ->
                        inputStream.copyTo(outputStream)
                        outputStream.fd.sync()
                      }
                      if (stagedDbTemp.length() <= 0L) {
                        throw IllegalArgumentException("Backup database entry is empty")
                      }
                    }
                    else -> {
                      Timber.tag("RESTORE").i("Skipping unexpected entry: ${entry.name}")
                    }
                  }
                  inputStream.closeEntry()
                  entry = inputStream.nextEntry
                }
                true
              }
            }

          if (opened == null || (!hasDbEntry && !hasSettingsEntry)) {
            if (opened == null) {
              Timber.tag("RESTORE").e("Could not open input stream for uri: $uri")
            } else {
              Timber.tag("RESTORE").w("No expected entries found in archive")
            }
            withContext(Dispatchers.Main) {
              Toast.makeText(
                  context,
                  safeString(context, R.string.restore_failed, "Restore failed"),
                  Toast.LENGTH_LONG,
                )
                .show()
            }
            return@withBackupLock
          }

          var preparedDbFile: java.io.File? = null
          if (hasDbEntry) {
            if (!BackupCoordinator.hasSqliteMagicHeader(stagedDbTemp)) {
              throw IllegalArgumentException("Backup database is not a valid SQLite file")
            }
            val backupVersion = BackupCoordinator.readSqliteUserVersion(stagedDbTemp) ?: 0
            val currentVersion = database.openHelper.writableDatabase.version
            if (backupVersion <= 0) {
              throw IllegalArgumentException("Backup database schema version is invalid ($backupVersion)")
            }
            if (backupVersion > currentVersion) {
              Timber.tag("RESTORE")
                .e("Backup version ($backupVersion) > current version ($currentVersion)")
              withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    safeString(context, R.string.restore_failed, "Restore failed") +
                      ": Backup is from a newer app version.",
                    Toast.LENGTH_LONG
                  )
                  .show()
              }
              return@withBackupLock
            }

            // Stage in DB directory before closing the singleton database so any I/O or space
            // failure aborts safely without disrupting active concurrent DB users.
            val dbPath =
              database.openHelper.writableDatabase.path
                ?: throw IllegalStateException("Database path unavailable")
            val dbFile = java.io.File(dbPath)
            val dbDir = dbFile.parentFile ?: context.filesDir
            val staging = java.io.File(dbDir, ".${dbFile.name}.restore_tmp")
            val rollback = java.io.File(dbDir, ".${dbFile.name}.rollback")
            staging.delete()
            rollback.delete()
            dbDirectoryStaging = staging
            dbRollbackFile = rollback
            preparedDbFile = dbFile

            val requiredBytes =
              stagedDbTemp.length() +
                (if (dbFile.exists()) dbFile.length() else 0L) +
                (if (hasSettingsEntry) stagedSettingsTemp.length() else 0L)
            if (dbDir.usableSpace < requiredBytes) {
              throw java.io.IOException("Insufficient storage space to restore backup")
            }
            stagedDbTemp.inputStream().use { input ->
              staging.outputStream().use { output ->
                input.copyTo(output)
                output.fd.sync()
              }
            }
            if (
              !BackupCoordinator.hasSqliteMagicHeader(staging) ||
                staging.length() != stagedDbTemp.length()
            ) {
              throw java.io.IOException("Database staging verification failed")
            }
          }

          // Commit phase: NonCancellable ensures UI navigation cannot leave DB/settings half-swapped.
          withContext(NonCancellable) {
            // Quiesce background writers before checkpointing/closing DB and replacing settings.
            syncUtils?.cancelAllSyncs()
            runCatching { WorkManager.getInstance(context).cancelUniqueWork("NewEpisodesWorker") }
            withContext(Dispatchers.Main) {
              context.stopService(Intent(context, MusicService::class.java))
            }

            val datastoreDir = context.filesDir / "datastore"
            val settingsTargetFile = datastoreDir / SETTINGS_FILENAME
            if (hasSettingsEntry && settingsTargetFile.exists()) {
              if (!datastoreDir.exists()) datastoreDir.mkdirs()
              val settingsRb = java.io.File(datastoreDir, ".$SETTINGS_FILENAME.rollback")
              settingsRollbackFile = settingsRb
              settingsTargetFile.inputStream().use { input ->
                settingsRb.outputStream().use { output ->
                  input.copyTo(output)
                  output.fd.sync()
                }
              }
            }

            var closedSingletonDb = false
            var settingsApplied = false
            try {
              if (hasDbEntry && preparedDbFile != null && dbDirectoryStaging != null && dbRollbackFile != null) {
                database.checkpoint()
                if (preparedDbFile.exists()) {
                  preparedDbFile.inputStream().use { input ->
                    dbRollbackFile.outputStream().use { output ->
                      input.copyTo(output)
                      output.fd.sync()
                    }
                  }
                }

                database.close()
                closedSingletonDb = true
                Timber.tag("RESTORE").i("Overwriting DB at path: ${preparedDbFile.path}")

                val walFile = java.io.File("${preparedDbFile.path}-wal")
                val shmFile = java.io.File("${preparedDbFile.path}-shm")
                if (walFile.exists() && !walFile.delete()) {
                  throw java.io.IOException("Failed deleting WAL file before database swap")
                }
                if (shmFile.exists() && !shmFile.delete()) {
                  throw java.io.IOException("Failed deleting SHM file before database swap")
                }

                if (!dbDirectoryStaging.renameTo(preparedDbFile)) {
                  dbDirectoryStaging.copyTo(preparedDbFile, overwrite = true)
                  dbDirectoryStaging.delete()
                }
                if (!BackupCoordinator.hasSqliteMagicHeader(preparedDbFile)) {
                  throw java.io.IOException("Restored database failed final verification")
                }
                Timber.tag("RESTORE").i("DB overwrite complete")
              }

              // Apply settings only after DB swap succeeds so a DB failure never leaves mismatched settings.
              if (hasSettingsEntry) {
                applyRestoredSettings(context, stagedSettingsTemp)
                settingsApplied = true
              }

              dbRollbackFile?.delete()
              settingsRollbackFile?.delete()
              withContext(Dispatchers.Main) { restartAppAfterRestore(context, clearQueue = true) }
            } catch (swapError: Exception) {
              Timber.tag("RESTORE").e(swapError, "Restore commit failed; rolling back")
              if (settingsApplied) {
                settingsRollbackFile?.takeIf { it.exists() }?.let { rb ->
                  runCatching {
                    if (!rb.renameTo(settingsTargetFile)) {
                      rb.copyTo(settingsTargetFile, overwrite = true)
                      rb.delete()
                    }
                  }.onFailure { Timber.tag("RESTORE").e(it, "Settings rollback failed") }
                }
              }
              if (closedSingletonDb && preparedDbFile != null) {
                dbRollbackFile
                  ?.takeIf { it.exists() && BackupCoordinator.hasSqliteMagicHeader(it) }
                  ?.let { rollback ->
                    runCatching {
                      if (!rollback.renameTo(preparedDbFile)) {
                        rollback.copyTo(preparedDbFile, overwrite = true)
                        rollback.delete()
                      }
                    }.onFailure { rollbackErr ->
                      Timber.tag("RESTORE").e(rollbackErr, "Database rollback copy failed")
                    }
                  }
              }
              withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    safeString(context, R.string.restore_failed, "Restore failed"),
                    Toast.LENGTH_LONG,
                  )
                  .show()
                if (closedSingletonDb) {
                  delay(1200L)
                  // Restart cleanly because Room cannot reopen an invalidated closed singleton.
                  restartAppAfterRestore(context, clearQueue = false)
                }
              }
              return@withContext
            }
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          reportException(e)
          Timber.tag("RESTORE").e(e, "Failed to restore backup")
          withContext(Dispatchers.Main) {
            Toast.makeText(
                context,
                safeString(context, R.string.restore_failed, "Restore failed"),
                Toast.LENGTH_LONG,
              )
              .show()
          }
        } finally {
          tempDir.deleteRecursively()
          dbDirectoryStaging?.let { if (it.exists()) it.delete() }
          dbRollbackFile?.let { if (it.exists()) it.delete() }
          settingsRollbackFile?.let { if (it.exists()) it.delete() }
        }
      }
    }

  private fun safeString(context: Context, resId: Int, fallback: String): String =
    try {
      context.getString(resId)
    } catch (_: android.content.res.Resources.NotFoundException) {
      fallback
    }

  private fun applyRestoredSettings(context: Context, stagedSettingsTemp: java.io.File) {
    Timber.tag("RESTORE").i("Restoring settings to datastore")
    val datastoreDir = context.filesDir / "datastore"
    if (!datastoreDir.exists()) datastoreDir.mkdirs()
    val targetFile = datastoreDir / SETTINGS_FILENAME
    val staging = java.io.File(datastoreDir, ".$SETTINGS_FILENAME.tmp")
    stagedSettingsTemp.inputStream().use { input ->
      staging.outputStream().use { output ->
        input.copyTo(output)
        output.fd.sync()
      }
    }
    if (!staging.renameTo(targetFile)) {
      staging.copyTo(targetFile, overwrite = true)
      staging.delete()
    }
    java.io.File(context.filesDir, "clear_export_state").createNewFile()
  }

  private fun restartAppAfterRestore(context: Context, clearQueue: Boolean) {
    context.stopService(Intent(context, MusicService::class.java))
    if (clearQueue) {
      context.filesDir.resolve(PERSISTENT_QUEUE_FILE).delete()
    }
    val restartIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
      }
    context.startActivity(restartIntent)
    exitProcess(0)
  }

  suspend fun previewCsvFile(context: Context, uri: Uri): CsvImportState =
    withContext(Dispatchers.IO) {
      var csvState = CsvImportState()
      runCatching {
          context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader().useLines { linesSeq ->
              val rowsToPreviewRaw = linesSeq.take(6).toList()
              val previewRows = rowsToPreviewRaw.map { parseCsvLine(it) }
              val hasHeader = rowsToPreviewRaw.isNotEmpty() && rowsToPreviewRaw[0].contains(",")
              csvState =
                CsvImportState(
                  previewRows = previewRows,
                  hasHeader = hasHeader,
                )
            }
          }
        }
        .onFailure {
          reportException(it)
          withContext(Dispatchers.Main) {
            Toast.makeText(context, "Failed to preview CSV file", Toast.LENGTH_SHORT).show()
          }
        }
      csvState
    }

  suspend fun importPlaylistFromCsv(
    context: Context,
    uri: Uri,
    columnMapping: CsvImportState,
    onProgress: (Int) -> Unit = {},
    onLogUpdate: (List<ConvertedSongLog>) -> Unit = {},
  ): ArrayList<Song> =
    withContext(Dispatchers.IO) {
      val songs = arrayListOf<Song>()
      val recentLogs = mutableListOf<ConvertedSongLog>()

      runCatching {
          val totalLines =
            context.contentResolver.openInputStream(uri)?.use { stream ->
              stream.bufferedReader().useLines { it.count() }
            } ?: 0

          context.contentResolver.openInputStream(uri)?.use { stream ->
            val startIndex = if (columnMapping.hasHeader) 1 else 0
            val linesToProcess = totalLines - startIndex

            stream.bufferedReader().useLines { linesSeq ->
              linesSeq.drop(startIndex).forEachIndexed { index, line ->
                val parts = parseCsvLine(line)

                if (parts.isNotEmpty()) {
                  if (
                    columnMapping.artistColumnIndex < parts.size &&
                      columnMapping.titleColumnIndex < parts.size
                  ) {
                    val title = parts[columnMapping.titleColumnIndex].trim()
                    val artistStr = parts[columnMapping.artistColumnIndex].trim()
                    val url =
                      if (
                        columnMapping.urlColumnIndex >= 0 &&
                          columnMapping.urlColumnIndex < parts.size
                      ) {
                        parts[columnMapping.urlColumnIndex].trim()
                      } else {
                        ""
                      }

                    if (title.isNotEmpty() && artistStr.isNotEmpty()) {
                      val artists =
                        artistStr
                          .split(";", ",")
                          .map { it.trim() }
                          .filter { it.isNotEmpty() }
                          .map { ArtistEntity(id = "", name = it) }

                      val mockSong =
                        Song(
                          song =
                            SongEntity(
                              id = "",
                              title = title,
                            ),
                          artists = artists,
                        )
                      songs.add(mockSong)

                      val logEntry =
                        ConvertedSongLog(
                          title = title,
                          artists = artists.joinToString(", ") { it.name },
                        )
                      recentLogs.add(0, logEntry)
                      if (recentLogs.size > 3) {
                        recentLogs.removeAt(recentLogs.size - 1)
                      }
                    }
                  }
                }

                if (linesToProcess > 0) {
                  if (index % 50 == 0 || index == linesToProcess - 1) {
                    val progress = ((index + 1) * 100) / linesToProcess
                    val currentLogs = recentLogs.toList()
                    withContext(Dispatchers.Main) {
                      onLogUpdate(currentLogs)
                      onProgress(progress.coerceIn(0, 99))
                    }
                  }
                }
              }
            }
          }
        }
        .onFailure {
          reportException(it)
          Timber.tag("CSV_IMPORT").e(it, "CSV import failed")
          withContext(Dispatchers.Main) {
            Toast.makeText(context, "Failed to import CSV file", Toast.LENGTH_SHORT).show()
          }
        }

      withContext(Dispatchers.Main) {
        if (songs.isEmpty()) {
          Toast.makeText(
              context,
              "No songs found. Invalid file, or perhaps no song matches were found.",
              Toast.LENGTH_SHORT
            )
            .show()
        }
      }

      songs
    }

  suspend fun importPlaylistFromCsv(context: Context, uri: Uri): ArrayList<Song> {
    return importPlaylistFromCsv(context, uri, CsvImportState())
  }

  private fun parseCsvLine(line: String): List<String> {
    val result = mutableListOf<String>()
    var current = StringBuilder()
    var inQuotes = false

    for (char in line) {
      when {
        char == '"' -> inQuotes = !inQuotes
        char == ',' && !inQuotes -> {
          result.add(current.toString())
          current = StringBuilder()
        }
        else -> current.append(char)
      }
    }
    result.add(current.toString())
    return result.map { it.trim().trim('"') }
  }

  suspend fun loadM3UOnline(
    context: Context,
    uri: Uri,
  ): ArrayList<Song> =
    withContext(Dispatchers.IO) {
      val songs = ArrayList<Song>()

      runCatching {
        context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
          stream.bufferedReader().useLines { linesSeq ->
            val lines = linesSeq.iterator()
            if (lines.hasNext() && lines.next().startsWith("#EXTM3U")) {
              while (lines.hasNext()) {
                val rawLine = lines.next()
                if (rawLine.startsWith("#EXTINF:")) {
                  val artists =
                    rawLine
                      .substringAfter("#EXTINF:")
                      .substringAfter(',')
                      .substringBefore(" - ")
                      .split(';')
                  val title =
                    rawLine.substringAfter("#EXTINF:").substringAfter(',').substringAfter(" - ")

                  val mockSong =
                    Song(
                      song =
                        SongEntity(
                          id = "",
                          title = title,
                        ),
                      artists = artists.map { ArtistEntity("", it) },
                    )
                  songs.add(mockSong)
                }
              }
            }
          }
        }
      }

      withContext(Dispatchers.Main) {
        if (songs.isEmpty()) {
          Toast.makeText(
              context,
              "No songs found. Invalid file, or perhaps no song matches were found.",
              Toast.LENGTH_SHORT
            )
            .show()
        }
      }

      songs
    }

  companion object {
    const val SETTINGS_FILENAME = "settings.preferences_pb"
  }
}
