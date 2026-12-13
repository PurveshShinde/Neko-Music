package neko.music.app.utils

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import com.music.innertube.models.Artist
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import neko.music.app.constants.InnerTubeCookieKey
import neko.music.app.constants.LastFullSyncKey
import neko.music.app.constants.PlaylistSongSortDescendingKey
import neko.music.app.constants.PlaylistSongSortType
import neko.music.app.constants.PlaylistSongSortTypeKey
import neko.music.app.db.InternalDatabase
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.PlaylistEntity
import neko.music.app.db.entities.PlaylistSongMap
import neko.music.app.db.entities.SongEntity
import neko.music.app.spotifyimport.SpotifyImportRepository
import neko.music.app.viewmodels.LocalPlaylistViewModel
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
@Config(manifest = Config.NONE, sdk = [33])
class SyncUtilsLikedSongsTest {
  private lateinit var context: Context
  private lateinit var internalDb: InternalDatabase
  private lateinit var database: MusicDatabase

  private class FakeSyncRemoteGateway : SyncRemoteGateway {
    var likedSongsResult: Result<List<SongItem>> = Result.success(emptyList())
    var likeVideoHandler: suspend (String, Boolean) -> Result<Unit> = { _, _ -> Result.success(Unit) }
    var librarySongsResult: Result<List<SongItem>> = Result.success(emptyList())
    var savedPlaylistsResult: Result<List<PlaylistItem>> = Result.success(emptyList())
    var playlistSongsResult: Result<List<SongItem>> = Result.success(emptyList())
    val pushedLikes = mutableListOf<Pair<String, Boolean>>()

    override suspend fun fetchLikedSongs(): Result<List<SongItem>> = likedSongsResult

    override suspend fun likeVideo(videoId: String, like: Boolean): Result<Unit> {
      pushedLikes.add(videoId to like)
      return likeVideoHandler(videoId, like)
    }

    override suspend fun fetchLibrarySongs(): Result<List<SongItem>> = librarySongsResult

    override suspend fun fetchSavedPlaylists(): Result<List<PlaylistItem>> = savedPlaylistsResult

    override suspend fun fetchPlaylistSongs(browseId: String): Result<List<SongItem>> =
      playlistSongsResult
  }

  private fun makeSongItem(id: String, title: String = "Title $id"): SongItem =
    SongItem(
      id = id,
      title = title,
      artists = listOf(Artist(name = "Artist", id = "art_$id")),
      duration = 180,
      thumbnail = "https://example.com/$id.jpg",
    )

  private fun makePlaylistItem(id: String, title: String = "Playlist $id"): PlaylistItem =
    PlaylistItem(
      id = id,
      title = title,
      author = Artist(name = "Author", id = "auth_$id"),
      songCountText = "5 songs",
      thumbnail = "https://example.com/$id.jpg",
      playEndpoint = null,
      shuffleEndpoint = null,
      radioEndpoint = null,
      isEditable = true,
    )

  @Before
  fun setup(): Unit = runBlocking {
    context = RuntimeEnvironment.getApplication()
    internalDb =
      Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    database = MusicDatabase(internalDb)
    context.dataStore.edit { prefs ->
      prefs[InnerTubeCookieKey] = "SAPISID=test_cookie_value"
      prefs[LastFullSyncKey] = 0L
    }
  }

  @After
  fun teardown(): Unit = runBlocking {
    context.dataStore.edit { it.clear() }
    internalDb.close()
  }

  @Test
  fun existingLocalLikes_surviveEmptyRemoteResponse() = runBlocking {
    val t1 = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    database.insert(SongEntity(id = "local_1", title = "Song 1", liked = true, likedDate = t1))
    database.insert(SongEntity(id = "local_2", title = "Song 2", liked = true, likedDate = t1.plusSeconds(1)))
    context.dataStore.edit { it[LastFullSyncKey] = t1.plusSeconds(100).toEpochSecond(ZoneOffset.UTC) }

    val gateway = FakeSyncRemoteGateway().apply { likedSongsResult = Result.success(emptyList()) }
    val syncUtils = SyncUtils(context, database, gateway)

    val succeeded = syncUtils.syncLikedSongsSuspend()
    assertFalse(succeeded)

    val liked = database.likedSongsByCreateDateAsc().first()
    assertEquals(listOf("local_1", "local_2"), liked.map { it.id })
  }

