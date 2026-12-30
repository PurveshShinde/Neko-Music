package neko.music.app.viewmodels

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.SimpleCache
import com.music.neko.spotify.LoadSpotifyRecommendationsUseCase
import com.music.innertube.YouTube
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist
import com.music.innertube.models.BrowseEndpoint
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import com.music.innertube.models.YTItem
import com.music.innertube.models.filterExplicit
import com.music.innertube.models.filterPodcasts
import com.music.innertube.models.filterVideoSongs
import com.music.innertube.models.filterYoutubeShorts
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage
import com.music.innertube.utils.completed
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import neko.music.app.R
import neko.music.app.constants.AlbumSortType
import neko.music.app.constants.ArtistSortType
import neko.music.app.constants.AudioQuality
import neko.music.app.constants.AudioQualityKey
import neko.music.app.constants.BlockedArtistsKey
import neko.music.app.constants.DataSaverEnabledKey
import neko.music.app.constants.DislikedSongsKey
import neko.music.app.constants.HideExplicitKey
import neko.music.app.constants.HideVideoSongsKey
import neko.music.app.constants.HideYoutubeShortsKey
import neko.music.app.constants.InnerTubeCookieKey
import neko.music.app.constants.QuickPicks
import neko.music.app.constants.QuickPicksKey
import neko.music.app.constants.RecommendationSource
import neko.music.app.constants.RecommendationSourceKey
import neko.music.app.constants.SongSortType
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.Album
import neko.music.app.db.entities.Artist as DbArtist
import neko.music.app.db.entities.LocalItem
import neko.music.app.db.entities.Song
import neko.music.app.db.entities.SpeedDialItem
import neko.music.app.di.PlayerCache
import neko.music.app.extensions.filterVideoSongs
import neko.music.app.extensions.toEnum
import neko.music.app.models.SimilarRecommendation
import neko.music.app.utils.PodcastProgress
import neko.music.app.utils.SyncUtils
import neko.music.app.utils.YTPlayerUtils
import neko.music.app.utils.dataStore
import neko.music.app.utils.get
import neko.music.app.utils.filterQuickPickSongs
import neko.music.app.utils.reportException
import neko.music.app.utils.selectHeroCarouselSongs
import neko.music.app.utils.toCarouselSong
import javax.inject.Inject
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

data class DailyDiscoverItem(
  val seed: Song,
  val recommendation: YTItem,
  val relatedEndpoint: BrowseEndpoint?,
)

data class CommunityPlaylistItem(val playlist: PlaylistItem, val songs: List<SongItem>)

