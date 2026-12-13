package neko.music.app.db

import androidx.room.Room
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import neko.music.app.db.entities.SongEntity
import neko.music.core.repository.SongRepositoryImpl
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
class LikedSongsDaoOrderingTest {
  private lateinit var database: InternalDatabase
  private lateinit var musicDatabase: MusicDatabase
  private lateinit var dao: DatabaseDao

  @Before
  fun setup() {
    database =
      Room.inMemoryDatabaseBuilder(
          RuntimeEnvironment.getApplication(),
          InternalDatabase::class.java,
        )
        .allowMainThreadQueries()
        .build()
    musicDatabase = MusicDatabase(database)
    dao = database.dao
  }

  @After
  fun teardown() {
    database.close()
  }

  @Test
  fun likedSongsByCreateDateAsc_ordersDeterministicallyByRowIdForIdenticalTimestamps() = runBlocking {
    val sharedTimestamp = LocalDateTime.of(2026, 12, 1, 12, 0, 0)

    dao.insert(
      SongEntity(id = "song_z", title = "Zeta", liked = true, likedDate = sharedTimestamp)
    )
    dao.insert(
      SongEntity(id = "song_a", title = "Alpha", liked = true, likedDate = sharedTimestamp)
    )
    dao.insert(
      SongEntity(id = "song_m", title = "Mu", liked = true, likedDate = sharedTimestamp)
    )

    val liked = dao.likedSongsByCreateDateAsc().first()
    assertEquals(listOf("song_z", "song_a", "song_m"), liked.map { it.id })
  }

  @Test
  fun unlikingOneSong_doesNotAffectOtherLikedSongs() = runBlocking {
    val t1 = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    val t2 = LocalDateTime.of(2026, 12, 1, 11, 0, 0)
    val song1 = SongEntity(id = "s1", title = "One", liked = true, likedDate = t1)
    val song2 = SongEntity(id = "s2", title = "Two", liked = true, likedDate = t2)

    dao.insert(song1)
    dao.insert(song2)
    dao.update(song1.localToggleLike())

    val remaining = dao.likedSongsByCreateDateAsc().first()
    assertEquals(listOf("s2"), remaining.map { it.id })
    assertTrue(remaining.first().song.liked)
    assertFalse(dao.song("s1").first()!!.song.liked)
  }

  @Test
  fun likedSongs_surviveRepositoryAndDatabaseRecreation(): Unit = runBlocking {
    val context = RuntimeEnvironment.getApplication()
    val dbFile = File(context.cacheDir, "liked_songs_persistence_test.db")
    if (dbFile.exists()) dbFile.delete()

    val t1 = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    val db1 =
      Room.databaseBuilder(context, InternalDatabase::class.java, dbFile.absolutePath)
        .allowMainThreadQueries()
        .build()
    val repo1 = SongRepositoryImpl(MusicDatabase(db1))
    db1.dao.insert(SongEntity(id = "persist_1", title = "Persist 1", liked = true, likedDate = t1))
    db1.dao.insert(SongEntity(id = "persist_2", title = "Persist 2", liked = true, likedDate = t1.plusSeconds(5)))
    assertEquals(2, repo1.getLikedSongs().first().size)
    db1.close()

    // Reopen database & recreate repository (simulating process/repository recreation)
    val db2 =
      Room.databaseBuilder(context, InternalDatabase::class.java, dbFile.absolutePath)
        .allowMainThreadQueries()
        .build()
    val repo2 = SongRepositoryImpl(MusicDatabase(db2))
    val restored = repo2.getLikedSongs().first()
    assertEquals(listOf("persist_1", "persist_2"), restored.map { it.id })
    db2.close()
    dbFile.delete()
  }
}
