package neko.music.app.utils

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import neko.music.app.constants.AutoBackupDirectoryUriKey
import neko.music.app.constants.LastAutoBackupErrorKey
import neko.music.app.constants.LastAutoBackupTimestampKey
import neko.music.app.db.InternalDatabase
import neko.music.app.db.MusicDatabase
import neko.music.app.extensions.div
import timber.log.Timber

sealed class AutoBackupResult {
  data class Success(val fileName: String, val timestampMillis: Long) : AutoBackupResult()

  data class Failure(
    val message: String,
    val retryable: Boolean,
    val cause: Throwable? = null,
  ) : AutoBackupResult()
}

enum class AutoBackupFrequency(val hours: Int) {
  EVERY_12_HOURS(12),
  EVERY_24_HOURS(24),
  EVERY_7_DAYS(168);

  companion object {
    fun fromHours(hours: Int): AutoBackupFrequency =
      entries.find { it.hours == hours } ?: EVERY_24_HOURS
  }
}

@Singleton
class BackupCoordinator
internal constructor(
  @ApplicationContext private val context: Context,
  private val database: MusicDatabase,
  private val archiveWriter: suspend (File) -> Unit,
  private val archiveValidator: (File) -> Boolean,
  private val nowProvider: () -> Long,
) {
  @Inject
  constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
  ) : this(
    context = context,
    database = database,
    archiveWriter = { tempFile -> writeDefaultBackupArchive(context, database, tempFile) },
    archiveValidator = { file -> validateBackupArchive(file) },
    nowProvider = { System.currentTimeMillis() },
  )

  private val backupMutex = Mutex()

  suspend fun <T> withBackupLock(block: suspend () -> T): T = backupMutex.withLock { block() }

  suspend fun createManualBackup(uri: Uri): Result<Unit> =
    withContext(Dispatchers.IO) {
      backupMutex.withLock {
        runCatching {
          context.applicationContext.contentResolver.openOutputStream(uri)?.use { out ->
            writeArchiveToStream(context, database, out)
          } ?: throw IOException("Unable to open output stream for $uri")
          Unit
        }
      }
    }

  suspend fun runAutomaticBackup(
    overrideLocalDir: File? = null,
  ): AutoBackupResult =
    withContext(Dispatchers.IO) {
      backupMutex.withLock {
        val nowMillis = nowProvider()
        val tempFile = File(context.cacheDir, "auto_backup_temp_$nowMillis.backup")
        try {
          archiveWriter(tempFile)

          if (!archiveValidator(tempFile)) {
            val msg = "Generated backup failed validation"
            Timber.tag(TAG).e(msg)
            recordFailure(msg)
            return@withLock AutoBackupResult.Failure(msg, retryable = true)
          }

          val prefs = context.dataStore.data.first()
          val directoryUriStr =
            if (overrideLocalDir == null) prefs[AutoBackupDirectoryUriKey].orEmpty() else ""

          val savedFileName =
            if (directoryUriStr.isNotBlank()) {
              persistToSafDirectory(
                treeUri = Uri.parse(directoryUriStr),
                tempFile = tempFile,
                nowMillis = nowMillis,
              )
            } else {
              val targetDir = overrideLocalDir ?: defaultAutoBackupDir(context)
              persistToLocalDirectory(
                targetDir = targetDir,
                tempFile = tempFile,
                nowMillis = nowMillis,
              )
            }

          context.dataStore.edit { settings ->
            settings[LastAutoBackupTimestampKey] = nowMillis
            settings[LastAutoBackupErrorKey] = ""
          }

          Timber.tag(TAG).i("Automatic backup completed: $savedFileName")
          AutoBackupResult.Success(fileName = savedFileName, timestampMillis = nowMillis)
        } catch (e: SecurityException) {
          val msg = e.message ?: "Backup directory permission was revoked"
          Timber.tag(TAG).e(e, msg)
          recordFailure(msg)
          AutoBackupResult.Failure(msg, retryable = false, cause = e)
        } catch (e: IOException) {
          val msg = e.message ?: "I/O error during automatic backup"
          Timber.tag(TAG).e(e, msg)
          recordFailure(msg)
          AutoBackupResult.Failure(msg, retryable = true, cause = e)
        } catch (e: Exception) {
          val msg = e.message ?: "Unexpected error during automatic backup"
          Timber.tag(TAG).e(e, msg)
          recordFailure(msg)
          AutoBackupResult.Failure(msg, retryable = true, cause = e)
        } finally {
          if (tempFile.exists()) {
            tempFile.delete()
          }
        }
      }
    }

  private suspend fun recordFailure(message: String) {
    runCatching {
      context.dataStore.edit { settings -> settings[LastAutoBackupErrorKey] = message }
    }
  }

  private fun persistToLocalDirectory(
    targetDir: File,
    tempFile: File,
    nowMillis: Long,
  ): String {
    if (!targetDir.exists() && !targetDir.mkdirs()) {
      throw IOException("Failed to create automatic backup directory: ${targetDir.absolutePath}")
    }
    if (!targetDir.isDirectory || !targetDir.canWrite()) {
      throw SecurityException("Automatic backup directory is not writable: ${targetDir.absolutePath}")
    }
    if (targetDir.usableSpace < tempFile.length() + MIN_FREE_SPACE_BYTES) {
      throw IOException("Insufficient storage space for automatic backup")
    }

    val existingNames = targetDir.listFiles()?.map { it.name }?.toSet().orEmpty()
    val fileName = buildAutoBackupFileName(nowMillis, existingNames)
    val stagingFile = File(targetDir, ".$fileName.tmp")
    val destFile = File(targetDir, fileName)

    try {
      tempFile.inputStream().use { input ->
        stagingFile.outputStream().use { output ->
          input.copyTo(output)
          output.fd.sync()
        }
      }

      if (!stagingFile.exists() || stagingFile.length() != tempFile.length()) {
        throw IOException("Backup staging verification failed for $fileName")
      }

      if (!stagingFile.renameTo(destFile)) {
        stagingFile.copyTo(destFile, overwrite = true)
        stagingFile.delete()
      }

      if (!destFile.exists() || destFile.length() != tempFile.length()) {
        destFile.delete()
        throw IOException("Backup persistence verification failed for $fileName")
      }
    } finally {
      if (stagingFile.exists()) {
        stagingFile.delete()
      }
    }

    enforceLocalRetention(targetDir)
    return fileName
  }

  private fun enforceLocalRetention(targetDir: File) {
    val autoBackups =
      targetDir
        .listFiles()
        ?.filter { it.isFile && AUTO_BACKUP_FILE_REGEX.matches(it.name) }
        ?.sortedWith(
          compareByDescending<File> { it.lastModified() }.thenByDescending { it.name }
        )
        .orEmpty()

    autoBackups.drop(MAX_RETAINED_AUTO_BACKUPS).forEach { oldFile ->
      if (!oldFile.delete()) {
        Timber.tag(TAG).w("Failed to delete old automatic backup: ${oldFile.name}")
      } else {
        Timber.tag(TAG).d("Deleted old automatic backup: ${oldFile.name}")
      }
    }
  }

  private fun persistToSafDirectory(
    treeUri: Uri,
    tempFile: File,
    nowMillis: Long,
  ): String {
    val resolver = context.contentResolver
    val hasPersistedPermission =
      resolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }
    if (!hasPersistedPermission) {
      throw SecurityException("Storage permission for the selected backup folder was revoked")
    }

    val rootDoc =
      DocumentFile.fromTreeUri(context, treeUri)
        ?: throw IOException("Selected backup folder is unavailable")
    if (!rootDoc.exists() || !rootDoc.isDirectory || !rootDoc.canWrite()) {
      throw SecurityException("Selected backup folder is not writable")
    }

    val autoBackupDoc = ensureStorageSubfolders(rootDoc)
    val existingDocs = autoBackupDoc.listFiles().toList()
    val existingNames = existingDocs.mapNotNull { it.name }.toSet()
    val fileName = buildAutoBackupFileName(nowMillis, existingNames)

    val createdDoc =
      autoBackupDoc.createFile("application/octet-stream", fileName)
        ?: throw IOException("Failed to create backup file in selected folder")

    if (createdDoc.name != fileName) {
      runCatching { createdDoc.renameTo(fileName) }
    }

    try {
      resolver.openOutputStream(createdDoc.uri)?.use { output ->
        tempFile.inputStream().use { input -> input.copyTo(output) }
        output.flush()
      } ?: throw IOException("Failed to open output stream for $fileName")

      val persistedSize =
        resolver.openInputStream(createdDoc.uri)?.use { input ->
          val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
          var total = 0L
          while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
          }
          total
        } ?: 0L

      if (persistedSize != tempFile.length()) {
        throw IOException("Persisted SAF backup size mismatch ($persistedSize != ${tempFile.length()})")
      }
    } catch (e: Exception) {
      runCatching { createdDoc.delete() }
      throw e
    }

    enforceSafRetention(autoBackupDoc)
    return createdDoc.name ?: fileName
  }

  private fun enforceSafRetention(rootDoc: DocumentFile) {
    val autoBackups =
      rootDoc
        .listFiles()
        .filter { doc ->
          val name = doc.name ?: return@filter false
          doc.isFile && AUTO_BACKUP_FILE_REGEX.matches(name)
        }
        .sortedWith(
          compareByDescending<DocumentFile> { it.lastModified() }
            .thenByDescending { it.name.orEmpty() }
        )

    autoBackups.drop(MAX_RETAINED_AUTO_BACKUPS).forEach { oldDoc ->
      if (!oldDoc.delete()) {
        Timber.tag(TAG).w("Failed to delete old SAF automatic backup: ${oldDoc.name}")
      } else {
        Timber.tag(TAG).d("Deleted old SAF automatic backup: ${oldDoc.name}")
      }
    }
  }

  companion object {
    private const val TAG = "AutoBackup"
    const val SETTINGS_FILENAME = "settings.preferences_pb"
    const val MAX_RETAINED_AUTO_BACKUPS = 4
    const val AUTO_BACKUP_SUBFOLDER = "autobackup"
    const val DOWNLOAD_SUBFOLDER = "downloads"
    private const val MIN_FREE_SPACE_BYTES = 512L * 1024L

    fun ensureStorageSubfolders(context: Context, treeUri: Uri): DocumentFile {
      val rootDoc =
        DocumentFile.fromTreeUri(context, treeUri)
          ?: throw IOException("Selected backup folder is unavailable")
      return ensureStorageSubfolders(rootDoc)
    }

    private fun ensureStorageSubfolders(rootDoc: DocumentFile): DocumentFile {
      val autoBackupDir =
        rootDoc.findFile(AUTO_BACKUP_SUBFOLDER)?.takeIf { it.isDirectory }
          ?: rootDoc.createDirectory(AUTO_BACKUP_SUBFOLDER)
          ?: throw IOException("Failed to create $AUTO_BACKUP_SUBFOLDER subfolder")
      if (rootDoc.findFile(DOWNLOAD_SUBFOLDER)?.isDirectory != true) {
        rootDoc.createDirectory(DOWNLOAD_SUBFOLDER)
      }
      return autoBackupDir
    }
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val FILENAME_FORMATTER: DateTimeFormatter =
      DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")
    private val SECOND_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("ss")
    val AUTO_BACKUP_FILE_REGEX =
      Regex("^neko_backup_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}(?:[_-]\\d+)?\\.backup$")

    fun defaultAutoBackupDir(context: Context): File =
      File(context.getExternalFilesDir(null) ?: context.filesDir, "autobackup")

    fun buildAutoBackupFileName(nowMillis: Long, existingNames: Set<String>): String {
      val dateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
      val basePrefix = "neko_backup_${dateTime.format(FILENAME_FORMATTER)}"
      val candidate = "$basePrefix.backup"
      if (candidate !in existingNames) return candidate

      val withSeconds = "${basePrefix}_${dateTime.format(SECOND_FORMATTER)}.backup"
      if (withSeconds !in existingNames) return withSeconds

      var suffix = 1
      while (true) {
        val numbered = "$basePrefix-$suffix.backup"
        if (numbered !in existingNames) return numbered
        suffix++
      }
    }

    suspend fun writeDefaultBackupArchive(
      context: Context,
      database: MusicDatabase,
      targetFile: File,
    ) {
      targetFile.outputStream().buffered().use { out ->
        writeArchiveToStream(context, database, out)
      }
    }

    private fun writeArchiveToStream(
      context: Context,
      database: MusicDatabase,
      outputStream: OutputStream,
    ) {
      ZipOutputStream(outputStream.buffered()).use { zipOut ->
        val settingsFile = context.filesDir / "datastore" / SETTINGS_FILENAME
        if (settingsFile.exists()) {
          settingsFile.inputStream().buffered().use { inputStream ->
            zipOut.putNextEntry(ZipEntry(SETTINGS_FILENAME))
            inputStream.copyTo(zipOut)
            zipOut.closeEntry()
          }
        }
        database.checkpoint()
        FileInputStream(database.openHelper.writableDatabase.path).use { inputStream ->
          zipOut.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
          inputStream.copyTo(zipOut)
          zipOut.closeEntry()
        }
      }
    }

    fun hasSqliteMagicHeader(file: File): Boolean {
      if (!file.exists() || file.length() < SQLITE_MAGIC.size) return false
      return runCatching {
        file.inputStream().buffered().use { input ->
          val header = ByteArray(SQLITE_MAGIC.size)
          val bytesRead = input.read(header)
          bytesRead == SQLITE_MAGIC.size && header.contentEquals(SQLITE_MAGIC)
        }
      }.getOrDefault(false)
    }

    fun readSqliteUserVersion(file: File): Int? {
      if (!hasSqliteMagicHeader(file) || file.length() < 64) return null
      return runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
          raf.seek(60)
          raf.readInt()
        }
      }.getOrNull()
    }

    fun validateBackupArchive(file: File): Boolean {
      if (!file.exists() || file.length() <= 0L) return false
      return runCatching {
          var foundDb = false
          var dbHeaderValid = false
          ZipInputStream(file.inputStream().buffered()).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
              when (entry.name) {
                InternalDatabase.DB_NAME -> {
                  foundDb = true
                  val header = ByteArray(SQLITE_MAGIC.size)
                  val bytesRead = zipIn.read(header)
                  dbHeaderValid =
                    bytesRead == SQLITE_MAGIC.size && header.contentEquals(SQLITE_MAGIC)
                  if (!dbHeaderValid) return false
                  val drain = ByteArray(DEFAULT_BUFFER_SIZE)
                  while (zipIn.read(drain) > 0) {
                    // Drain entry to verify compressed stream integrity
                  }
                }
                SETTINGS_FILENAME -> {
                  val drain = ByteArray(DEFAULT_BUFFER_SIZE)
                  while (zipIn.read(drain) > 0) {
                    // Verify compressed stream integrity
                  }
                }
              }
              zipIn.closeEntry()
              entry = zipIn.nextEntry
            }
          }
          foundDb && dbHeaderValid
        }
        .getOrDefault(false)
    }
  }
}