  @Test
  fun existingLocalLikes_surviveFailedNetworkRequest() = runBlocking {
    val t1 = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    database.insert(SongEntity(id = "local_1", title = "Song 1", liked = true, likedDate = t1))
    context.dataStore.edit { it[LastFullSyncKey] = t1.plusSeconds(100).toEpochSecond(ZoneOffset.UTC) }

    val gateway =
      FakeSyncRemoteGateway().apply {
        likedSongsResult = Result.failure(RuntimeException("Network timeout"))
      }
    val syncUtils = SyncUtils(context, database, gateway)

    val succeeded = syncUtils.syncLikedSongsSuspend()
    assertFalse(succeeded)

    val liked = database.likedSongsByCreateDateAsc().first()
    assertEquals(listOf("local_1"), liked.map { it.id })
  }

  @Test
  fun existingLocalLikes_surviveAuthenticationFailure() = runBlocking {
    context.dataStore.edit { it.remove(InnerTubeCookieKey) }
    val t1 = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    database.insert(SongEntity(id = "local_1", title = "Song 1", liked = true, likedDate = t1))

    val gateway = FakeSyncRemoteGateway()
    val syncUtils = SyncUtils(context, database, gateway)

    val succeeded = syncUtils.syncLikedSongsSuspend()
    assertFalse(succeeded)
    assertEquals(listOf("local_1"), database.likedSongsByCreateDateAsc().first().map { it.id })
  }

  @Test
  fun existingLocalLikes_surviveEmptyLibrarySyncResponse() = runBlocking {
    val t1 = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    database.insert(
      SongEntity(
        id = "liked_in_lib",
        title = "Liked In Lib",
        liked = true,
        likedDate = t1,
        inLibrary = t1,
      )
    )

    val gateway = FakeSyncRemoteGateway().apply { librarySongsResult = Result.success(emptyList()) }
    val syncUtils = SyncUtils(context, database, gateway)
    syncUtils.syncLibrarySongsSuspend()

    val song = database.song("liked_in_lib").first()!!.song
    assertTrue(song.liked)
    assertNotNull(song.likedDate)
    assertNotNull(song.inLibrary)
  }

  @Test
  fun newLocalLikeAfterLastSync_isPushedAndPreserved() = runBlocking {
    val oldTime = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
    val newTime = oldTime.plusMinutes(5)
    context.dataStore.edit { it[LastFullSyncKey] = oldTime.toEpochSecond(ZoneOffset.UTC) }

    database.insert(SongEntity(id = "remote_1", title = "Remote 1", liked = true, likedDate = oldTime))
    database.insert(SongEntity(id = "new_local", title = "New Local", liked = true, likedDate = newTime))

    val gateway =
      FakeSyncRemoteGateway().apply {
        likedSongsResult = Result.success(listOf(makeSongItem("remote_1")))
      }
    val syncUtils = SyncUtils(context, database, gateway)

    val succeeded = syncUtils.syncLikedSongsSuspend()
    assertTrue(succeeded)
    assertTrue(gateway.pushedLikes.contains("new_local" to true))

    val likedIds = database.likedSongsByCreateDateAsc().first().map { it.id }.toSet()
    assertEquals(setOf("remote_1", "new_local"), likedIds)
  }

  @Test
  fun failedRemoteUpload_doesNotMarkSyncSuccessful_andPreservesLastSyncTimestamp() = runBlocking {
    val oldTimestamp = 1_700_000_000L
    val newerLocalDate = LocalDateTime.ofEpochSecond(oldTimestamp + 600, 0, ZoneOffset.UTC)
    context.dataStore.edit { it[LastFullSyncKey] = oldTimestamp }

    database.insert(
      SongEntity(id = "pending_like", title = "Pending", liked = true, likedDate = newerLocalDate)
    )

    val gateway =
      FakeSyncRemoteGateway().apply {
        likedSongsResult = Result.success(listOf(makeSongItem("remote_1")))
        likeVideoHandler = { _, _ -> Result.failure(RuntimeException("503 Service Unavailable")) }
      }
    val syncUtils = SyncUtils(context, database, gateway)

    syncUtils.performFullSyncSuspend()

    val currentTimestamp = context.dataStore.get(LastFullSyncKey, 0L)
    assertEquals(oldTimestamp, currentTimestamp)
    assertTrue(database.song("pending_like").first()!!.song.liked)
  }

