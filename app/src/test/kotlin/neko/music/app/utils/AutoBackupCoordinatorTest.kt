package neko.music.app.utils

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import neko.music.app.constants.AutoBackupDirectoryUriKey
import neko.music.app.constants.LastAutoBackupErrorKey
import neko.music.app.constants.LastAutoBackupTimestampKey
import neko.music.app.db.InternalDatabase
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.PlaylistEntity
import neko.music.app.db.entities.SongEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class AutoBackupCoordinatorTest {
  private lateinit var context: Context
  private lateinit var internalDb: InternalDatabase
  private lateinit var database: MusicDatabase
  private lateinit var backupDir: File

  @Before
  fun setup(): Unit = runBlocking {
    context = RuntimeEnvironment.getApplication()
    internalDb =
      Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    database = MusicDatabase(internalDb)
    backupDir = File(context.cacheDir, "test_auto_backups_${System.nanoTime()}").apply { mkdirs() }
    context.dataStore.edit { it.clear() }
    WorkManagerTestInitHelper.initializeTestWorkManager(
      context,
      Configuration.Builder().build(),
    )
  }

  @After
  fun teardown(): Unit = runBlocking {
    runCatching { AutoBackupScheduler.cancel(context) }
    context.dataStore.edit { it.clear() }
    internalDb.close()
    backupDir.deleteRecursively()
  }

  private fun epochMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
    LocalDateTime.of(year, month, day, hour, minute)
      .atZone(ZoneId.systemDefault())
      .toInstant()
      .toEpochMilli()

  private fun writeValidZip(file: File, dbPayload: String = "SQLite format 3\u0000dummy_db") {
    ZipOutputStream(file.outputStream().buffered()).use { zip ->
      zip.putNextEntry(ZipEntry(BackupCoordinator.SETTINGS_FILENAME))
      zip.write("prefs".toByteArray())
      zip.closeEntry()

      zip.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
      zip.write(dbPayload.toByteArray(Charsets.US_ASCII))
      zip.closeEntry()
    }
  }

  @Test
  fun automaticBackupGeneration_createsTimestampedValidBackup_andUpdatesTimestamp(): Unit =
    runBlocking {
      val now = epochMillis(2026, 12, 13, 20, 0)
      val coordinator =
        BackupCoordinator(
          context = context,
          database = database,
          archiveWriter = { temp -> writeValidZip(temp) },
          archiveValidator = BackupCoordinator::validateBackupArchive,
          nowProvider = { now },
        )

      val result = coordinator.runAutomaticBackup(overrideLocalDir = backupDir)
      assertTrue(result is AutoBackupResult.Success)
      val success = result as AutoBackupResult.Success
      assertEquals("neko_backup_2026-12-13_20-00.backup", success.fileName)
      assertEquals(now, success.timestampMillis)

      val savedFile = File(backupDir, success.fileName)
      assertTrue(savedFile.exists())
      assertTrue(BackupCoordinator.validateBackupArchive(savedFile))

      val prefs = context.dataStore.data.first()
      assertEquals(now, prefs[LastAutoBackupTimestampKey])
      assertEquals("", prefs[LastAutoBackupErrorKey])
    }

  @Test
  fun fourFileRetention_deletesOnlyOldestAutomaticBackup_andPreservesManualBackups(): Unit =
    runBlocking {
      val manualInside = File(backupDir, "Neko Music_20261209120000.backup").apply { writeText("manual") }
      val outsideDir = File(context.cacheDir, "outside_backups_${System.nanoTime()}").apply { mkdirs() }
      val outsideFile = File(outsideDir, "neko_backup_2026-12-01_10-00.backup").apply { writeText("outside") }

      val timestamps =
        listOf(
          epochMillis(2026, 12, 10, 20, 0),
          epochMillis(2026, 12, 11, 20, 0),
          epochMillis(2026, 12, 12, 20, 0),
          epochMillis(2026, 12, 13, 20, 0),
          epochMillis(2026, 12, 14, 20, 0),
        )

      var index = 0
      val coordinator =
        BackupCoordinator(
          context = context,
          database = database,
          archiveWriter = { temp -> writeValidZip(temp) },
          archiveValidator = BackupCoordinator::validateBackupArchive,
          nowProvider = { timestamps[index++] },
        )

      repeat(5) {
        val res = coordinator.runAutomaticBackup(overrideLocalDir = backupDir)
        assertTrue(res is AutoBackupResult.Success)
        // Ensure deterministic lastModified ordering in test
        val created = File(backupDir, (res as AutoBackupResult.Success).fileName)
        created.setLastModified(timestamps[it])
      }

      val remainingAuto =
        backupDir.listFiles()!!.filter { BackupCoordinator.AUTO_BACKUP_FILE_REGEX.matches(it.name) }
      assertEquals(4, remainingAuto.size)
      assertFalse(File(backupDir, "neko_backup_2026-12-10_20-00.backup").exists())
      assertTrue(File(backupDir, "neko_backup_2026-12-11_20-00.backup").exists())
      assertTrue(File(backupDir, "neko_backup_2026-12-14_20-00.backup").exists())
      assertTrue(manualInside.exists())
      assertTrue(outsideFile.exists())
      outsideDir.deleteRecursively()
    }

  @Test
  fun failedBackupCreation_preservesExistingBackups_andKeepsLastSuccessTimestamp(): Unit =
    runBlocking {
      val initialTimestamp = epochMillis(2026, 12, 10, 20, 0)
      context.dataStore.edit { it[LastAutoBackupTimestampKey] = initialTimestamp }
      val existing = File(backupDir, "neko_backup_2026-12-10_20-00.backup").apply {
        writeValidZip(this)
      }

      val coordinator =
        BackupCoordinator(
          context = context,
          database = database,
          archiveWriter = { throw IOException("Disk write failure") },
          archiveValidator = BackupCoordinator::validateBackupArchive,
          nowProvider = { epochMillis(2026, 12, 11, 20, 0) },
        )

      val result = coordinator.runAutomaticBackup(overrideLocalDir = backupDir)
      assertTrue(result is AutoBackupResult.Failure)
      assertTrue((result as AutoBackupResult.Failure).retryable)
      assertTrue(existing.exists())

      val prefs = context.dataStore.data.first()
      assertEquals(initialTimestamp, prefs[LastAutoBackupTimestampKey])
      assertTrue(prefs[LastAutoBackupErrorKey].orEmpty().isNotBlank())
    }

  @Test
  fun invalidBackupValidation_preservesExistingBackups_andKeepsLastSuccessTimestamp(): Unit =
    runBlocking {
      val initialTimestamp = epochMillis(2026, 12, 10, 20, 0)
      context.dataStore.edit { it[LastAutoBackupTimestampKey] = initialTimestamp }
      val existing = File(backupDir, "neko_backup_2026-12-10_20-00.backup").apply {
        writeValidZip(this)
      }

      val coordinator =
        BackupCoordinator(
          context = context,
          database = database,
          archiveWriter = { temp -> temp.writeText("corrupt-not-a-zip") },
          archiveValidator = BackupCoordinator::validateBackupArchive,
          nowProvider = { epochMillis(2026, 12, 11, 20, 0) },
        )

      val result = coordinator.runAutomaticBackup(overrideLocalDir = backupDir)
      assertTrue(result is AutoBackupResult.Failure)
      assertTrue(existing.exists())
      assertEquals(1, backupDir.listFiles()!!.size)
      assertEquals(initialTimestamp, context.dataStore.data.first()[LastAutoBackupTimestampKey])
    }

  @Test
  fun directoryPermissionFailure_preservesExistingBackups_andMarksNonRetryable(): Unit =
    runBlocking {
      val initialTimestamp = epochMillis(2026, 12, 10, 20, 0)
      context.dataStore.edit {
        it[LastAutoBackupTimestampKey] = initialTimestamp
        it[AutoBackupDirectoryUriKey] = "content://com.android.externalstorage.documents/tree/primary%3ABackups"
      }

      val coordinator =
        BackupCoordinator(
          context = context,
          database = database,
          archiveWriter = { temp -> writeValidZip(temp) },
          archiveValidator = BackupCoordinator::validateBackupArchive,
          nowProvider = { epochMillis(2026, 12, 11, 20, 0) },
        )

      // No persisted URI permission granted in Robolectric ContentResolver -> SecurityException
      val result = coordinator.runAutomaticBackup()
      assertTrue(result is AutoBackupResult.Failure)
      assertFalse((result as AutoBackupResult.Failure).retryable)
      assertEquals(initialTimestamp, context.dataStore.data.first()[LastAutoBackupTimestampKey])
    }

  @Test
  fun concurrentBackups_areSerializedWithoutOverwriting(): Unit = runBlocking {
    val firstStarted = CompletableDeferred<Unit>()
    val releaseFirst = CompletableDeferred<Unit>()
    var callCount = 0
    val now = epochMillis(2026, 12, 13, 20, 0)

    val coordinator =
      BackupCoordinator(
        context = context,
        database = database,
        archiveWriter = { temp ->
          val current = ++callCount
          if (current == 1) {
            firstStarted.complete(Unit)
            releaseFirst.await()
          }
          writeValidZip(temp)
        },
        archiveValidator = BackupCoordinator::validateBackupArchive,
        nowProvider = { now },
      )

    val job1 = async { coordinator.runAutomaticBackup(overrideLocalDir = backupDir) }
    firstStarted.await()
    val job2 = async { coordinator.runAutomaticBackup(overrideLocalDir = backupDir) }
    releaseFirst.complete(Unit)

    val results = listOf(job1, job2).awaitAll()
    assertTrue(results.all { it is AutoBackupResult.Success })
    assertEquals(2, backupDir.listFiles()!!.size)
  }

  @Test
  fun scheduler_reschedulesOnFrequencyChange_preventsDuplicates_andCancelsOnDisable(): Unit =
    runBlocking {
      val wm = WorkManager.getInstance(context)

      AutoBackupScheduler.schedulePeriodic(context, AutoBackupFrequency.EVERY_12_HOURS.hours)
      val infos12 = wm.getWorkInfosForUniqueWork(AutoBackupScheduler.UNIQUE_PERIODIC_WORK_NAME).get()
      assertEquals(1, infos12.size)
      val id12 = infos12.first().id

      AutoBackupScheduler.schedulePeriodic(context, AutoBackupFrequency.EVERY_7_DAYS.hours)
      val infos7d = wm.getWorkInfosForUniqueWork(AutoBackupScheduler.UNIQUE_PERIODIC_WORK_NAME).get()
      assertEquals(1, infos7d.size)
      assertEquals(id12, infos7d.first().id)
      assertEquals(WorkInfo.State.ENQUEUED, infos7d.first().state)

      // Existing file must survive cancellation
      val existing = File(backupDir, "neko_backup_2026-12-13_20-00.backup").apply {
        writeValidZip(this)
      }
      AutoBackupScheduler.cancel(context)
      val infosCancelled =
        wm.getWorkInfosForUniqueWork(AutoBackupScheduler.UNIQUE_PERIODIC_WORK_NAME).get()
      assertEquals(WorkInfo.State.CANCELLED, infosCancelled.first().state)
      assertTrue(existing.exists())
    }

  @Test
  fun generatedBackupArchive_isCompatibleWithNekoRestoreFormat(): Unit = runBlocking {
    database.insert(SongEntity(id = "liked_1", title = "Liked Song", liked = true, likedDate = LocalDateTime.now()))
    database.insert(PlaylistEntity(id = "pl_1", name = "My Playlist"))

    val dbFile = File(context.cacheDir, "compat_source_${System.nanoTime()}.db")
    val fileDb =
      Room.databaseBuilder(context, InternalDatabase::class.java, dbFile.absolutePath)
        .allowMainThreadQueries()
        .build()
    fileDb.dao.insert(SongEntity(id = "liked_1", title = "Liked Song", liked = true, likedDate = LocalDateTime.now()))
    fileDb.dao.insert(PlaylistEntity(id = "pl_1", name = "My Playlist"))

    val musicFileDb = MusicDatabase(fileDb)
    val coordinator = BackupCoordinator(context, musicFileDb)
    val result = coordinator.runAutomaticBackup(overrideLocalDir = backupDir)
    fileDb.close()
    dbFile.delete()

    assertTrue(result is AutoBackupResult.Success)
    val archiveFile = File(backupDir, (result as AutoBackupResult.Success).fileName)
    assertTrue(BackupCoordinator.validateBackupArchive(archiveFile))

    var hasDbEntry = false
    ZipInputStream(archiveFile.inputStream().buffered()).use { zipIn ->
      var entry = zipIn.nextEntry
      while (entry != null) {
        if (entry.name == InternalDatabase.DB_NAME) {
          hasDbEntry = true
        }
        entry = zipIn.nextEntry
      }
    }
    assertTrue(hasDbEntry)
  }
}
