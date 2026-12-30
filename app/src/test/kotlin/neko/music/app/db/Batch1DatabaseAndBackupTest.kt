package neko.music.app.db

import android.content.Context
import android.net.Uri
import androidx.room.Room
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.shadows.ShadowLooper
import neko.music.app.db.entities.AlbumEntity
import neko.music.app.db.entities.SongEntity
import neko.music.app.utils.BackupCoordinator
import neko.music.app.viewmodels.BackupRestoreViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class Batch1DatabaseAndBackupTest {

  private lateinit var context: Context
  private lateinit var internalDb: InternalDatabase
  private lateinit var database: MusicDatabase

  @Before
  fun setup() {
    context = RuntimeEnvironment.getApplication()
    internalDb =
      Room.databaseBuilder(context, InternalDatabase::class.java, "test_batch1_${System.nanoTime()}.db")
        .allowMainThreadQueries()
        .build()
    database = MusicDatabase(internalDb)
  }

  @After
  fun teardown() {
    val dbFile = runCatching { internalDb.openHelper.writableDatabase.path?.let(::File) }.getOrNull()
    runCatching { internalDb.close() }
    dbFile?.let {
      it.delete()
      File("${it.path}-wal").delete()
      File("${it.path}-shm").delete()
    }
  }

  @Test
  fun albumsUploadedQueriesFilterByIsUploadedAndNotBookmarkedAt() = runBlocking {
    val now = LocalDateTime.of(2026, 12, 30, 10, 0, 0)

    database.insert(
      AlbumEntity(
        id = "uploaded_album_no_songs",
        title = "Uploaded Album No Songs",
        year = 2023,
        songCount = 0,
        duration = 0,
        lastUpdateTime = now,
        bookmarkedAt = null,
        isUploaded = true,
      )
    )
    database.insert(
      AlbumEntity(
        id = "uploaded_album",
        title = "Uploaded Album",
        year = 2024,
        songCount = 1,
        duration = 180,
        lastUpdateTime = now,
        bookmarkedAt = null,
        isUploaded = true,
      )
    )
    database.insert(
      AlbumEntity(
        id = "bookmarked_only_album",
        title = "Bookmarked Only Album",
        year = 2025,
        songCount = 1,
        duration = 200,
        lastUpdateTime = now,
        bookmarkedAt = now,
        isUploaded = false,
      )
    )
    database.insert(
      SongEntity(
        id = "uploaded_song",
        title = "Uploaded Track",
        albumId = "uploaded_album",
        totalPlayTime = 5000L,
      )
    )
    database.insert(
      SongEntity(
        id = "bookmarked_song",
        title = "Bookmarked Track",
        albumId = "bookmarked_only_album",
        totalPlayTime = 9000L,
      )
    )

    assertEquals(
      setOf("uploaded_album_no_songs", "uploaded_album"),
      database.albumsUploadedByCreateDateAsc().first().map { it.id }.toSet(),
    )
    assertEquals(
      setOf("uploaded_album_no_songs", "uploaded_album"),
      database.albumsUploadedByNameAsc().first().map { it.id }.toSet(),
    )
    assertEquals(
      setOf("uploaded_album_no_songs", "uploaded_album"),
      database.albumsUploadedByYearAsc().first().map { it.id }.toSet(),
    )
    assertEquals(
      setOf("uploaded_album_no_songs", "uploaded_album"),
      database.albumsUploadedBySongCountAsc().first().map { it.id }.toSet(),
    )
    assertEquals(
      setOf("uploaded_album_no_songs", "uploaded_album"),
      database.albumsUploadedByLengthAsc().first().map { it.id }.toSet(),
    )
    assertEquals(
      listOf("uploaded_album_no_songs", "uploaded_album"),
      database.albumsUploadedByPlayTimeAsc().first().map { it.id },
    )
    assertEquals(
      listOf("uploaded_album", "uploaded_album_no_songs"),
      database.albumsUploaded(neko.music.app.constants.AlbumSortType.PLAY_TIME, descending = true)
        .first()
        .map { it.id },
    )
  }

  private fun runOffMainThreadAndIdleLooper(block: suspend () -> Unit) {
    val error = AtomicReference<Throwable?>(null)
    val worker = Thread {
      try {
        runBlocking { block() }
      } catch (t: Throwable) {
        error.set(t)
      }
    }
    worker.start()
    while (worker.isAlive) {
      ShadowLooper.shadowMainLooper().idle()
      worker.join(20L)
    }
    ShadowLooper.shadowMainLooper().idle()
    error.get()?.let { throw it }
  }

  @Test
  fun restoreRejectsCorruptSqliteAndFutureSchemaWithoutClosingOpenDatabase() {
    runBlocking { database.insert(SongEntity(id = "keep_me", title = "Existing Song")) }
    val coordinator = BackupCoordinator(context, database)
    val viewModel = BackupRestoreViewModel(database, coordinator)

    // 1) Corrupt non-SQLite database inside backup archive
    val corruptZip = File(context.cacheDir, "corrupt_restore_${System.nanoTime()}.zip")
    ZipOutputStream(FileOutputStream(corruptZip)).use { zipOut ->
      zipOut.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
      zipOut.write("NOT_A_VALID_SQLITE_FILE".toByteArray())
      zipOut.closeEntry()
    }

    try {
      runOffMainThreadAndIdleLooper {
        viewModel.restore(context, Uri.fromFile(corruptZip))
      }
      assertTrue(database.openHelper.writableDatabase.isOpen)
      runBlocking { assertNotNull(database.song("keep_me").first()) }
    } finally {
      corruptZip.delete()
    }

    // 2) Valid SQLite header with future schema version > currentVersion
    val fakeDb = File(context.cacheDir, "future_ver_${System.nanoTime()}.db")
    val futureZip = File(context.cacheDir, "future_restore_${System.nanoTime()}.zip")
    try {
      val header = ByteArray(100)
      "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
      fakeDb.writeBytes(header)
      RandomAccessFile(fakeDb, "rw").use { raf ->
        raf.seek(60)
        raf.writeInt(9999)
      }
      assertTrue(BackupCoordinator.hasSqliteMagicHeader(fakeDb))
      assertEquals(9999, BackupCoordinator.readSqliteUserVersion(fakeDb))

      ZipOutputStream(FileOutputStream(futureZip)).use { zipOut ->
        zipOut.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
        zipOut.write(fakeDb.readBytes())
        zipOut.closeEntry()
      }

      runOffMainThreadAndIdleLooper {
        viewModel.restore(context, Uri.fromFile(futureZip))
      }
      assertTrue(database.openHelper.writableDatabase.isOpen)
      runBlocking { assertNotNull(database.song("keep_me").first()) }
    } finally {
      fakeDb.delete()
      futureZip.delete()
    }

    val emptyFile = File(context.cacheDir, "not_sqlite_${System.nanoTime()}.bin")
    try {
      emptyFile.writeText("plain text")
      assertFalse(BackupCoordinator.hasSqliteMagicHeader(emptyFile))
    } finally {
      emptyFile.delete()
    }
  }

  @Test
  fun restoreRejectsZeroByteDbEntryWithoutWipingQueueOrClosingDatabase() {
    runBlocking { database.insert(SongEntity(id = "keep_zero_test", title = "Keep Me")) }
    val coordinator = BackupCoordinator(context, database)
    val viewModel = BackupRestoreViewModel(database, coordinator)

    val queueFile = context.filesDir.resolve("persistent_queue.data")
    queueFile.writeText("active-queue")
    val zeroDbZip = File(context.cacheDir, "zero_db_restore_${System.nanoTime()}.zip")
    ZipOutputStream(FileOutputStream(zeroDbZip)).use { zipOut ->
      zipOut.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
      zipOut.closeEntry()
    }

    try {
      runOffMainThreadAndIdleLooper {
        viewModel.restore(context, Uri.fromFile(zeroDbZip))
      }
      assertTrue(database.openHelper.writableDatabase.isOpen)
      assertTrue(queueFile.exists())
      runBlocking { assertNotNull(database.song("keep_zero_test").first()) }
    } finally {
      zeroDbZip.delete()
      queueFile.delete()
    }
  }
}