  @Test
  fun successfulFullSync_updatesLastFullSyncTimestamp() = runBlocking {
    val oldTimestamp = 1_700_000_000L
    context.dataStore.edit { it[LastFullSyncKey] = oldTimestamp }

    val gateway =
      FakeSyncRemoteGateway().apply {
        likedSongsResult = Result.success(listOf(makeSongItem("remote_1")))
      }
    val syncUtils = SyncUtils(context, database, gateway)

    syncUtils.performFullSyncSuspend()

    val updatedTimestamp = context.dataStore.get(LastFullSyncKey, 0L)
    assertTrue(updatedTimestamp > oldTimestamp)
  }

  @Test
  fun repeatedSync_doesNotCreateDuplicates_andConcurrentSyncsPreserveLikes() = runBlocking {
    val gateway =
      FakeSyncRemoteGateway().apply {
        likedSongsResult = Result.success(listOf(makeSongItem("s1"), makeSongItem("s2")))
      }
    val syncUtils = SyncUtils(context, database, gateway)

    val results =
      listOf(
        async { syncUtils.syncLikedSongsSuspend() },
        async { syncUtils.syncLikedSongsSuspend() },
      ).awaitAll()

    assertTrue(results.all { it })
    val liked = database.likedSongsByCreateDateAsc().first()
    assertEquals(2, liked.size)
    assertEquals(setOf("s1", "s2"), liked.map { it.id }.toSet())
  }

  @Test
  fun emptyOrFailedRemotePlaylistResponses_doNotWipeSavedPlaylists() = runBlocking {
    database.insert(
      PlaylistEntity(
        id = "pl_local_id",
        name = "Saved Playlist",
        browseId = "VLPL_123",
        bookmarkedAt = LocalDateTime.now(),
      )
    )

    val emptyGateway =
      FakeSyncRemoteGateway().apply { savedPlaylistsResult = Result.success(emptyList()) }
    val syncUtilsEmpty = SyncUtils(context, database, emptyGateway)
    syncUtilsEmpty.syncSavedPlaylistsSuspend()
    assertNotNull(database.playlist("pl_local_id").first()!!.playlist.bookmarkedAt)

    val failingGateway =
      FakeSyncRemoteGateway().apply {
        savedPlaylistsResult = Result.failure(RuntimeException("Network error"))
      }
    val syncUtilsFail = SyncUtils(context, database, failingGateway)
    syncUtilsFail.syncSavedPlaylistsSuspend()
    assertNotNull(database.playlist("pl_local_id").first()!!.playlist.bookmarkedAt)
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun localPlaylistViewModel_createDateSortUsesPositionThenId_andPreservesPositions(): Unit =
    runBlocking {
      Dispatchers.setMain(UnconfinedTestDispatcher())
      try {
        withTimeout(15_000) {
          val playlistId = "pl_sort_test"
          database.insert(PlaylistEntity(id = playlistId, name = "Sort Test"))
          database.insert(SongEntity(id = "song_1", title = "Song 1"))
          database.insert(SongEntity(id = "song_2", title = "Song 2"))
          database.insert(SongEntity(id = "song_3", title = "Song 3"))

          // Insert with position out of auto-generated id order: song_1 at pos 2, song_2 at pos 0, song_3 at pos 0
          database.insert(PlaylistSongMap(songId = "song_1", playlistId = playlistId, position = 2))
          database.insert(PlaylistSongMap(songId = "song_2", playlistId = playlistId, position = 0))
          database.insert(PlaylistSongMap(songId = "song_3", playlistId = playlistId, position = 0))

          context.dataStore.edit { prefs ->
            prefs[PlaylistSongSortTypeKey] = PlaylistSongSortType.CREATE_DATE.name
            prefs[PlaylistSongSortDescendingKey] = false
          }

          val syncUtils = SyncUtils(context, database, FakeSyncRemoteGateway())
          val spotifyRepo = SpotifyImportRepository(context, database)
          val vm =
            LocalPlaylistViewModel(
              context = context,
              database = database,
              syncUtils = syncUtils,
              spotifyImportRepository = spotifyRepo,
              savedStateHandle = SavedStateHandle(mapOf("playlistId" to playlistId)),
            )

          val sorted = vm.playlistSongs.first { it.size == 3 }
          assertEquals(listOf("song_2", "song_3", "song_1"), sorted.map { it.song.id })
        }
      } finally {
        Dispatchers.resetMain()
      }
    }
}