@OptIn(ExperimentalCoroutinesApi::class, UnstableApi::class)
@HiltViewModel
class HomeViewModel
@Inject
constructor(
  @ApplicationContext val context: Context,
  val database: MusicDatabase,
  val syncUtils: SyncUtils,
  val loadSpotifyRecommendationsUseCase: LoadSpotifyRecommendationsUseCase,
  @PlayerCache private val playerCache: SimpleCache,
) : ViewModel() {
  val isRefreshing = MutableStateFlow(false)
  val isLoading = MutableStateFlow(false)
  val isInitialLocalReady = MutableStateFlow(false)
  val isRandomizing = MutableStateFlow(false)

  private val quickPicksEnum =
    context.dataStore.data
      .map {
        (try {
            it[QuickPicksKey]
          } catch (e: Exception) {
            null
          })
          .toEnum(QuickPicks.QUICK_PICKS)
      }
      .distinctUntilChanged()

  private val quickPicksSource = MutableStateFlow<List<Song>?>(null)
  val dailyDiscover = MutableStateFlow<List<DailyDiscoverItem>?>(null)
  val forgottenFavorites = MutableStateFlow<List<Song>?>(null)
  val keepListening = MutableStateFlow<List<LocalItem>?>(null)
  val similarRecommendations = MutableStateFlow<List<SimilarRecommendation>?>(null)
  val accountPlaylists = MutableStateFlow<List<PlaylistItem>?>(null)
  val homePage = MutableStateFlow<HomePage?>(null)
  val explorePage = MutableStateFlow<ExplorePage?>(null)
  val communityPlaylists = MutableStateFlow<List<CommunityPlaylistItem>?>(null)
  val selectedChip = MutableStateFlow<HomePage.Chip?>(null)
  private val previousHomePage = MutableStateFlow<HomePage?>(null)

  private val carouselAccountSongs = MutableStateFlow<List<SongItem>>(emptyList())
  private val accountPlaylistMutex = Mutex()
  private val carouselRadioSongs = MutableStateFlow<List<SongItem>>(emptyList())
  private val carouselShuffleSeed = MutableStateFlow(Random.nextInt())
  val initialLocalHeroSongs = MutableStateFlow<List<SongItem>>(emptyList())
  private val carouselLibrary =
    combine(database.carouselLibrarySongs(), carouselAccountSongs, carouselShuffleSeed) {
      local,
      account,
      seed ->
      local.map { it.toCarouselSong() }.shuffled(Random(seed)) to account.shuffled(Random(seed))
    }
  private val carouselFilters =
    combine(context.dataStore.data, database.hiddenFromQuickPicksSongIds()) { preferences, hidden ->
      preferences to hidden.toSet()
    }
  val quickPicks: StateFlow<List<Song>?> =
    combine(quickPicksSource, carouselFilters) { songs, filters ->
        val (preferences, hidden) = filters
        val disliked =
          preferences[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
        songs?.let {
          filterQuickPickSongs(
            it,
            hidden + disliked,
            preferences[BlockedArtistsKey].orEmpty(),
            preferences[HideExplicitKey] ?: false,
            preferences[HideVideoSongsKey] ?: false,
          )
        }
      }
      .stateIn(viewModelScope, SharingStarted.Eagerly, null)
  private val carouselRecommendations =
    combine(carouselRadioSongs, similarRecommendations, dailyDiscover, homePage) {
      radio,
      similar,
      discover,
      home ->
      (radio +
          similar.orEmpty().flatMap { it.items }.filterIsInstance<SongItem>() +
          discover.orEmpty().mapNotNull { it.recommendation as? SongItem } +
          home?.sections.orEmpty().flatMap { it.items }.filterIsInstance<SongItem>())
        .distinctBy { it.id }
    }

  val heroSongs: StateFlow<List<SongItem>> =
    combine(
        database.recentlyPlayedSongs(),
        carouselLibrary,
        carouselRecommendations,
        carouselFilters,
      ) { recent, library, recommendations, filters ->
        val (preferences, hidden) = filters
        val disliked =
          preferences[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
        selectHeroCarouselSongs(
          recentlyPlayed = recent.map { it.toCarouselSong() },
          library = library.first,
          account = library.second,
          excludedSongIds = hidden + disliked,
          blockedArtists = preferences[BlockedArtistsKey] ?: emptySet(),
          recommendations = recommendations,
          hideExplicit = preferences[HideExplicitKey] ?: false,
          hideVideoSongs = preferences[HideVideoSongsKey] ?: false,
        )
      }
      .flowOn(Dispatchers.IO)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val aiRecommendedPlaylist =
    database
      .playlistsByNameAsc()
      .map { playlists ->
        playlists.find {
          it.playlist.name == "From your taste by Neko Music" || it.playlist.name == "From your taste by Echo Music"
        }
      }
      .flatMapLatest { playlist ->
        if (playlist != null && playlist.songCount > 0) {
          database.playlistSongs(playlist.playlist.id).map { playlistSongs ->
            playlist to playlistSongs.map { it.song }
          }
        } else {
          flowOf(null)
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, null)

  val allLocalItems = MutableStateFlow<List<LocalItem>>(emptyList())
  val allYtItems = MutableStateFlow<List<YTItem>>(emptyList())

  private val tasteWindowStartMs: Long
    get() = System.currentTimeMillis() - 86400000L * 7 * 2

  private val fetchedArtistThumbnailIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

  val yourFavouriteArtists: StateFlow<List<DbArtist>> =
    combine(
      database.mostPlayedArtists(tasteWindowStartMs, limit = 20),
      database.artistsBookmarked(ArtistSortType.NAME, false),
      database.likedSongsByCreateDateAsc(),
      database.albumsLiked(AlbumSortType.CREATE_DATE, true),
      context.dataStore.data,
    ) { mostPlayed, bookmarked, likedSongs, likedAlbums, prefs ->
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val scores = mutableMapOf<String, Double>()
      val artistMap = mutableMapOf<String, DbArtist>()

      mostPlayed.forEachIndexed { index, artist ->
        artistMap[artist.id] = artist
        scores[artist.id] = (scores[artist.id] ?: 0.0) + (20 - index).coerceAtLeast(1)
      }
      bookmarked.forEach { artist ->
        artistMap[artist.id] = artist
        scores[artist.id] = (scores[artist.id] ?: 0.0) + 15.0
      }
      likedSongs.forEach { song ->
        song.artists.forEach { a ->
          scores[a.id] = (scores[a.id] ?: 0.0) + 2.0
        }
      }
      likedAlbums.forEach { album ->
        album.artists.forEach { a ->
          scores[a.id] = (scores[a.id] ?: 0.0) + 3.0
        }
      }

      val ranked =
        artistMap.values
          .filter { artist ->
            artist.artist.name !in blocked && artist.id !in blocked
          }
          .sortedByDescending { scores[it.id] ?: 0.0 }
          .take(12)

      val missingThumbs =
        ranked.filter {
          it.artist.thumbnailUrl.isNullOrBlank() &&
            it.artist.isYouTubeArtist &&
            !it.id.startsWith("LOCAL_ARTIST_") &&
            fetchedArtistThumbnailIds.add(it.id)
        }
      if (missingThumbs.isNotEmpty()) {
        viewModelScope.launch(Dispatchers.IO) {
          missingThumbs.forEach { artist ->
            YouTube.artist(artist.id).onSuccess { artistPage ->
              database.query { update(artist.artist, artistPage) }
            }
          }
        }
      }

      ranked
    }
      .flowOn(Dispatchers.IO)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val yourMusicYourMood: StateFlow<List<Song>> =
    combine(
      database.recentlyPlayedSongs(),
      database.likedSongsByCreateDateAsc(),
      database.mostPlayedSongs(tasteWindowStartMs, limit = 30),
      carouselFilters,
    ) { recent, liked, mostPlayed, filters ->
      val (prefs, hidden) = filters
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val hideExplicit = prefs[HideExplicitKey] ?: false
      val hideVideoSongs = prefs[HideVideoSongsKey] ?: false

      val scores = mutableMapOf<String, Double>()
      val songMap = mutableMapOf<String, Song>()

      recent.forEachIndexed { idx, s ->
        songMap[s.id] = s
        scores[s.id] = (scores[s.id] ?: 0.0) + (15 - idx).coerceAtLeast(1)
      }
      liked.forEach { s ->
        songMap[s.id] = s
        scores[s.id] = (scores[s.id] ?: 0.0) + 8.0
      }
      mostPlayed.forEachIndexed { idx, s ->
        songMap[s.id] = s
        scores[s.id] = (scores[s.id] ?: 0.0) + (10 - idx / 3).coerceAtLeast(1)
      }

      songMap.values
        .filter { s ->
          s.id !in hidden &&
            s.id !in disliked &&
            s.artists.none { it.name in blocked || it.id in blocked } &&
            (!hideExplicit || !s.song.explicit) &&
            (!hideVideoSongs || !s.song.isVideo)
        }
        .sortedByDescending { scores[it.id] ?: 0.0 }
        .take(16)
    }
      .flowOn(Dispatchers.IO)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val madeForYouItems: StateFlow<List<YTItem>> =
    combine(
      homePage,
      similarRecommendations,
      yourFavouriteArtists,
      database.likedSongsByCreateDateAsc(),
      carouselFilters,
    ) { page, similar, favArtists, likedSongs, filters ->
      val (prefs, hidden) = filters
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val favArtistIds = favArtists.map { it.id }.toSet()
      val favArtistNames = favArtists.map { it.artist.name }.toSet()
      val likedSongIds = likedSongs.map { it.id }.toSet()

      val pool =
        (similar.orEmpty().flatMap { it.items } + page?.sections.orEmpty().flatMap { it.items })
          .distinctBy { it.id }
          .filter { item ->
            item.id !in hidden &&
              item.id !in disliked &&
              !isYtItemBlocked(item, blocked)
          }

      val scored =
        pool.sortedByDescending { item ->
          var score = 0.0
          val (ids, names) = ytItemArtists(item)
          if (ids.any { it in favArtistIds } || names.any { it in favArtistNames }) score += 5.0
          if (item.id in likedSongIds) score += 2.0
          score
        }

      // Limit to at most 2 items per primary artist to avoid over-recommending one artist.
      val artistCounts = mutableMapOf<String, Int>()
      val result = mutableListOf<YTItem>()
      for (item in scored) {
        val primaryArtist = ytItemArtists(item).second.firstOrNull().orEmpty()
        if (primaryArtist.isNotEmpty()) {
          val count = artistCounts[primaryArtist] ?: 0
          if (count >= 2) continue
          artistCounts[primaryArtist] = count + 1
        }
        result.add(item)
        if (result.size >= 15) break
      }
      result
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val becauseYouListenToArtists: StateFlow<List<SimilarRecommendation>> =
    combine(
      similarRecommendations,
      yourFavouriteArtists,
      carouselFilters,
    ) { similar, favArtists, filters ->
      val (prefs, hidden) = filters
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val favOrder = favArtists.mapIndexed { index, artist -> artist.id to index }.toMap()

      val usedIds = mutableSetOf<String>()
      similar
        .orEmpty()
        .filter { rec ->
          val artist = rec.title as? DbArtist ?: return@filter false
          artist.id !in blocked && artist.artist.name !in blocked
        }
        .distinctBy { it.title.id }
        .sortedBy { favOrder[it.title.id] ?: Int.MAX_VALUE }
        .mapNotNull { rec ->
          val filteredItems =
            rec.items
              .filter { item ->
                item.id !in hidden &&
                  item.id !in disliked &&
                  item.id !in usedIds &&
                  !isYtItemBlocked(item, blocked)
              }
              .distinctBy { it.id }
              .take(12)
          if (filteredItems.isEmpty()) return@mapNotNull null
          usedIds.addAll(filteredItems.map { it.id })
          rec.copy(items = filteredItems)
        }
        .take(3)
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val newFromFavouriteArtists: StateFlow<List<YTItem>> =
    combine(
      explorePage,
      homePage,
      yourFavouriteArtists,
      carouselFilters,
    ) { explore, page, favArtists, filters ->
      val (prefs, hidden) = filters
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val favIds = favArtists.map { it.id }.toSet()
      val favNamesLower = favArtists.map { it.artist.name.lowercase() }.toSet()
      val favRank = favArtists.mapIndexed { idx, a -> a.id to idx }.toMap()
      if (favIds.isEmpty() && favNamesLower.isEmpty()) return@combine emptyList()

      val candidates =
        (explore?.newReleaseAlbums.orEmpty() +
            page?.sections.orEmpty().flatMap { it.items }.filterIsInstance<AlbumItem>())
          .distinctBy { it.id }
      candidates
        .filter { item ->
          item.id !in hidden &&
            item.id !in disliked &&
            !isYtItemBlocked(item, blocked) &&
            run {
              val (ids, names) = ytItemArtists(item)
              ids.any { it in favIds } || names.any { it.lowercase() in favNamesLower }
            }
        }
        .sortedBy { item ->
          val ids = ytItemArtists(item).first
          ids.mapNotNull { favRank[it] }.minOrNull() ?: Int.MAX_VALUE
        }
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val discoverSomethingNew: StateFlow<List<YTItem>> =
    combine(
      dailyDiscover,
      similarRecommendations,
      yourFavouriteArtists,
      database.likedSongsByCreateDateAsc(),
      carouselFilters,
    ) { discover, similar, favArtists, likedSongs, filters ->
      val (prefs, hidden) = filters
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val likedIds = likedSongs.map { it.id }.toSet()
      val favArtistNames = favArtists.take(3).map { it.artist.name }.toSet()

      val pool =
        (discover.orEmpty().map { it.recommendation } + similar.orEmpty().flatMap { it.items })
          .distinctBy { it.id }
          .filter { item ->
            item.id !in hidden &&
              item.id !in disliked &&
              item.id !in likedIds &&
              !isYtItemBlocked(item, blocked)
          }

      val artistCounts = mutableMapOf<String, Int>()
      pool
        .sortedBy { item ->
          // Slightly deprioritize top-3 overplayed artists to encourage variety.
          val names = ytItemArtists(item).second
          if (names.any { it in favArtistNames }) 1 else 0
        }
        .filter { item ->
          val primary = ytItemArtists(item).second.firstOrNull().orEmpty()
          if (primary.isEmpty()) true
          else {
            val c = artistCounts[primary] ?: 0
            if (c >= 2) false
            else {
              artistCounts[primary] = c + 1
              true
            }
          }
        }
        .take(15)
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val personalizedHomePage: StateFlow<HomePage?> =
    combine(
      homePage,
      yourFavouriteArtists,
      carouselFilters,
    ) { page, favArtists, filters ->
      if (page == null) return@combine null
      val (prefs, hidden) = filters
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      val favIds = favArtists.map { it.id }.toSet()
      val favNames = favArtists.map { it.artist.name }.toSet()

      val filteredSections =
        page.sections.mapNotNull { section ->
          val filteredItems =
            section.items.filter { item ->
              item.id !in hidden && item.id !in disliked && !isYtItemBlocked(item, blocked)
            }
          if (filteredItems.isEmpty()) null else section.copy(items = filteredItems)
        }

      val rankedSections =
        if (selectedChip.value == null && (favIds.isNotEmpty() || favNames.isNotEmpty())) {
          filteredSections.sortedByDescending { section ->
            section.items.count { item ->
              val (ids, names) = ytItemArtists(item)
              ids.any { it in favIds } || names.any { it in favNames }
            }
          }
        } else {
          filteredSections
        }

      page.copy(sections = rankedSections)
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

  private fun ytItemArtists(item: YTItem): Pair<List<String>, List<String>> =
    when (item) {
      is SongItem -> item.artists.mapNotNull { it.id } to item.artists.map { it.name }
      is AlbumItem ->
        item.artists?.mapNotNull { it.id }.orEmpty() to item.artists?.map { it.name }.orEmpty()
      is PlaylistItem -> listOfNotNull(item.author?.id) to listOfNotNull(item.author?.name)
      is com.music.innertube.models.ArtistItem -> listOf(item.id) to listOf(item.title)
    }

  private fun isYtItemBlocked(item: YTItem, blocked: Set<String>): Boolean {
    if (blocked.isEmpty()) return false
    val (ids, names) = ytItemArtists(item)
    return ids.any { it in blocked } || names.any { it in blocked }
  }

  val speedDialItems: StateFlow<List<YTItem>> =
    combine(database.speedDialDao.getAll(), keepListening, quickPicks) {
        pinned,
        keepListening,
        quick ->
        val pinnedItems = pinned.map { it.toYTItem() }
        val filled = pinnedItems.toMutableList()
        val targetSize = 27

        if (filled.size < targetSize) {

          keepListening?.let { k ->
            val needed = targetSize - filled.size
            val available =
              k.filter { item -> filled.none { p -> p.id == item.id } }
                .mapNotNull { item ->
                  when (item) {
                    is Song ->
                      SongItem(
                        id = item.id,
                        title = item.title,
                        artists = item.artists.map { Artist(name = it.name, id = it.id) },
                        thumbnail = item.thumbnailUrl ?: "",
                        explicit = false,
                      )
                    is Album ->
                      AlbumItem(
                        browseId = item.id,
                        playlistId = item.album.playlistId ?: "",
                        title = item.title,
                        artists = item.artists.map { Artist(name = it.name, id = it.id) },
                        year = item.album.year,
                        thumbnail = item.thumbnailUrl ?: "",
                      )
                    else -> null
                  }
                }
            filled.addAll(available.take(needed))
          }
        }

        if (filled.size < targetSize) {

          quick?.let { q ->
            val needed = targetSize - filled.size
            val available =
              q.filter { song -> filled.none { p -> p.id == song.id } }
                .map { song ->
                  SongItem(
                    id = song.id,
                    title = song.title,
                    artists = song.artists.map { Artist(name = it.name, id = it.id) },
                    thumbnail = song.thumbnailUrl ?: "",
                    explicit = false,
                  )
                }
            filled.addAll(available.take(needed))
          }
        }

        filled.take(targetSize)
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  suspend fun getRandomItem(): YTItem? {
    try {
      isRandomizing.value = true

      kotlinx.coroutines.delay(1000)

      val userSongs = mutableListOf<YTItem>()
      val otherSources = mutableListOf<YTItem>()

      quickPicks.value?.let { songs ->
        userSongs.addAll(
          songs.map { song ->
            SongItem(
              id = song.id,
              title = song.title,
              artists = song.artists.map { Artist(name = it.name, id = it.id) },
              thumbnail = song.thumbnailUrl ?: "",
              explicit = false,
            )
          }
        )
      }

      keepListening.value?.let { items ->
        items.forEach { item ->
          when (item) {
            is Song ->
              userSongs.add(
                SongItem(
                  id = item.id,
                  title = item.title,
                  artists = item.artists.map { Artist(name = it.name, id = it.id) },
                  thumbnail = item.thumbnailUrl ?: "",
                  explicit = false,
                )
              )
            is Album ->
              otherSources.add(
                AlbumItem(
                  browseId = item.id,
                  playlistId = item.album.playlistId ?: "",
                  title = item.title,
                  artists = item.artists.map { Artist(name = it.name, id = it.id) },
                  year = item.album.year,
                  thumbnail = item.thumbnailUrl ?: "",
                )
              )
            else -> {}
          }
        }
      }

      otherSources.addAll(allYtItems.value)

      val item =
        if (userSongs.isNotEmpty() && (otherSources.isEmpty() || Random.nextFloat() < 0.8f)) {
          userSongs.distinctBy { it.id }.shuffled().firstOrNull()
        } else {
          otherSources.distinctBy { it.id }.shuffled().firstOrNull()
        } ?: userSongs.firstOrNull() ?: otherSources.firstOrNull()

      return item
    } finally {
      isRandomizing.value = false
    }
  }

  val accountName = MutableStateFlow("Guest")
  val accountImageUrl = MutableStateFlow<String?>(null)

  fun togglePin(item: YTItem) {
    viewModelScope.launch(Dispatchers.IO) {
      val speedDialItem = SpeedDialItem.fromYTItem(item)
      val isPinned = database.speedDialDao.isPinned(speedDialItem.id).first()
      if (isPinned) {
        database.speedDialDao.delete(speedDialItem.id)
      } else {
        database.speedDialDao.insert(speedDialItem)
      }
    }
  }

  private suspend fun getDailyDiscover() {
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val likedSongs = database.likedSongsByCreateDateAsc().first()
    if (likedSongs.isEmpty()) return

    val seeds = likedSongs.shuffled().distinctBy { it.id }.take(5)

    val items = java.util.Collections.synchronizedList(mutableListOf<DailyDiscoverItem>())

    kotlinx.coroutines.coroutineScope {
      seeds
        .map { seed ->
          launch(Dispatchers.IO) {
            val endpoint =
              YouTube.next(WatchEndpoint(videoId = seed.id)).getOrNull()?.relatedEndpoint
            if (endpoint != null) {
              YouTube.related(endpoint).onSuccess { page ->
                val recommendations =
                  page.songs
                    .filter { item ->
                      if (hideVideoSongs && item.isVideoSong) return@filter false
                      if (item.explicit) return@filter false
                      true
                    }
                    .shuffled()

                val recommendation = recommendations.firstOrNull { rec -> rec.id != seed.id }

                if (recommendation != null) {
                  items.add(
                    DailyDiscoverItem(
                      seed = seed,
                      recommendation = recommendation,
                      relatedEndpoint = endpoint,
                    )
                  )
                }
              }
            }
          }
        }
        .forEach { it.join() }
    }

    dailyDiscover.value = items.toList().distinctBy { it.recommendation.id }.shuffled()
  }

  private suspend fun loadLocalQuickPicks() {
    val preferences = context.dataStore.data.first()
    val hideVideoSongs = preferences[HideVideoSongsKey] ?: false
    val hidden = database.hiddenFromQuickPicksSongIds().first().toSet()
    fun List<Song>.eligible() =
      filterQuickPickSongs(
        this,
        hidden,
        preferences[BlockedArtistsKey].orEmpty(),
        preferences[HideExplicitKey] ?: false,
        hideVideoSongs,
      )
    when (quickPicksEnum.first()) {
      QuickPicks.QUICK_PICKS -> {
        val relatedSongs = database.quickPicks().first().eligible()
        val forgotten = database.forgottenFavorites().first().eligible().take(8)
        val combined = (relatedSongs + forgotten).eligible().shuffled().take(20)

        quickPicksSource.value =
          combined
            .ifEmpty { relatedSongs.shuffled().take(20) }
            .ifEmpty {
              database.songs(SongSortType.CREATE_DATE, true).first().eligible().shuffled().take(20)
            }
      }
      QuickPicks.LAST_LISTEN -> {
        val song = database.events().first().firstOrNull()?.song
        if (song != null && database.hasRelatedSongs(song.id)) {
          quickPicksSource.value =
            database.getRelatedSongs(song.id).first().eligible().shuffled().take(20)
        } else {
          val fallbackSongs = database.quickPicks().first().eligible()
          quickPicksSource.value =
            fallbackSongs.shuffled().take(20).ifEmpty {
              database.songs(SongSortType.CREATE_DATE, true).first().eligible().shuffled().take(20)
            }
        }
      }
    }
  }

  private suspend fun enrichQuickPicksFromNetwork() {
    if (quickPicksEnum.first() != QuickPicks.QUICK_PICKS) return
    val recentSong = database.events().first().firstOrNull()?.song ?: return
    val preferences = context.dataStore.data.first()
    val hideVideoSongs = preferences[HideVideoSongsKey] ?: false
    val hidden = database.hiddenFromQuickPicksSongIds().first().toSet()
    val blocked = preferences[BlockedArtistsKey].orEmpty()
    val hideExplicit = preferences[HideExplicitKey] ?: false

    val endpoint =
      withTimeoutOrNull(8000L) {
        YouTube.next(WatchEndpoint(videoId = recentSong.id)).getOrNull()?.relatedEndpoint
      } ?: return
    val page =
      withTimeoutOrNull(8000L) { YouTube.related(endpoint).getOrNull() } ?: return
    val ytSimilarSongs = mutableListOf<Song>()
    page.songs.take(10).forEach { ytSong ->
      database.song(ytSong.id).first()?.let { localSong ->
        if (!hideVideoSongs || !localSong.song.isVideo) {
          ytSimilarSongs.add(localSong)
        }
      }
    }
    if (ytSimilarSongs.isEmpty()) return

    val existing = quickPicksSource.value.orEmpty()
    val merged =
      filterQuickPickSongs(
          (ytSimilarSongs + existing).distinctBy { it.id },
          hidden,
          blocked,
          hideExplicit,
          hideVideoSongs,
        )
        .take(20)
    if (merged.isNotEmpty()) {
      quickPicksSource.value = merged
    }
  }

  private suspend fun getCommunityPlaylists() {
    val fromTimeStamp = System.currentTimeMillis() - 86400000L * 7 * 4
    val artistSeeds =
      database
        .mostPlayedArtists(fromTimeStamp, limit = 10)
        .first()
        .filter { it.artist.isYouTubeArtist }
        .shuffled()
        .take(3)
    val songSeeds = database.mostPlayedSongs(fromTimeStamp, limit = 5).first().shuffled().take(2)

    val candidatePlaylists = java.util.Collections.synchronizedList(mutableListOf<PlaylistItem>())

    kotlinx.coroutines.coroutineScope {
      artistSeeds.map { seed ->
        launch(Dispatchers.IO) {
          YouTube.artist(seed.id).onSuccess { page ->
            page.sections.forEach { section ->
              section.items.filterIsInstance<PlaylistItem>().forEach { playlist ->
                if (
                  playlist.author?.name != "YouTube Music" &&
                    playlist.author?.name != "YouTube" &&
                    playlist.author?.name != "Playlist" &&
                    playlist.author?.name != seed.artist.name &&
                    !playlist.id.startsWith("RD") &&
                    !playlist.id.startsWith("OLAK")
                ) {
                  candidatePlaylists.add(playlist)
                }
              }
            }
          }
        }
      }

      songSeeds.map { seed ->
        launch(Dispatchers.IO) {
          val endpoint = YouTube.next(WatchEndpoint(videoId = seed.id)).getOrNull()?.relatedEndpoint
          if (endpoint != null) {
            YouTube.related(endpoint).onSuccess { page ->
              page.playlists.forEach { playlist ->
                if (
                  playlist.author?.name != "YouTube Music" &&
                    playlist.author?.name != "YouTube" &&
                    playlist.author?.name != "Playlist" &&
                    !playlist.id.startsWith("RD") &&
                    !playlist.id.startsWith("OLAK")
                ) {
                  candidatePlaylists.add(playlist)
                }
              }
            }
          }
        }
      }
    }

    val uniqueCandidates = candidatePlaylists.distinctBy { it.id }.shuffled().take(5)

    val playlists = java.util.Collections.synchronizedList(mutableListOf<CommunityPlaylistItem>())

    kotlinx.coroutines.coroutineScope {
      uniqueCandidates
        .map { playlist ->
          launch(Dispatchers.IO) {
            YouTube.playlist(playlist.id).onSuccess { page ->
              val songs = page.songs.take(10)
              if (songs.isNotEmpty()) {

                val songCountText = page.playlist.songCountText ?: playlist.songCountText
                val updatedPlaylist = playlist.copy(songCountText = songCountText)
                playlists.add(CommunityPlaylistItem(updatedPlaylist, songs))
              }
            }
          }
        }
        .forEach { it.join() }
    }

    communityPlaylists.value = playlists.shuffled()
  }

  private suspend fun loadLocalDataPhase() {
    coroutineScope {
      val prefsDeferred = async { context.dataStore.data.first() }
      val hiddenDeferred = async { database.hiddenFromQuickPicksSongIds().first().toSet() }
      val quickPicksJob = async { loadLocalQuickPicks() }
      val forgottenDeferred = async {
        val hideVideoSongs = prefsDeferred.await()[HideVideoSongsKey] ?: false
        database.forgottenFavorites().first().filterVideoSongs(hideVideoSongs).shuffled().take(20)
      }

      val fromTimeStamp = System.currentTimeMillis() - 86400000L * 7 * 2
      val keepSongsDeferred = async {
        val hideVideoSongs = prefsDeferred.await()[HideVideoSongsKey] ?: false
        database
          .mostPlayedSongs(fromTimeStamp, limit = 15, offset = 5)
          .first()
          .filterVideoSongs(hideVideoSongs)
          .shuffled()
          .take(10)
      }
      val keepAlbumsDeferred = async {
        database
          .mostPlayedAlbums(fromTimeStamp, limit = 8, offset = 2)
          .first()
          .filter { it.album.thumbnailUrl != null }
          .shuffled()
          .take(5)
      }
      val keepArtistsDeferred = async {
        database
          .mostPlayedArtists(fromTimeStamp)
          .first()
          .filter { it.artist.isYouTubeArtist && it.artist.thumbnailUrl != null }
          .shuffled()
          .take(5)
      }
      val recentSongsDeferred = async { database.recentlyPlayedSongs().first() }
      val librarySongsDeferred = async { database.carouselLibrarySongs().first() }

      val preferences = prefsDeferred.await()
      val hidden = hiddenDeferred.await()
      val disliked =
        preferences[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = preferences[BlockedArtistsKey].orEmpty()
      val hideExplicit = preferences[HideExplicitKey] ?: false
      val hideVideoSongs = preferences[HideVideoSongsKey] ?: false

      quickPicksJob.await()
      val forgottenList = forgottenDeferred.await()
      val keepListeningList =
        (keepSongsDeferred.await() + keepAlbumsDeferred.await() + keepArtistsDeferred.await())
          .shuffled()
      val heroSeed =
        selectHeroCarouselSongs(
          recentlyPlayed = recentSongsDeferred.await().map { it.toCarouselSong() },
          library =
            librarySongsDeferred.await()
              .map { it.toCarouselSong() }
              .shuffled(Random(carouselShuffleSeed.value)),
          account = carouselAccountSongs.value,
          excludedSongIds = hidden + disliked,
          blockedArtists = blocked,
          recommendations = emptyList(),
          hideExplicit = hideExplicit,
          hideVideoSongs = hideVideoSongs,
        )

      forgottenFavorites.value = forgottenList
      keepListening.value = keepListeningList
      if (heroSeed.isNotEmpty()) {
        initialLocalHeroSongs.value = heroSeed
      }
      allLocalItems.value =
        (quickPicks.value.orEmpty() + forgottenList + keepListeningList).filter {
          it is Song || it is Album
        }
      isInitialLocalReady.value = true
    }
  }

  private suspend fun loadSimilarRecommendations() {
    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val fromTimeStamp = System.currentTimeMillis() - 86400000L * 7 * 2

    val recommendationSource =
      context.dataStore.data.first()[RecommendationSourceKey].toEnum(RecommendationSource.YOUTUBE)

    if (recommendationSource == RecommendationSource.SPOTIFY) {
      val spotifyRecs =
        try {
          loadSpotifyRecommendationsUseCase(
            hideExplicit = hideExplicit,
            fromTimeStamp = fromTimeStamp,
          )
        } catch (e: Exception) {
          null
        }

      if (!spotifyRecs.isNullOrEmpty()) {
        similarRecommendations.value = spotifyRecs.shuffled()
        // updateAllYtItems()
        return
      }
    }

    coroutineScope {
      val artistDeferreds =
        database
          .mostPlayedArtists(fromTimeStamp, limit = 15)
          .first()
          .filter { it.artist.isYouTubeArtist }
          .shuffled()
          .take(4)
          .map { artist ->
            async(Dispatchers.IO) {
              val items = mutableListOf<YTItem>()
              YouTube.artist(artist.id).onSuccess { page ->
                page.sections.takeLast(3).forEach { section -> items += section.items }
              }
              SimilarRecommendation(
                title = artist,
                items =
                  items
                    .distinctBy { item -> item.id }
                    .filterExplicit(hideExplicit)
                    .filterVideoSongs(hideVideoSongs)
                    .shuffled()
                    .take(12)
                    .ifEmpty {
                      return@async null
                    },
              )
            }
          }

      val songDeferreds =
        database
          .mostPlayedSongs(fromTimeStamp, limit = 15)
          .first()
          .filter { it.album != null }
          .shuffled()
          .take(3)
          .map { song ->
            async(Dispatchers.IO) {
              val endpoint =
                YouTube.next(WatchEndpoint(videoId = song.id)).getOrNull()?.relatedEndpoint
                  ?: return@async null
              val page = YouTube.related(endpoint).getOrNull() ?: return@async null
              SimilarRecommendation(
                title = song,
                items =
                  (page.songs.shuffled().take(10) +
                      page.albums.shuffled().take(5) +
                      page.artists.shuffled().take(3) +
                      page.playlists.shuffled().take(3))
                    .distinctBy { it.id }
                    .filterExplicit(hideExplicit)
                    .filterVideoSongs(hideVideoSongs)
                    .shuffled()
                    .ifEmpty {
                      return@async null
                    },
              )
            }
          }

      val albumDeferreds =
        database
          .mostPlayedAlbums(fromTimeStamp, limit = 10)
          .first()
          .filter { it.album.thumbnailUrl != null }
          .shuffled()
          .take(2)
          .map { album ->
            async(Dispatchers.IO) {
              val items = mutableListOf<YTItem>()
              YouTube.album(album.id).onSuccess { page -> page.otherVersions.let { items += it } }
              album.artists.firstOrNull()?.id?.let { artistId ->
                YouTube.artist(artistId).onSuccess { page ->
                  page.sections.lastOrNull()?.items?.let { items += it }
                }
              }
              SimilarRecommendation(
                title = album,
                items =
                  items
                    .distinctBy { it.id }
                    .filterExplicit(hideExplicit)
                    .filterVideoSongs(hideVideoSongs)
                    .shuffled()
                    .take(10)
                    .ifEmpty {
                      return@async null
                    },
              )
            }
          }

      val results = (artistDeferreds + songDeferreds + albumDeferreds).awaitAll()
      val prefs = context.dataStore.data.first()
      val hidden = database.hiddenFromQuickPicksSongIds().first().toSet()
      val disliked = prefs[DislikedSongsKey].orEmpty().map { it.substringBefore("||") }.toSet()
      val blocked = prefs[BlockedArtistsKey].orEmpty()
      similarRecommendations.value =
        results
          .filterNotNull()
          .mapNotNull { rec ->
            val filtered =
              rec.items.filter { item ->
                item.id !in hidden && item.id !in disliked && !isYtItemBlocked(item, blocked)
              }
            if (filtered.isEmpty()) null else rec.copy(items = filtered)
          }
          .shuffled()
    }
  }

  private suspend fun loadNetworkDataPhase() {
    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)

    coroutineScope {
      launch(Dispatchers.IO) { enrichQuickPicksFromNetwork() }
      launch(Dispatchers.IO) { loadCarouselRadioSongs() }
      launch(Dispatchers.IO) { withTimeoutOrNull(15000L) { getDailyDiscover() } }
      launch(Dispatchers.IO) { withTimeoutOrNull(15000L) { getCommunityPlaylists() } }
      launch(Dispatchers.IO) { withTimeoutOrNull(15000L) { loadSimilarRecommendations() } }
      launch(Dispatchers.IO) {
        withTimeoutOrNull(15000L) {
          YouTube.home()
            .onSuccess { page ->
              homePage.value =
                page.copy(
                  sections =
                    page.sections
                      .filterNot { it.isStationListenTogether }
                      .mapNotNull { section ->
                        // Podcasts have their own chip; keep the music Home free of them.
                        val filteredItems =
                          section.items
                            .filterPodcasts()
                            .filterExplicit(hideExplicit)
                            .filterVideoSongs(hideVideoSongs)
                            .filterYoutubeShorts(hideYoutubeShorts)
                        if (filteredItems.isEmpty()) null else section.copy(items = filteredItems)
                      }
                )
            }
            .onFailure { reportException(it) }
        }
      }
      launch(Dispatchers.IO) {
        withTimeoutOrNull(15000L) {
          YouTube.explore()
            .onSuccess { page ->
              explorePage.value =
                page.copy(newReleaseAlbums = page.newReleaseAlbums.filterExplicit(hideExplicit))
            }
            .onFailure { reportException(it) }
        }
      }
    }

    if (YouTube.cookie != null) {
      viewModelScope.launch(Dispatchers.IO) { loadAccountPlaylists() }
    }

    allYtItems.value =
      similarRecommendations.value?.flatMap { it.items }.orEmpty() +
        homePage.value?.sections?.flatMap { it.items }.orEmpty()
  }

  private suspend fun load() {
    isLoading.value = true
    try {
      try {
        loadLocalDataPhase()
      } finally {
        isInitialLocalReady.value = true
      }

      loadNetworkDataPhase()
    } finally {
      isLoading.value = false
    }
  }

  private val _isLoadingMore = MutableStateFlow(false)

  fun loadMoreYouTubeItems(continuation: String?) {
    if (continuation == null || _isLoadingMore.value) return
    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)

    viewModelScope.launch(Dispatchers.IO) {
      _isLoadingMore.value = true
      var currentContinuation = continuation
      var hasNewItems = false

      while (currentContinuation != null && !hasNewItems) {
        val nextSections = YouTube.home(currentContinuation).getOrNull() ?: break
        currentContinuation = nextSections.continuation

        val isMainHome = selectedChip.value == null
        val isPodcastChip =
          selectedChip.value?.title?.contains("podcast", ignoreCase = true) == true
        val newSections =
          (if (isMainHome) nextSections.sections
            else
              PodcastProgress.withoutContinueShelf(
                nextSections.sections,
                context.getString(R.string.continue_listening),
              ))
            .filterNot { it.isStationListenTogether }
            .mapNotNull { section ->
              val filteredItems =
                section.items
                  .let { items ->
                    if (isMainHome) {
                      items.filterPodcasts()
                    } else if (isPodcastChip) {
                      items.filter {
                        (it is SongItem && it.isPodcastEpisode) ||
                          (it is PlaylistItem && it.isPodcast)
                      }
                    } else {
                      items
                    }
                  }
                  .filterExplicit(hideExplicit)
                  .filterVideoSongs(hideVideoSongs)
                  .filterYoutubeShorts(hideYoutubeShorts)
              if (filteredItems.isEmpty()) null else section.copy(items = filteredItems)
            }

        if (newSections.isNotEmpty()) {
          hasNewItems = true
        }

        homePage.value =
          nextSections.copy(
            chips = homePage.value?.chips,
            continuation = currentContinuation,
            sections = homePage.value?.sections.orEmpty() + newSections,
          )
      }
      _isLoadingMore.value = false
    }
  }

  fun toggleChip(chip: HomePage.Chip?) {
    if (chip == null || chip == selectedChip.value && previousHomePage.value != null) {
      homePage.value = previousHomePage.value
      previousHomePage.value = null
      selectedChip.value = null
      return
    }

    if (selectedChip.value == null) {
      previousHomePage.value = homePage.value
    }

    viewModelScope.launch(Dispatchers.IO) { loadChip(chip) }
  }

  private suspend fun loadChip(chip: HomePage.Chip) {
    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)
    val browseId = chip.endpoint?.browseId ?: "FEmusic_home"
    val nextSections =
      YouTube.home(browseId = browseId, params = chip.endpoint?.params).getOrNull() ?: return

    val isPodcastChip = chip.title.contains("podcast", ignoreCase = true)

    homePage.value =
      nextSections.copy(
        chips = homePage.value?.chips,
        sections =
          PodcastProgress.withoutContinueShelf(
              nextSections.sections,
              context.getString(R.string.continue_listening),
            )
            .filterNot { it.isStationListenTogether }
            .mapNotNull { section ->
              val filteredItems =
                section.items
                  .let { items ->
                    if (isPodcastChip) {
                      items.filter {
                        (it is SongItem && it.isPodcastEpisode) ||
                          (it is PlaylistItem && it.isPodcast)
                      }
                    } else {
                      items
                    }
                  }
                  .filterExplicit(hideExplicit)
                  .filterVideoSongs(hideVideoSongs)
                  .filterYoutubeShorts(hideYoutubeShorts)
              if (filteredItems.isEmpty()) null else section.copy(items = filteredItems)
            },
      )
    selectedChip.value = chip
  }

  private suspend fun loadAccountPlaylists() = accountPlaylistMutex.withLock {
    fetchAccountPlaylists()
  }

  private suspend fun fetchAccountPlaylists() {
    val cookie = YouTube.cookie ?: return
    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)
    YouTube.library("FEmusic_liked_playlists")
      .completed()
      .onSuccess {
        if (YouTube.cookie != cookie) return@onSuccess
        accountPlaylists.value =
          it.items
            .filterIsInstance<PlaylistItem>()
            .filterNot { it.id == "SE" }
            .filterYoutubeShorts(hideYoutubeShorts)
      }
      .onFailure { reportException(it) }

    if (YouTube.cookie != cookie) return
    val playlists = accountPlaylists.value.orEmpty()
    val semaphore = Semaphore(3)
    val songs = coroutineScope {
      val library = async {
        val result =
          withTimeoutOrNull(15000) {
              YouTube.library("FEmusic_liked_videos")
                .completed()
                .getOrNull()
                ?.items
                .orEmpty()
                .filterIsInstance<SongItem>()
            }
            .orEmpty()
        addCarouselAccountSongs(cookie, result)
        result
      }
      val playlistSongs =
        (listOf("LM") + playlists.map { it.id })
          .distinct()
          .filterNot { it == "SE" || (hideYoutubeShorts && it.startsWith("SS")) }
          .map { id ->
            async {
              semaphore.withPermit {
                var firstSongs = emptyList<SongItem>()
                withTimeoutOrNull(15000) {
                  val page = YouTube.playlist(id)
                  firstSongs = page.getOrNull()?.songs.orEmpty()
                  addCarouselAccountSongs(cookie, firstSongs)
                  val allSongs = page.completed().getOrNull()?.songs ?: firstSongs
                  addCarouselAccountSongs(cookie, allSongs)
                  allSongs
                } ?: firstSongs
              }
            }
          }
          .awaitAll()
      library.await() + playlistSongs.flatten()
    }
    if (YouTube.cookie == cookie) {
      carouselAccountSongs.update { current -> (current + songs).distinctBy { it.id } }
      if (carouselRadioSongs.value.isEmpty() && songs.isNotEmpty()) {
        loadCarouselRadioSongs()
      }
    }
  }

  private fun addCarouselAccountSongs(cookie: String, songs: List<SongItem>) {
    if (YouTube.cookie == cookie) {
      carouselAccountSongs.update { current -> (current + songs).distinctBy { it.id } }
    }
  }

  private suspend fun loadCarouselRadioSongs() {
    val disliked =
      context.dataStore.get(DislikedSongsKey, emptySet()).map { it.substringBefore("||") }.toSet()
    val seeds =
      selectHeroCarouselSongs(
        recentlyPlayed =
          database
            .recentlyPlayedSongs()
            .first()
            .filterNot { it.song.isLocal }
            .map { it.toCarouselSong() },
        library =
          database
            .carouselLibrarySongs()
            .first()
            .filterNot { it.song.isLocal }
            .map { it.toCarouselSong() },
        account = carouselAccountSongs.value,
        excludedSongIds = database.hiddenFromQuickPicksSongIds().first().toSet() + disliked,
        blockedArtists = context.dataStore.get(BlockedArtistsKey, emptySet()),
        recommendations = emptyList(),
        hideExplicit = context.dataStore.get(HideExplicitKey, false),
        hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false),
        limit = 3,
      )
    carouselRadioSongs.value = coroutineScope {
      seeds
        .map { seed ->
          async {
            withTimeoutOrNull(15000) {
                val next = YouTube.next(WatchEndpoint(videoId = seed.id)).getOrNull()
                val related = next?.relatedEndpoint?.let { YouTube.related(it).getOrNull()?.songs }
                (related.orEmpty() + next?.items.orEmpty()).filterNot { it.id == seed.id }
              }
              .orEmpty()
          }
        }
        .awaitAll()
        .flatten()
        .distinctBy { it.id }
    }
  }

  fun refresh() {
    if (isRefreshing.value) return
    carouselShuffleSeed.value = Random.nextInt()
    viewModelScope.launch(Dispatchers.IO) {
      try {
        isRefreshing.value = true
        // load() rebuilds the main Home; a selected chip keeps showing its own page.
        val chip = selectedChip.value
        load()
        if (chip != null) {
          previousHomePage.value = homePage.value
          loadChip(chip)
        }
      } finally {
        isRefreshing.value = false
      }
    }
  }

  init {

    viewModelScope.launch(Dispatchers.IO) {
      isLoading.value = true
      try {
        try {
          loadLocalDataPhase()
        } finally {
          isInitialLocalReady.value = true
        }

        loadNetworkDataPhase()
      } finally {
        isLoading.value = false
      }
    }

    YouTube.cookie = null
    accountName.value = "Guest"
    accountImageUrl.value = null
    accountPlaylists.value = null
    carouselAccountSongs.value = emptyList()

    viewModelScope.launch(Dispatchers.IO) {
      heroSongs
        .map { songs -> songs.take(2).map { it.id } }
        .distinctUntilChanged()
        .collectLatest { initialIds ->
          if (initialIds.isNotEmpty()) {
            prefetchHeroSongIds(initialIds)
          }
        }
    }
  }

  private val connectivityManager: ConnectivityManager by lazy {
    context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
  }
  private var heroFocusPrefetchJob: Job? = null

  fun onHeroCarouselFocusChanged(index: Int) {
    val targetIds = heroCarouselPrefetchTargets(heroSongs.value, index)
    if (targetIds.isEmpty()) return

    heroFocusPrefetchJob?.cancel()
    heroFocusPrefetchJob = viewModelScope.launch(Dispatchers.IO) { prefetchHeroSongIds(targetIds) }
  }

  fun prefetchSong(videoId: String) {
    if (videoId.isBlank() || videoId.startsWith("LOCAL_")) return
    viewModelScope.launch(Dispatchers.IO) {
      val isDataSaver = runCatching { context.dataStore.get(DataSaverEnabledKey, false) }.getOrDefault(false)
      if (isDataSaver) return@launch
      val quality =
        runCatching { context.dataStore.get(AudioQualityKey, AudioQuality.AUTO.name) }
          .getOrNull()
          .toEnum(AudioQuality.AUTO)
      YTPlayerUtils.prefetchStream(videoId, quality, connectivityManager)
    }
  }

  private suspend fun prefetchHeroSongIds(ids: List<String>) {
    val isDataSaver = runCatching { context.dataStore.get(DataSaverEnabledKey, false) }.getOrDefault(false)
    if (isDataSaver) return
    val quality =
      runCatching { context.dataStore.get(AudioQualityKey, AudioQuality.AUTO.name) }
        .getOrNull()
        .toEnum(AudioQuality.AUTO)
    for (id in ids) {
      if (id.isBlank() || id.startsWith("LOCAL_")) continue
      YTPlayerUtils.prefetchAndPrewarm(
        videoId = id,
        audioQuality = quality,
        connectivityManager = connectivityManager,
        playerCache = playerCache,
        isDataSaver = false,
      )
    }
  }
}

internal fun heroCarouselPrefetchTargets(
  songs: List<SongItem>,
  index: Int,
): List<String> {
  if (songs.isEmpty() || index !in songs.indices) return emptyList()
  val size = songs.size
  return buildList {
    add(songs[index].id)
    if (size > 1) add(songs[(index + 1) % size].id)
    if (size > 2) add(songs[(index - 1 + size) % size].id)
  }.distinct()
}
