package neko.music.app.db

import android.content.Context
import androidx.room.Room
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import neko.music.app.db.entities.ArtistEntity
import neko.music.app.db.entities.LyricsEntity
import neko.music.app.db.entities.PlaylistEntity
import neko.music.app.db.entities.PlaylistSongMap
import neko.music.app.db.entities.SearchHistory
import neko.music.app.db.entities.SongArtistMap
import neko.music.app.db.entities.SongEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LibrarySearchDaoTest {

  private lateinit var context: Context
  private lateinit var internalDb: InternalDatabase
  private lateinit var database: MusicDatabase

  @Before
  fun setup() {
    context = RuntimeEnvironment.getApplication()
    internalDb =
      Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    database = MusicDatabase(internalDb)
  }

  @After
  fun teardown() {
    internalDb.close()
  }

  @Test
  fun searchSongsAndArtistsIncludeSongsFromImportedSpotifyPlaylistsAndMatchArtistNames() = runBlocking {
    val now = LocalDateTime.of(2026, 12, 28, 12, 0, 0)

    // Imported Spotify playlist stored locally without setting song.inLibrary
    database.insert(PlaylistEntity(id = "LP_spotify_1", name = "Imported Chill", bookmarkedAt = now))
    database.insert(SongEntity(id = "imported_song", title = "Starlight Drive", albumName = "Night Vibes", inLibrary = null))
    database.insert(ArtistEntity(id = "artist_1", name = "Luna Ray"))
    database.insert(SongArtistMap(songId = "imported_song", artistId = "artist_1", position = 0))
    database.insert(PlaylistSongMap(playlistId = "LP_spotify_1", songId = "imported_song", position = 0))

    // Unrelated cached song NOT in library, NOT liked, NOT in any playlist -> should NOT appear
    database.insert(SongEntity(id = "stray_song", title = "Starlight Stray", inLibrary = null, liked = false))

    val byTitle = database.searchSongs("Starlight").first()
    assertEquals(listOf("imported_song"), byTitle.map { it.id })

    val byArtistName = database.searchSongs("Luna").first()
    assertEquals(listOf("imported_song"), byArtistName.map { it.id })

    val byAlbumName = database.searchSongs("Night Vibes").first()
    assertEquals(listOf("imported_song"), byAlbumName.map { it.id })

    val artists = database.searchArtists("Luna").first()
    assertEquals(listOf("artist_1"), artists.map { it.id })
  }

  @Test
  fun searchCachedLyricsAndSearchHistoryWorkCleanly() = runBlocking {
    database.insert(SongEntity(id = "lyric_song", title = "Midnight Echo", inLibrary = LocalDateTime.now()))
    database.upsert(LyricsEntity(id = "lyric_song", lyrics = "[00:10.00]Dancing in the silver rain", provider = "LrcLib"))
    database.insert(SongEntity(id = "missing_song", title = "No Lyrics", inLibrary = LocalDateTime.now()))
    database.upsert(LyricsEntity(id = "missing_song", lyrics = LyricsEntity.LYRICS_NOT_FOUND, provider = "Unknown"))

    val lyricHits = database.searchCachedLyrics("silver rain")
    assertEquals(listOf("lyric_song"), lyricHits.map { it.id })

    database.insert(SearchHistory(query = "first query"))
    database.insert(SearchHistory(query = "second query"))
    database.insert(SearchHistory(query = "first query"))

    val history = database.searchHistory().first()
    assertTrue(history.size == 2)
    assertEquals("first query", history.first().query)
  }
}
